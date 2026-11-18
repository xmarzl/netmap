package org.netmap.capture.packet

import java.net.InetAddress

/** Ergebnis einer DNS-Nachricht. */
class DnsMessage(
    val id: Int,
    val isResponse: Boolean,
    val rcode: Int,
    /** Erste Frage (der Name, den die App wissen wollte), klein geschrieben. */
    val question: String?,
    val questionType: Int,
    /** A- und AAAA-Antworten. */
    val addresses: List<InetAddress>,
    /** CNAME-Ziele in Reihenfolge. */
    val cnames: List<String>,
    /** Kleinste TTL der Adress-Antworten in Sekunden (oder -1). */
    val minTtl: Int,
)

/**
 * DNS-Parser für Antworten (RFC 1035) mit Namenskompression.
 * Robust gegen kaputte Pakete: Grenzen werden überall geprüft, Zeigerschleifen begrenzt.
 * Wirft nie – liefert null, wenn die Nachricht unbrauchbar ist.
 */
object DnsParser {
    const val TYPE_A = 1
    const val TYPE_CNAME = 5
    const val TYPE_AAAA = 28
    private const val MAX_NAME = 255
    private const val MAX_JUMPS = 32
    private const val MAX_RECORDS = 256

    /** Zählt, wie oft das Sicherheitsnetz gegriffen hat. Tests prüfen, dass es 0 bleibt. */
    @Volatile
    var safetyNetHits = 0L
        internal set

    fun parse(b: ByteArray, off: Int, len: Int): DnsMessage? = try {
        parseUnsafe(b, off, len)
    } catch (e: RuntimeException) {
        // Sicherheitsnetz; die Grenzprüfungen sollten das nie erreichen
        safetyNetHits++
        null
    }

    private fun parseUnsafe(b: ByteArray, off: Int, len: Int): DnsMessage? {
        if (off < 0 || len < 12 || off + len > b.size) return null
        val end = off + len
        val id = Bytes.u16(b, off)
        val flags = Bytes.u16(b, off + 2)
        val qd = Bytes.u16(b, off + 4)
        val an = Bytes.u16(b, off + 6)
        var pos = off + 12
        val next = IntArray(1)

        var question: String? = null
        var qtype = 0
        for (i in 0 until minOf(qd, MAX_RECORDS)) {
            val name = readName(b, off, end, pos, next) ?: return null
            pos = next[0]
            if (pos + 4 > end) return null
            if (i == 0) {
                question = name
                qtype = Bytes.u16(b, pos)
            }
            pos += 4
        }

        val addresses = ArrayList<InetAddress>(4)
        val cnames = ArrayList<String>(2)
        var minTtl = -1
        for (i in 0 until minOf(an, MAX_RECORDS)) {
            if (readName(b, off, end, pos, next) == null) break
            pos = next[0]
            if (pos + 10 > end) break
            val type = Bytes.u16(b, pos)
            val ttl = Bytes.u32(b, pos + 4)
            val rdLen = Bytes.u16(b, pos + 8)
            pos += 10
            if (pos + rdLen > end) break
            when {
                type == TYPE_A && rdLen == 4 -> {
                    addresses += InetAddress.getByAddress(b.copyOfRange(pos, pos + 4))
                    minTtl = if (minTtl < 0) ttl else minOf(minTtl, ttl)
                }
                type == TYPE_AAAA && rdLen == 16 -> {
                    addresses += InetAddress.getByAddress(b.copyOfRange(pos, pos + 16))
                    minTtl = if (minTtl < 0) ttl else minOf(minTtl, ttl)
                }
                type == TYPE_CNAME -> readName(b, off, end, pos, IntArray(1))?.let { cnames += it }
            }
            pos += rdLen
        }
        return DnsMessage(
            id = id,
            isResponse = flags and 0x8000 != 0,
            rcode = flags and 0x000F,
            question = question,
            questionType = qtype,
            addresses = addresses,
            cnames = cnames,
            minTtl = minTtl,
        )
    }

    /**
     * Liest einen (ggf. komprimierten) Namen ab [start]. [msgStart] ist der Beginn der DNS-Nachricht
     * (Bezug für Kompressionszeiger), [end] die Grenze. Schreibt die Position hinter dem Namen nach [nextOut].
     */
    private fun readName(b: ByteArray, msgStart: Int, end: Int, start: Int, nextOut: IntArray): String? {
        val sb = StringBuilder(32)
        var pos = start
        var after = -1
        var jumps = 0
        while (true) {
            if (pos >= end) return null
            val l = b[pos].toInt() and 0xFF
            when (l and 0xC0) {
                0x00 -> {
                    if (l == 0) {
                        pos++
                        break
                    }
                    if (pos + 1 + l > end) return null
                    if (sb.isNotEmpty()) sb.append('.')
                    for (k in pos + 1..pos + l) {
                        val c = b[k].toInt() and 0xFF
                        sb.append(
                            when {
                                c in 'A'.code..'Z'.code -> (c + 32).toChar()
                                c in 0x21..0x7E -> c.toChar()
                                else -> '?'
                            },
                        )
                    }
                    if (sb.length > MAX_NAME) return null
                    pos += l + 1
                }
                0xC0 -> {
                    if (pos + 1 >= end) return null
                    if (after < 0) after = pos + 2
                    val target = msgStart + (((l and 0x3F) shl 8) or (b[pos + 1].toInt() and 0xFF))
                    if (++jumps > MAX_JUMPS || target >= end || target < msgStart) return null
                    pos = target
                }
                else -> return null // 0x40/0x80: reserviert
            }
        }
        nextOut[0] = if (after >= 0) after else pos
        return sb.toString()
    }
}
