package org.netmap.capture.dns

import org.netmap.capture.engine.SocketProtector
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Beantwortet eine DNS-Anfrage (fertige Nachricht) synchron.
 * Die Engine ruft [query] aus einem eigenen Worker-Thread auf; Blockieren ist hier erlaubt.
 * Rückgabe null = verwerfen (die App fragt erneut).
 */
interface DnsUpstream : Closeable {
    /** Anfrage senden und Antwortnachricht lesen, Zeitlimit je Weg 5 Sekunden. */
    fun query(request: ByteArray): ByteArray?

    companion object {
        const val TIMEOUT_MS = 5000
        const val PORT = 53
        const val DOT_PORT = 853
    }
}

/**
 * Klassischer Weg: DNS per UDP zum Upstream (bisheriges Verhalten).
 * Ein unverbundener Socket pro Anfrage, vor dem Senden gegen das eigene VPN geschützt.
 */
class UdpDnsUpstream(
    private val server: InetSocketAddress,
    private val protector: SocketProtector,
) : DnsUpstream {
    override fun query(request: ByteArray): ByteArray? {
        val socket = try {
            DatagramSocket().apply {
                soTimeout = DnsUpstream.TIMEOUT_MS
                protector.protect(this)
            }
        } catch (e: IOException) {
            return null
        }
        return try {
            socket.send(DatagramPacket(request, request.size, server))
            val buf = ByteArray(4096)
            val p = DatagramPacket(buf, buf.size)
            socket.receive(p)
            buf.copyOf(p.length)
        } catch (e: IOException) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    override fun close() {}
}

/**
 * DNS über TLS (DoT): eine wiederverwendete TLS-Verbindung zu host:853,
 * DNS-Nachricht mit 2-Byte-Länge davor. Ein Aufruf gleichzeitig (synchronisiert).
 * Der zugrunde liegende Socket wird vor dem Verbinden geschützt,
 * damit er nicht in die Schleife des eigenen VPN gerät.
 */
class DotDnsUpstream(
    private val host: String,
    private val protector: SocketProtector,
) : DnsUpstream {
    private val lock = Any()
    private var socket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    /** Hostnamen einmal auflösen (beim Start des Dienstes oder vor der ersten Anfrage). */
    fun resolveHost(): InetAddress? = runCatching { InetAddress.getByName(host) }.getOrNull()

    override fun query(request: ByteArray): ByteArray? = synchronized(lock) {
        try {
            ensureConnected()
            output?.let { out ->
                out.writeShort(request.size)
                out.write(request)
                out.flush()
                val inp = input ?: return@synchronized null
                val len = inp.readUnsignedShort()
                if (len <= 0 || len > 4096) throw IOException("ungültige DNS-Antwortlänge: $len")
                val answer = ByteArray(len)
                inp.readFully(answer)
                answer
            }
        } catch (e: IOException) {
            // Verbindung weg (Zeitlimit, Server schließt): verwerfen, Verbindung beim nächsten Mal neu
            closeLocked()
            null
        }
    }

    private fun ensureConnected() {
        if (socket != null && socket?.isClosed == false) return
        closeLocked()
        val addr = resolveHost() ?: throw IOException("dotHost nicht auflösbar: $host")
        val raw = Socket()
        if (!protector.protect(raw)) throw IOException("protect failed")
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress(addr, DnsUpstream.DOT_PORT), DnsUpstream.TIMEOUT_MS)
        raw.soTimeout = DnsUpstream.TIMEOUT_MS
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, DnsUpstream.DOT_PORT, true) as SSLSocket
        s.startHandshake()
        // Hostnamenprüfung aktiv lassen: passt der Name nicht zum Zertifikat, ist das kein unser Server
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) {
            runCatching { s.close() }
            throw IOException("Zertifikat passt nicht zu $host")
        }
        socket = s
        input = DataInputStream(s.getInputStream().buffered())
        output = DataOutputStream(s.getOutputStream().buffered())
    }

    override fun close() = synchronized(lock) { closeLocked() }

    private fun closeLocked() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }
}
