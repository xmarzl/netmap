package org.netmap.capture.engine

import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel
import java.nio.channels.WritableByteChannel

/** Ringpuffer fester Größe. Einmal pro Verbindung allokiert, danach ohne Allokation. */
internal class ByteRing(val capacity: Int) {
    private val array = ByteArray(capacity)
    private val view: ByteBuffer = ByteBuffer.wrap(array)
    private var start = 0

    var size = 0
        private set

    val free: Int get() = capacity - size

    /** Hängt [len] Bytes an. Der Aufrufer stellt sicher, dass genug Platz frei ist. */
    fun write(src: ByteArray, off: Int, len: Int) {
        require(len <= free)
        val tail = (start + size) % capacity
        val first = minOf(len, capacity - tail)
        System.arraycopy(src, off, array, tail, first)
        if (len > first) System.arraycopy(src, off + first, array, 0, len - first)
        size += len
    }

    /** Liest aus dem Kanal in den nächsten zusammenhängenden freien Bereich. */
    fun readFrom(ch: ReadableByteChannel): Int {
        if (free == 0) return 0
        val tail = (start + size) % capacity
        val n = minOf(free, capacity - tail)
        view.clear()
        view.position(tail)
        view.limit(tail + n)
        val r = ch.read(view)
        if (r > 0) size += r
        return r
    }

    /** Schreibt den zusammenhängenden Anfang in den Kanal und entfernt das Geschriebene. */
    fun writeTo(ch: WritableByteChannel): Int {
        if (size == 0) return 0
        val n = minOf(size, capacity - start)
        view.clear()
        view.position(start)
        view.limit(start + n)
        val w = ch.write(view)
        if (w > 0) discard(w)
        return w
    }

    /** Kopiert [len] Bytes ab [offset] (relativ zum Anfang) nach [dst]. */
    fun copyOut(offset: Int, dst: ByteArray, dstOff: Int, len: Int) {
        val pos = (start + offset) % capacity
        val first = minOf(len, capacity - pos)
        System.arraycopy(array, pos, dst, dstOff, first)
        if (len > first) System.arraycopy(array, 0, dst, dstOff + first, len - first)
    }

    fun discard(n: Int) {
        require(n in 0..size)
        start = (start + n) % capacity
        size -= n
        if (size == 0) start = 0
    }
}
