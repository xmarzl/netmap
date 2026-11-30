package org.netmap.capture.record

import org.netmap.capture.engine.PacketTap
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Schreibt Pakete als klassische PCAP-Datei (Linktype 101 = Raw IP).
 *
 * - Maximal [SNAP_LEN] Byte pro Paket (der Rest wird abgeschnitten).
 * - Ringdatei: zwei Dateien [FILE_A]/[FILE_B], abwechselnd; ab [MAX_FILE_BYTES] wird die
 *   älteste Datei verworfen und die Datei neu begonnen.
 * - Das Schreiben läuft in einem eigenen Thread über eine Warteschlange; ist die Warteschlange
 *   voll, wird das Paket verworfen. Der Aufrufer (Engine-Threads) blockiert nie.
 */
class PcapWriter(dir: File) : PacketTap {
    private val fileA = File(dir, FILE_A)
    private val fileB = File(dir, FILE_B)
    private class Rec(val data: ByteArray, val orig: Int, val at: Long)

    private val queue = ArrayBlockingQueue<Rec>(QUEUE_SIZE)
    @Volatile private var running = true
    private var thread: Thread? = null
    private var useA = true

    init {
        dir.mkdirs()
        thread = Thread(::runLoop, "netmap-pcap").apply { isDaemon = true; start() }
    }

    // ---------------------------------------------------------------- PacketTap (Engine-Threads)

    override fun onTunRead(data: ByteArray, off: Int, len: Int) = add(data, off, len)

    override fun onTunWrite(data: ByteArray, off: Int, len: Int) = add(data, off, len)

    /** Kopiert das Paket in die Warteschlange; bei voller Warteschlange verwerfen. */
    private fun add(data: ByteArray, off: Int, len: Int) {
        if (!running || len <= 0) return
        val keep = minOf(len, SNAP_LEN)
        val copy = ByteArray(keep)
        System.arraycopy(data, off, copy, 0, keep)
        queue.offer(Rec(copy, len, System.currentTimeMillis())) // voll → Paket verwerfen
    }

    /** Beendet den Schreib-Thread und schließt die offene Datei. Blockiert höchstens ~1 s. */
    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(1000)
    }

    // ---------------------------------------------------------------- Schreib-Thread

    private fun runLoop() {
        var out: DataOutputStream? = null
        var written = 0L
        try {
            while (running || queue.isNotEmpty()) {
                val pkt = try {
                    queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                } catch (e: InterruptedException) {
                    continue
                }
                if (out == null || written >= MAX_FILE_BYTES) {
                    runCatching { out?.close() }
                    out = openNextFile()
                    written = 0
                }
                val now = pkt.at
                val o = out ?: break
                o.writeInt((now / 1000).toInt())
                o.writeInt(((now % 1000) * 1000).toInt())
                o.writeInt(pkt.data.size) // incl_len
                o.writeInt(pkt.orig) // orig_len: Länge vor dem Kürzen
                o.write(pkt.data)
                written += 16 + pkt.data.size
                if (queue.isEmpty()) o.flush() // Datei ist beim Teilen lesbar
            }
        } catch (e: IOException) {
            // Schreibfehler (Speicher voll): restliche Pakete verwerfen
        } finally {
            runCatching { out?.close() }
        }
    }

    /** Wählt die andere Datei; ist auch sie voll, wird sie verworfen und neu begonnen. */
    private fun openNextFile(): DataOutputStream {
        val next = if (useA) fileA else fileB
        useA = !useA
        if (next.exists() && next.length() >= MAX_FILE_BYTES) next.delete()
        return DataOutputStream(BufferedOutputStream(FileOutputStream(next, true))).apply {
            if (next.length() == 0L) writeGlobalHeader()
        }
    }

    /** Globaler Header; alle Zahlen big-endian, die Datei ist dadurch konsistent lesbar. */
    private fun DataOutputStream.writeGlobalHeader() {
        writeInt(0xa1b2c3d4L.toInt()) // Magic
        writeShort(2) // Hauptversion
        writeShort(4) // Nebenversion
        writeInt(0) // thiszone
        writeInt(0) // sigfigs
        writeInt(SNAP_LEN)
        writeInt(LINKTYPE_RAW_IP)
    }

    companion object {
        const val FILE_A = "netmap-a.pcap"
        const val FILE_B = "netmap-b.pcap"
        const val SNAP_LEN = 96
        const val LINKTYPE_RAW_IP = 101
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
        const val QUEUE_SIZE = 1024
    }
}
