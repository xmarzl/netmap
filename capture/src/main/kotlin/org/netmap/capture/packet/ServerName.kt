package org.netmap.capture.packet

/**
 * Liest den Servernamen aus dem ersten Datenpaket einer TCP-Verbindung:
 * TLS-ClientHello (SNI, RFC 6066) oder HTTP/1.x-Host-Header.
 */
object ServerName {
    sealed interface Result {
        data class Found(val name: String) : Result
        /** Sieht nach TLS aus, aber der ClientHello ist noch nicht vollständig da. */
        data class NeedMore(val expectedLength: Int) : Result
        data object None : Result
    }

    /** Zählt, wie oft das Sicherheitsnetz gegriffen hat. Tests prüfen, dass es 0 bleibt. */
    @Volatile
    var safetyNetHits = 0L
        internal set

    fun parse(b: ByteArray, off: Int, len: Int): Result = try {
        when {
            len >= 1 && b[off].toInt() == 0x16 -> parseTls(b, off, len)
            looksLikeHttp(b, off, len) -> httpHost(b, off, len)?.let { Result.Found(it) } ?: Result.None
            else -> Result.None
        }
    } catch (e: RuntimeException) {
        safetyNetHits++
        Result.None
    }

    private fun parseTls(b: ByteArray, off: Int, len: Int): Result {
        if (len < 5) return Result.NeedMore(5)
        if (b[off + 1].toInt() != 0x03) return Result.None
        val recordLen = Bytes.u16(b, off + 3)
        val needed = 5 + recordLen
        // ClientHello kann über mehrere TCP-Segmente gehen (z. B. mit Post-Quanten-Schlüsseln)
        val avail = minOf(len, needed)
        val end = off + avail
        var p = off + 5
        if (p + 4 > end) return more(len, needed)
        if (b[p].toInt() != 0x01) return Result.None // kein ClientHello
        p += 4
        p += 2 + 32 // Version + Random
        if (p + 1 > end) return more(len, needed)
        p += 1 + Bytes.u8(b, p) // Session-ID
        if (p + 2 > end) return more(len, needed)
        p += 2 + Bytes.u16(b, p) // Cipher Suites
        if (p + 1 > end) return more(len, needed)
        p += 1 + Bytes.u8(b, p) // Kompression
        if (p + 2 > end) return more(len, needed)
        val extEnd = minOf(p + 2 + Bytes.u16(b, p), end)
        p += 2
        while (p + 4 <= extEnd) {
            val type = Bytes.u16(b, p)
            val extLen = Bytes.u16(b, p + 2)
            p += 4
            if (type == 0) {
                if (p + extLen > extEnd) return more(len, needed)
                // server_name_list: Länge(2), dann Einträge Typ(1) Länge(2) Name
                var q = p + 2
                val listEnd = minOf(p + 2 + Bytes.u16(b, p), p + extLen)
                while (q + 3 <= listEnd) {
                    val nameType = Bytes.u8(b, q)
                    val nameLen = Bytes.u16(b, q + 1)
                    q += 3
                    if (q + nameLen > listEnd) return Result.None
                    if (nameType == 0 && nameLen in 1..255) return Result.Found(ascii(b, q, nameLen))
                    q += nameLen
                }
                return Result.None
            }
            p += extLen
        }
        return if (extEnd < off + 5 + recordLen && len < needed) more(len, needed) else Result.None
    }

    private fun more(have: Int, needed: Int): Result =
        if (have >= needed || needed > 16 * 1024 + 5) Result.None else Result.NeedMore(needed)

    private val METHODS = listOf("GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ")

    private fun looksLikeHttp(b: ByteArray, off: Int, len: Int): Boolean = METHODS.any { m ->
        len >= m.length && (m.indices).all { b[off + it].toInt() == m[it].code }
    }

    private fun httpHost(b: ByteArray, off: Int, len: Int): String? {
        val end = off + len
        var i = off
        while (i + 7 < end) {
            if (b[i].toInt() == '\r'.code && b[i + 1].toInt() == '\n'.code && matchesHost(b, i + 2, end)) {
                var s = i + 7
                while (s < end && (b[s].toInt() == ' '.code || b[s].toInt() == '\t'.code)) s++
                var e = s
                while (e < end && b[e].toInt() != '\r'.code && b[e].toInt() != '\n'.code) e++
                if (e == s || e - s > 255) return null
                val host = ascii(b, s, e - s)
                // Port abschneiden, IPv6-Literal [::1]:80 beachten
                return if (host.startsWith("[")) host.substringBefore("]").removePrefix("[")
                else host.substringBefore(':')
            }
            i++
        }
        return null
    }

    private fun matchesHost(b: ByteArray, i: Int, end: Int): Boolean {
        if (i + 5 > end) return false
        val h = "host:"
        for (k in 0 until 5) {
            val c = b[i + k].toInt().toChar().lowercaseChar()
            if (c != h[k]) return false
        }
        return true
    }

    private fun ascii(b: ByteArray, off: Int, len: Int): String {
        val sb = StringBuilder(len)
        for (k in off until off + len) {
            val c = b[k].toInt() and 0xFF
            sb.append(if (c in 0x21..0x7E) c.toChar().lowercaseChar() else '?')
        }
        return sb.toString()
    }
}
