package org.netmap.geo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom

/**
 * Ermittelt die eigene öffentliche IPv4 ohne GPS: DNS-Abfrage „myip.opendns.com“ direkt an den
 * OpenDNS-Resolver. NetMap selbst ist vom VPN ausgenommen, die Abfrage läuft also am Tunnel vorbei.
 * Nur nach ausdrücklicher Zustimmung in den Einstellungen.
 */
object PublicIpLocator {
    private const val RESOLVER = "208.67.222.222"
    private const val NAME = "myip.opendns.com"

    suspend fun lookup(timeoutMs: Int = 4000): InetAddress? = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { s ->
                s.soTimeout = timeoutMs
                val id = SecureRandom().nextInt(0x10000)
                val q = buildQuery(id, NAME)
                s.send(DatagramPacket(q, q.size, InetAddress.getByName(RESOLVER), 53))
                val buf = ByteArray(512)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                parseFirstA(buf, p.length, id)
            }
        }.getOrNull()
    }

    internal fun buildQuery(id: Int, name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(id ushr 8); out.write(id and 0xFF)
        out.write(0x01); out.write(0x00) // RD
        out.write(0); out.write(1) // QDCOUNT
        repeat(6) { out.write(0) }
        for (label in name.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        out.write(0); out.write(1) // A
        out.write(0); out.write(1) // IN
        return out.toByteArray()
    }

    /** Minimaler Parser: erste A-Antwort. */
    internal fun parseFirstA(b: ByteArray, len: Int, id: Int): InetAddress? {
        if (len < 12 || u16(b, 0) != id) return null
        val qd = u16(b, 4)
        val an = u16(b, 6)
        var pos = 12
        repeat(qd) { pos = skipName(b, len, pos) + 4 }
        repeat(an) {
            pos = skipName(b, len, pos)
            if (pos + 10 > len) return null
            val type = u16(b, pos)
            val rdLen = u16(b, pos + 8)
            pos += 10
            if (pos + rdLen > len) return null
            if (type == 1 && rdLen == 4) return InetAddress.getByAddress(b.copyOfRange(pos, pos + 4))
            pos += rdLen
        }
        return null
    }

    private fun skipName(b: ByteArray, len: Int, start: Int): Int {
        var pos = start
        while (pos < len) {
            val l = b[pos].toInt() and 0xFF
            if (l == 0) return pos + 1
            if (l and 0xC0 == 0xC0) return pos + 2
            pos += l + 1
        }
        return len
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
}
