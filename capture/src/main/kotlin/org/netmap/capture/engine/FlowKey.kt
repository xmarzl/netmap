package org.netmap.capture.engine

/**
 * 5-Tupel als Map-Schlüssel. Eine Instanz wird pro Paket wiederverwendet (Suche ohne Allokation),
 * nur beim Anlegen eines neuen Flusses wird kopiert.
 */
class FlowKey {
    var version = 0; private set
    var protocol = 0; private set
    val src = ByteArray(16)
    val dst = ByteArray(16)
    var addrLen = 0; private set
    var srcPort = 0; private set
    var dstPort = 0; private set
    private var hash = 0

    fun set(
        version: Int,
        protocol: Int,
        b: ByteArray,
        srcOff: Int,
        dstOff: Int,
        addrLen: Int,
        srcPort: Int,
        dstPort: Int,
    ): FlowKey {
        this.version = version
        this.protocol = protocol
        this.addrLen = addrLen
        this.srcPort = srcPort
        this.dstPort = dstPort
        System.arraycopy(b, srcOff, src, 0, addrLen)
        System.arraycopy(b, dstOff, dst, 0, addrLen)
        var h = 31 * version + protocol
        h = 31 * h + srcPort
        h = 31 * h + dstPort
        for (i in 0 until addrLen) {
            h = 31 * h + src[i]
            h = 31 * h + dst[i]
        }
        hash = h
        return this
    }

    fun copy(): FlowKey = FlowKey().set(version, protocol, src, 0, 0, addrLen, srcPort, dstPort).also {
        System.arraycopy(dst, 0, it.dst, 0, addrLen)
        it.rehash()
    }

    private fun rehash() {
        var h = 31 * version + protocol
        h = 31 * h + srcPort
        h = 31 * h + dstPort
        for (i in 0 until addrLen) {
            h = 31 * h + src[i]
            h = 31 * h + dst[i]
        }
        hash = h
    }

    fun srcAddressBytes(): ByteArray = src.copyOf(addrLen)
    fun dstAddressBytes(): ByteArray = dst.copyOf(addrLen)

    override fun hashCode(): Int = hash

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FlowKey) return false
        if (hash != other.hash || version != other.version || protocol != other.protocol ||
            srcPort != other.srcPort || dstPort != other.dstPort || addrLen != other.addrLen
        ) return false
        for (i in 0 until addrLen) {
            if (src[i] != other.src[i] || dst[i] != other.dst[i]) return false
        }
        return true
    }
}
