package org.netmap.capture.packet

/**
 * Zerlegt einen IP-Header (v4 oder v6) in-place. Eine Instanz wird wiederverwendet,
 * damit pro Paket nichts allokiert wird. [parse] liefert false bei kaputten oder
 * nicht unterstützten Paketen (Fragmente, unvollständige Header).
 */
class IpPacket {
    var version = 0; private set
    var protocol = 0; private set
    var srcOff = 0; private set
    var dstOff = 0; private set
    var addrLen = 0; private set
    /** Beginn des Transport-Headers. */
    var l4Off = 0; private set
    /** Ende des IP-Pakets (exklusiv), begrenzt durch die gelesene Länge. */
    var end = 0; private set

    fun parse(b: ByteArray, len: Int): Boolean {
        if (len < 1) return false
        return when ((b[0].toInt() ushr 4) and 0xF) {
            4 -> parseV4(b, len)
            6 -> parseV6(b, len)
            else -> false
        }
    }

    private fun parseV4(b: ByteArray, len: Int): Boolean {
        if (len < 20) return false
        val ihl = (b[0].toInt() and 0x0F) * 4
        if (ihl < 20 || ihl > len) return false
        val total = Bytes.u16(b, 2)
        if (total < ihl) return false
        val flagsFrag = Bytes.u16(b, 6)
        // Fragmente (MF gesetzt oder Offset > 0) werden nicht unterstützt
        if (flagsFrag and 0x3FFF != 0) return false
        version = 4
        protocol = Bytes.u8(b, 9)
        srcOff = 12
        dstOff = 16
        addrLen = 4
        l4Off = ihl
        end = minOf(total, len)
        return true
    }

    private fun parseV6(b: ByteArray, len: Int): Boolean {
        if (len < 40) return false
        val payloadLen = Bytes.u16(b, 4)
        var next = Bytes.u8(b, 6)
        var off = 40
        val limit = minOf(40 + payloadLen, len)
        // Erweiterungs-Header überspringen (Hop-by-Hop, Routing, Destination Options)
        var guard = 0
        while (next == 0 || next == 43 || next == 60) {
            if (off + 8 > limit || ++guard > 8) return false
            val hdrLen = (Bytes.u8(b, off + 1) + 1) * 8
            next = Bytes.u8(b, off)
            off += hdrLen
        }
        if (next == 44) return false // Fragment
        if (off > limit) return false
        version = 6
        protocol = next
        srcOff = 8
        dstOff = 24
        addrLen = 16
        l4Off = off
        end = limit
        return true
    }

    companion object {
        const val PROTO_ICMP = 1
        const val PROTO_TCP = 6
        const val PROTO_UDP = 17
        const val PROTO_ICMPV6 = 58
    }
}
