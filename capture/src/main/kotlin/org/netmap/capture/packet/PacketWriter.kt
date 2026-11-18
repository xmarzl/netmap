package org.netmap.capture.packet

/**
 * Baut IP-, UDP- und TCP-Header direkt in einen vorhandenen Puffer. Keine Allokation.
 * Adressen werden aus einem Quell-Array kopiert (z. B. aus einem FlowKey).
 */
object PacketWriter {
    const val IPV4_HEADER = 20
    const val IPV6_HEADER = 40
    const val UDP_HEADER = 8
    const val TCP_HEADER = 20

    @JvmStatic
    fun ipHeaderLen(version: Int) = if (version == 4) IPV4_HEADER else IPV6_HEADER

    /**
     * Schreibt den IP-Header ab [off]. [payloadLen] = Länge von Transport-Header + Daten.
     * Gibt den Offset des Transport-Headers zurück.
     */
    @JvmStatic
    fun writeIp(
        b: ByteArray,
        off: Int,
        version: Int,
        protocol: Int,
        src: ByteArray,
        dst: ByteArray,
        payloadLen: Int,
        ipId: Int,
    ): Int {
        if (version == 4) {
            val total = IPV4_HEADER + payloadLen
            b[off] = 0x45
            b[off + 1] = 0
            Bytes.put16(b, off + 2, total)
            Bytes.put16(b, off + 4, ipId)
            Bytes.put16(b, off + 6, 0x4000) // Don't Fragment
            b[off + 8] = 64
            b[off + 9] = protocol.toByte()
            b[off + 10] = 0
            b[off + 11] = 0
            System.arraycopy(src, 0, b, off + 12, 4)
            System.arraycopy(dst, 0, b, off + 16, 4)
            Bytes.put16(b, off + 10, Checksum.ipv4Header(b, off, IPV4_HEADER))
            return off + IPV4_HEADER
        } else {
            b[off] = 0x60
            b[off + 1] = 0
            b[off + 2] = 0
            b[off + 3] = 0
            Bytes.put16(b, off + 4, payloadLen)
            b[off + 6] = protocol.toByte()
            b[off + 7] = 64
            System.arraycopy(src, 0, b, off + 8, 16)
            System.arraycopy(dst, 0, b, off + 24, 16)
            return off + IPV6_HEADER
        }
    }

    /** UDP-Header + Prüfsumme. Die Nutzdaten müssen bereits bei l4Off + 8 liegen. */
    @JvmStatic
    fun writeUdp(b: ByteArray, ipOff: Int, l4Off: Int, version: Int, srcPort: Int, dstPort: Int, dataLen: Int) {
        val segLen = UDP_HEADER + dataLen
        Bytes.put16(b, l4Off, srcPort)
        Bytes.put16(b, l4Off + 2, dstPort)
        Bytes.put16(b, l4Off + 4, segLen)
        Bytes.put16(b, l4Off + 6, 0)
        val addrLen = if (version == 4) 4 else 16
        val srcOff = ipOff + if (version == 4) 12 else 8
        val dstOff = srcOff + addrLen
        var cs = Checksum.transport(b, srcOff, dstOff, addrLen, IpPacket.PROTO_UDP, l4Off, segLen)
        if (cs == 0) cs = 0xFFFF // 0 bedeutet bei UDP „keine Prüfsumme“
        Bytes.put16(b, l4Off + 6, cs)
    }

    /**
     * TCP-Header (+ optional MSS-Option) + Prüfsumme. Die Nutzdaten müssen bereits hinter dem Header liegen.
     * Gibt die Header-Länge zurück.
     */
    @JvmStatic
    fun writeTcp(
        b: ByteArray,
        ipOff: Int,
        l4Off: Int,
        version: Int,
        srcPort: Int,
        dstPort: Int,
        seq: Int,
        ack: Int,
        flags: Int,
        window: Int,
        mss: Int,
        dataLen: Int,
    ): Int {
        val hdrLen = if (mss > 0) TCP_HEADER + 4 else TCP_HEADER
        Bytes.put16(b, l4Off, srcPort)
        Bytes.put16(b, l4Off + 2, dstPort)
        Bytes.put32(b, l4Off + 4, seq)
        Bytes.put32(b, l4Off + 8, ack)
        b[l4Off + 12] = ((hdrLen / 4) shl 4).toByte()
        b[l4Off + 13] = flags.toByte()
        Bytes.put16(b, l4Off + 14, window.coerceIn(0, 0xFFFF))
        Bytes.put16(b, l4Off + 16, 0)
        Bytes.put16(b, l4Off + 18, 0)
        if (mss > 0) {
            b[l4Off + 20] = 2
            b[l4Off + 21] = 4
            Bytes.put16(b, l4Off + 22, mss)
        }
        val addrLen = if (version == 4) 4 else 16
        val srcOff = ipOff + if (version == 4) 12 else 8
        val dstOff = srcOff + addrLen
        val cs = Checksum.transport(b, srcOff, dstOff, addrLen, IpPacket.PROTO_TCP, l4Off, hdrLen + dataLen)
        Bytes.put16(b, l4Off + 16, cs)
        return hdrLen
    }
}
