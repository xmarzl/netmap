package org.netmap.capture.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PayloadInfoTest {
    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())

    private fun clientHello(alpn: List<String>): ByteArray {
        val list = alpn.fold(ByteArray(0)) { a, n -> a + byteArrayOf(n.length.toByte()) + n.toByteArray() }
        val ext = u16(16) + u16(list.size + 2) + u16(list.size) + list
        val body = byteArrayOf(0x03, 0x03) + ByteArray(32) + byteArrayOf(0) + u16(2) + u16(0x1301) +
            byteArrayOf(1, 0) + u16(ext.size) + ext
        val hs = byteArrayOf(0x01, 0, (body.size shr 8).toByte(), body.size.toByte()) + body
        return byteArrayOf(0x16, 0x03, 0x01) + u16(hs.size) + hs
    }

    @Test fun alpnH2AndHttp11() {
        val b = clientHello(listOf("h2", "http/1.1"))
        assertEquals("h2,http/1.1", PayloadInfo.alpn(b, 0, b.size))
    }

    @Test fun alpnMissingOrNotTls() {
        val none = "GET / HTTP/1.1\r\n".toByteArray()
        assertNull(PayloadInfo.alpn(none, 0, none.size))
        assertNull(PayloadInfo.alpn(ByteArray(3), 0, 3))
    }

    @Test fun alpnTruncatedDoesNotCrash() {
        val b = clientHello(listOf("h2"))
        assertNull(PayloadInfo.alpn(b, 0, 20))
    }

    @Test fun httpRequestLineCutsAtCrLf() {
        val b = "GET /index.html?x=1 HTTP/1.1\r\nHost: example.org\r\nCookie: secret\r\n\r\n".toByteArray()
        assertEquals("GET /index.html?x=1 HTTP/1.1", PayloadInfo.httpRequestLine(b, 0, b.size))
    }

    @Test fun httpRequestLineLimitedAndNonHttp() {
        val long = ("GET /" + "a".repeat(500) + " HTTP/1.1\r\n").toByteArray()
        assertEquals(PayloadInfo.MAX_LINE, PayloadInfo.httpRequestLine(long, 0, long.size)!!.length)
        val tls = clientHello(listOf("h2"))
        assertNull(PayloadInfo.httpRequestLine(tls, 0, tls.size))
    }
}
