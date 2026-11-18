package org.netmap.capture.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class ServerNameTest {

    private fun clientHello(sni: String, padExtensions: Int = 0): ByteArray {
        val ext = ByteArrayOutputStream()
        // irrelevante Erweiterung vor SNI (Chrome mischt die Reihenfolge)
        if (padExtensions > 0) {
            ext.write(0x00); ext.write(0x15) // padding
            ext.write(padExtensions ushr 8); ext.write(padExtensions and 0xFF)
            ext.write(ByteArray(padExtensions))
        }
        val name = sni.toByteArray()
        ext.write(0); ext.write(0) // server_name
        val listLen = 3 + name.size
        ext.write((listLen + 2) ushr 8); ext.write((listLen + 2) and 0xFF)
        ext.write(listLen ushr 8); ext.write(listLen and 0xFF)
        ext.write(0)
        ext.write(name.size ushr 8); ext.write(name.size and 0xFF)
        ext.write(name)
        val e = ext.toByteArray()

        val body = ByteArrayOutputStream()
        body.write(0x03); body.write(0x03)
        body.write(ByteArray(32))
        body.write(32); body.write(ByteArray(32)) // Session-ID
        body.write(0); body.write(4); body.write(byteArrayOf(0x13, 0x01, 0x13, 0x02))
        body.write(1); body.write(0)
        body.write(e.size ushr 8); body.write(e.size and 0xFF)
        body.write(e)
        val b = body.toByteArray()

        val hs = ByteArrayOutputStream()
        hs.write(0x01)
        hs.write(0); hs.write(b.size ushr 8); hs.write(b.size and 0xFF)
        hs.write(b)
        val h = hs.toByteArray()

        val rec = ByteArrayOutputStream()
        rec.write(0x16); rec.write(0x03); rec.write(0x01)
        rec.write(h.size ushr 8); rec.write(h.size and 0xFF)
        rec.write(h)
        return rec.toByteArray()
    }

    @Test
    fun findsSni() {
        val ch = clientHello("Signal.ORG")
        assertEquals(ServerName.Result.Found("signal.org"), ServerName.parse(ch, 0, ch.size))
    }

    @Test
    fun needsMoreWhenSplitAcrossSegments() {
        val ch = clientHello("example.com", padExtensions = 1700)
        val r = ServerName.parse(ch, 0, 1400)
        assertTrue(r is ServerName.Result.NeedMore)
        assertEquals(ch.size, (r as ServerName.Result.NeedMore).expectedLength)
        assertEquals(ServerName.Result.Found("example.com"), ServerName.parse(ch, 0, ch.size))
    }

    @Test
    fun httpHost() {
        val req = "GET /x HTTP/1.1\r\nUser-Agent: t\r\nHOST: Example.net:8080\r\n\r\n".toByteArray()
        assertEquals(ServerName.Result.Found("example.net"), ServerName.parse(req, 0, req.size))
        val v6 = "GET / HTTP/1.1\r\nHost: [2001:db8::1]:80\r\n\r\n".toByteArray()
        assertEquals(ServerName.Result.Found("2001:db8::1"), ServerName.parse(v6, 0, v6.size))
    }

    @Test
    fun otherDataIsNone() {
        val ssh = "SSH-2.0-OpenSSH\r\n".toByteArray()
        assertEquals(ServerName.Result.None, ServerName.parse(ssh, 0, ssh.size))
    }

    @Test
    fun fuzz() {
        val rnd = Random(7)
        val seed = clientHello("fuzz.example", padExtensions = 50)
        val buf = ByteArray(seed.size + 64)
        repeat(200_000) { i ->
            val len = rnd.nextInt(0, buf.size)
            if (i % 2 == 0) rnd.nextBytes(buf, 0, len) else {
                System.arraycopy(seed, 0, buf, 0, minOf(seed.size, len))
                repeat(3) { if (len > 0) buf[rnd.nextInt(len)] = rnd.nextInt(256).toByte() }
            }
            ServerName.parse(buf, 0, len)
        }
        assertEquals(0L, ServerName.safetyNetHits)
    }
}
