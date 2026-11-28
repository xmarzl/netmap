package org.netmap.capture.packet

/**
 * Zusatzinfos aus dem ersten Datenpaket einer TCP-Verbindung (ohne Entschlüsselung):
 * ALPN aus dem TLS-ClientHello und die erste Request-Zeile bei unverschlüsseltem HTTP.
 * Cookies, Authorization und Body werden nie gelesen.
 */
object PayloadInfo {
    const val MAX_LINE = 200

    /** ALPN-Protokolle des ClientHello, kommagetrennt (z. B. „h2,http/1.1“), sonst null. */
    fun alpn(b: ByteArray, off: Int, len: Int): String? = try {
        parseAlpn(b, off, len)
    } catch (e: RuntimeException) {
        null
    }

    private fun parseAlpn(b: ByteArray, off: Int, len: Int): String? {
        if (len < 6 || b[off].toInt() != 0x16 || b[off + 1].toInt() != 0x03) return null
        val end = off + minOf(len, 5 + Bytes.u16(b, off + 3))
        var p = off + 5
        if (p + 4 > end || b[p].toInt() != 0x01) return null
        p += 4 + 2 + 32
        if (p + 1 > end) return null
        p += 1 + Bytes.u8(b, p)
        if (p + 2 > end) return null
        p += 2 + Bytes.u16(b, p)
        if (p + 1 > end) return null
        p += 1 + Bytes.u8(b, p)
        if (p + 2 > end) return null
        val extEnd = minOf(p + 2 + Bytes.u16(b, p), end)
        p += 2
        while (p + 4 <= extEnd) {
            val type = Bytes.u16(b, p)
            val extLen = Bytes.u16(b, p + 2)
            p += 4
            if (type == 16) {
                if (p + 2 > extEnd) return null
                val listEnd = minOf(p + 2 + Bytes.u16(b, p), extEnd)
                var q = p + 2
                val names = ArrayList<String>(4)
                while (q + 1 <= listEnd) {
                    val n = Bytes.u8(b, q)
                    q++
                    if (n == 0 || q + n > listEnd) break
                    names += printable(b, q, n)
                    q += n
                }
                return names.takeIf { it.isNotEmpty() }?.joinToString(",")
            }
            p += extLen
        }
        return null
    }

    private val METHODS = listOf("GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ")

    /** Erste Zeile „METHODE /pfad HTTP/1.1“, auf [MAX_LINE] Zeichen gekürzt, sonst null. */
    fun httpRequestLine(b: ByteArray, off: Int, len: Int): String? {
        if (METHODS.none { m -> len >= m.length && m.indices.all { b[off + it].toInt() == m[it].code } }) return null
        var e = off
        val end = off + minOf(len, 4096)
        while (e < end && b[e].toInt() != '\r'.code && b[e].toInt() != '\n'.code) e++
        if (e == off) return null
        return printable(b, off, minOf(e - off, MAX_LINE))
    }

    private fun printable(b: ByteArray, off: Int, len: Int): String {
        val sb = StringBuilder(len)
        for (k in off until off + len) {
            val c = b[k].toInt() and 0xFF
            sb.append(if (c in 0x20..0x7E) c.toChar() else '?')
        }
        return sb.toString()
    }
}
