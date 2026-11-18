package org.netmap.geo

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress

/**
 * Minimaler MMDB-Schreiber für Tests (Format-Spezifikation MaxMind DB 2.0):
 * IPv6-Baum, Record-Größe 24 Bit, Daten als Maps/Strings/Doubles.
 */
class MmdbWriter {
    private class Node {
        var left: Any? = null // Node | Int (Daten-Offset) | null
        var right: Any? = null
    }

    private val root = Node()
    private val data = ByteArrayOutputStream()

    fun insert(cidr: String, record: Map<String, Any>) {
        val (a, l) = cidr.split('/')
        val addr = InetAddress.getByName(a).address
        val bits: ByteArray
        val len: Int
        if (addr.size == 4) {
            bits = ByteArray(12) + addr
            len = 96 + l.toInt()
        } else {
            bits = addr
            len = l.toInt()
        }
        val offset = data.size()
        encode(record, data)
        var node = root
        for (i in 0 until len) {
            val bit = (bits[i / 8].toInt() ushr (7 - i % 8)) and 1
            if (i == len - 1) {
                if (bit == 0) node.left = offset else node.right = offset
            } else {
                val child = (if (bit == 0) node.left else node.right) as? Node ?: Node().also {
                    if (bit == 0) node.left = it else node.right = it
                }
                node = child
            }
        }
    }

    fun write(file: File) {
        val nodes = ArrayList<Node>()
        val index = HashMap<Node, Int>()
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            index[n] = nodes.size
            nodes += n
            (n.left as? Node)?.let { queue.addLast(it) }
            (n.right as? Node)?.let { queue.addLast(it) }
        }
        val count = nodes.size
        val out = ByteArrayOutputStream()
        fun rec(v: Any?): Int = when (v) {
            null -> count
            is Node -> index[v]!!
            is Int -> count + 16 + v
            else -> error("bad")
        }
        for (n in nodes) {
            for (v in listOf(rec(n.left), rec(n.right))) {
                out.write(v ushr 16); out.write(v ushr 8); out.write(v)
            }
        }
        out.write(ByteArray(16))
        out.write(data.toByteArray())
        out.write(byteArrayOf(0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte()))
        out.write("MaxMind.com".toByteArray())
        encode(
            linkedMapOf(
                "binary_format_major_version" to U16(2),
                "binary_format_minor_version" to U16(0),
                "build_epoch" to U64(1_700_000_000),
                "database_type" to "DBIP-City-Lite-Test",
                "description" to mapOf("en" to "test"),
                "ip_version" to U16(6),
                "languages" to listOf("en", "de"),
                "node_count" to U32(count.toLong()),
                "record_size" to U16(24),
            ),
            out,
        )
        file.writeBytes(out.toByteArray())
    }

    class U16(val v: Int)
    class U32(val v: Long)
    class U64(val v: Long)

    private fun encode(v: Any, o: ByteArrayOutputStream) {
        when (v) {
            is String -> { val b = v.toByteArray(); ctrl(2, b.size, o); o.write(b) }
            is Double -> { ctrl(3, 8, o); val l = java.lang.Double.doubleToLongBits(v); for (i in 7 downTo 0) o.write((l ushr (8 * i)).toInt()) }
            is U16 -> uint(5, v.v.toLong(), 2, o)
            is U32 -> uint(6, v.v, 4, o)
            is U64 -> uint(9, v.v, 8, o)
            is Map<*, *> -> { ctrl(7, v.size, o); for ((k, x) in v) { encode(k as String, o); encode(x!!, o) } }
            is List<*> -> { ctrl(11, v.size, o); for (x in v) encode(x!!, o) }
            else -> error("type ${v.javaClass}")
        }
    }

    private fun uint(type: Int, v: Long, maxBytes: Int, o: ByteArrayOutputStream) {
        var n = 0
        while (n < maxBytes && (v ushr (8 * n)) != 0L) n++
        ctrl(type, n, o)
        for (i in n - 1 downTo 0) o.write((v ushr (8 * i)).toInt())
    }

    private fun ctrl(type: Int, size: Int, o: ByteArrayOutputStream) {
        require(size < 29)
        if (type <= 7) o.write((type shl 5) or size) else { o.write(size); o.write(type - 7) }
    }
}
