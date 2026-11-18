package org.netmap.capture.service

/**
 * Berechnet die IPv4-Routen für „alles außer lokalen Netzen“ als Komplement der Ausnahmen.
 * Funktioniert auch unter Android 10–12, wo es VpnService.Builder.excludeRoute noch nicht gibt.
 */
object Routes {
    data class V4Prefix(val address: Long, val length: Int) {
        override fun toString(): String = "${dotted(address)}/$length"
        val addressText: String get() = dotted(address)
    }

    /** Private, Loopback-, Link-Local-, CGNAT-, Multicast- und reservierte Bereiche. */
    val LOCAL_V4 = listOf(
        "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
        "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/4", "240.0.0.0/4",
    ).map(::parse)

    /** Nur global geroutete IPv6-Adressen; schließt ULA (fc00::/7), Link-Local und Multicast aus. */
    const val GLOBAL_V6 = "2000::"
    const val GLOBAL_V6_LENGTH = 3

    fun parse(cidr: String): V4Prefix {
        val (a, l) = cidr.split('/')
        val parts = a.split('.').map { it.toLong() }
        require(parts.size == 4 && parts.all { it in 0..255 })
        val addr = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
        return V4Prefix(addr, l.toInt())
    }

    /** Kleinste Liste von Präfixen, die genau den Adressraum ohne [excluded] abdeckt. */
    fun complement(excluded: List<V4Prefix>): List<V4Prefix> {
        val out = ArrayList<V4Prefix>()
        fun walk(base: Long, len: Int) {
            val block = V4Prefix(base, len)
            if (excluded.any { covers(it, block) }) return
            if (excluded.none { overlaps(it, block) }) {
                out += block
                return
            }
            val half = 1L shl (31 - len)
            walk(base, len + 1)
            walk(base + half, len + 1)
        }
        walk(0, 0)
        return out
    }

    private fun mask(len: Int): Long = if (len == 0) 0 else (0xFFFFFFFFL shl (32 - len)) and 0xFFFFFFFFL

    /** a umfasst b vollständig. */
    private fun covers(a: V4Prefix, b: V4Prefix): Boolean =
        a.length <= b.length && (a.address and mask(a.length)) == (b.address and mask(a.length))

    private fun overlaps(a: V4Prefix, b: V4Prefix): Boolean = covers(a, b) || covers(b, a)

    private fun dotted(a: Long) = "${(a shr 24) and 255}.${(a shr 16) and 255}.${(a shr 8) and 255}.${a and 255}"
}
