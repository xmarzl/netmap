package org.netmap.capture

import org.netmap.capture.engine.PacketIo
import org.netmap.capture.packet.Bytes
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.packet.PacketWriter
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Bausteine für Testpakete. */
object TestPackets {
    fun addr(s: String): ByteArray = InetAddress.getByName(s).address

    fun udp(src: String, sPort: Int, dst: String, dPort: Int, payload: ByteArray): ByteArray {
        val s = addr(src)
        val d = addr(dst)
        val v = if (s.size == 4) 4 else 6
        val hdr = PacketWriter.ipHeaderLen(v) + 8
        val b = ByteArray(hdr + payload.size)
        System.arraycopy(payload, 0, b, hdr, payload.size)
        val l4 = PacketWriter.writeIp(b, 0, v, IpPacket.PROTO_UDP, s, d, 8 + payload.size, 1)
        PacketWriter.writeUdp(b, 0, l4, v, sPort, dPort, payload.size)
        return b
    }

    fun tcp(
        src: String, sPort: Int, dst: String, dPort: Int,
        seq: Int, ack: Int, flags: Int, window: Int = 65535, payload: ByteArray = ByteArray(0), mss: Int = 0,
    ): ByteArray {
        val s = addr(src)
        val d = addr(dst)
        val v = if (s.size == 4) 4 else 6
        val tcpHdr = if (mss > 0) 24 else 20
        val ipHdr = PacketWriter.ipHeaderLen(v)
        val b = ByteArray(ipHdr + tcpHdr + payload.size)
        System.arraycopy(payload, 0, b, ipHdr + tcpHdr, payload.size)
        val l4 = PacketWriter.writeIp(b, 0, v, IpPacket.PROTO_TCP, s, d, tcpHdr + payload.size, 1)
        PacketWriter.writeTcp(b, 0, l4, v, sPort, dPort, seq, ack, flags, window, mss, payload.size)
        return b
    }

    fun dnsQuery(id: Int, name: String, type: Int = 1): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(id ushr 8); o.write(id and 0xFF)
        o.write(0x01); o.write(0x00)
        o.write(0); o.write(1)
        repeat(6) { o.write(0) }
        writeName(o, name)
        o.write(type ushr 8); o.write(type and 0xFF)
        o.write(0); o.write(1)
        return o.toByteArray()
    }

    /** Antwort mit Kompressionszeiger auf den Namen der Frage (0xC00C). */
    fun dnsResponse(id: Int, name: String, answers: List<String>, cname: String? = null, type: Int = 1): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(id ushr 8); o.write(id and 0xFF)
        o.write(0x81); o.write(0x80)
        o.write(0); o.write(1)
        val an = answers.size + (if (cname != null) 1 else 0)
        o.write(0); o.write(an)
        repeat(4) { o.write(0) }
        writeName(o, name)
        o.write(type ushr 8); o.write(type and 0xFF)
        o.write(0); o.write(1)
        var ownerPtr = 0xC00C
        if (cname != null) {
            val cnameOff = o.size() + 12
            o.write(0xC0); o.write(0x0C)
            o.write(0); o.write(5); o.write(0); o.write(1)
            o.write(0); o.write(0); o.write(0x0E); o.write(0x10)
            val enc = ByteArrayOutputStream().also { writeName(it, cname) }.toByteArray()
            o.write(enc.size ushr 8); o.write(enc.size and 0xFF)
            o.write(enc)
            ownerPtr = 0xC000 or cnameOff
        }
        for (a in answers) {
            val ip = addr(a)
            o.write(ownerPtr ushr 8); o.write(ownerPtr and 0xFF)
            val t = if (ip.size == 4) 1 else 28
            o.write(0); o.write(t); o.write(0); o.write(1)
            o.write(0); o.write(0); o.write(0x01); o.write(0x2C)
            o.write(0); o.write(ip.size)
            o.write(ip)
        }
        return o.toByteArray()
    }

    private fun writeName(o: ByteArrayOutputStream, name: String) {
        for (l in name.split('.')) {
            o.write(l.length)
            o.write(l.toByteArray())
        }
        o.write(0)
    }
}

/** TUN-Ersatz: Pakete rein über [toEngine], raus über [fromEngine]. */
class FakeTun : PacketIo {
    val toEngine = LinkedBlockingQueue<ByteArray>()
    val fromEngine = LinkedBlockingQueue<ByteArray>()
    @Volatile var closed = false

    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (closed) return -1
        val p = toEngine.poll(50, TimeUnit.MILLISECONDS) ?: return 0
        System.arraycopy(p, 0, buf, off, p.size)
        return p.size
    }

    /** Allokation, die diese Testklasse selbst im schreibenden Thread verursacht (für Messungen). */
    @Volatile var writerAllocatedBytes = 0L
    private val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

    override fun write(buf: ByteArray, off: Int, len: Int) {
        val before = mx.currentThreadAllocatedBytes
        fromEngine.put(buf.copyOfRange(off, off + len))
        writerAllocatedBytes += mx.currentThreadAllocatedBytes - before
    }

    override fun close() {
        closed = true
    }

    fun next(timeoutMs: Long = 3000): ByteArray? = fromEngine.poll(timeoutMs, TimeUnit.MILLISECONDS)
}

fun ByteArray.u16(i: Int) = Bytes.u16(this, i)
