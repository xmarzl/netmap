package org.netmap.capture.packet

/** Lese-/Schreibhilfen auf ByteArrays (Netzwerk-Byte-Reihenfolge). Keine Allokation. */
object Bytes {
    @JvmStatic
    fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF

    @JvmStatic
    fun u16(b: ByteArray, i: Int): Int = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    @JvmStatic
    fun u32(b: ByteArray, i: Int): Int =
        ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or
            ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

    @JvmStatic
    fun put16(b: ByteArray, i: Int, v: Int) {
        b[i] = (v ushr 8).toByte()
        b[i + 1] = v.toByte()
    }

    @JvmStatic
    fun put32(b: ByteArray, i: Int, v: Int) {
        b[i] = (v ushr 24).toByte()
        b[i + 1] = (v ushr 16).toByte()
        b[i + 2] = (v ushr 8).toByte()
        b[i + 3] = v.toByte()
    }

    @JvmStatic
    fun equalRange(a: ByteArray, aOff: Int, b: ByteArray, bOff: Int, len: Int): Boolean {
        for (k in 0 until len) if (a[aOff + k] != b[bOff + k]) return false
        return true
    }
}
