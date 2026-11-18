package org.netmap.capture.packet

/** Internet-Prüfsumme (RFC 1071) inkl. Pseudo-Header für TCP/UDP/ICMPv6. Keine Allokation. */
object Checksum {
    /** Summiert 16-Bit-Wörter; ungerade Länge wird mit 0 aufgefüllt. */
    @JvmStatic
    fun sum(b: ByteArray, off: Int, len: Int, initial: Long = 0L): Long {
        var s = initial
        var i = off
        val end = off + len
        while (i + 1 < end) {
            s += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) s += (b[i].toInt() and 0xFF) shl 8
        return s
    }

    @JvmStatic
    fun finish(sum: Long): Int {
        var s = sum
        while (s ushr 16 != 0L) s = (s and 0xFFFF) + (s ushr 16)
        return s.inv().toInt() and 0xFFFF
    }

    /** IPv4-Header-Prüfsumme (Feld muss vorher 0 sein). */
    @JvmStatic
    fun ipv4Header(b: ByteArray, off: Int, headerLen: Int): Int = finish(sum(b, off, headerLen))

    /** Prüfsumme für TCP/UDP über IPv4 oder IPv6. Prüfsummenfeld im Segment muss 0 sein. */
    @JvmStatic
    fun transport(
        b: ByteArray,
        srcOff: Int,
        dstOff: Int,
        addrLen: Int,
        protocol: Int,
        segOff: Int,
        segLen: Int,
    ): Int {
        var s = sum(b, srcOff, addrLen)
        s = sum(b, dstOff, addrLen, s)
        s += protocol.toLong()
        s += segLen.toLong()
        s = sum(b, segOff, segLen, s)
        return finish(s)
    }

    /** Prüft eine vorhandene Prüfsumme (Ergebnis 0 = korrekt). */
    @JvmStatic
    fun verifyTransport(
        b: ByteArray,
        srcOff: Int,
        dstOff: Int,
        addrLen: Int,
        protocol: Int,
        segOff: Int,
        segLen: Int,
    ): Boolean = transport(b, srcOff, dstOff, addrLen, protocol, segOff, segLen) == 0
}
