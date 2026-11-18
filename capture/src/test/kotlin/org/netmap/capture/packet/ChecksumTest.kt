package org.netmap.capture.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.TestPackets

class ChecksumTest {
    @Test
    fun ipv4HeaderKnownVector() {
        // Beispiel aus RFC 1071 / Wikipedia: Prüfsumme 0xB861
        val h = intArrayOf(0x45, 0x00, 0x00, 0x73, 0x00, 0x00, 0x40, 0x00, 0x40, 0x11, 0x00, 0x00,
            0xc0, 0xa8, 0x00, 0x01, 0xc0, 0xa8, 0x00, 0xc7).map { it.toByte() }.toByteArray()
        assertEquals(0xB861, Checksum.ipv4Header(h, 0, 20))
    }

    @Test
    fun builtUdpPacketsVerify() {
        for ((src, dst) in listOf("10.0.0.1" to "9.9.9.9", "fd00::1" to "2620:fe::fe")) {
            val p = TestPackets.udp(src, 1234, dst, 53, ByteArray(33) { it.toByte() })
            val ip = IpPacket()
            assertTrue(ip.parse(p, p.size))
            if (ip.version == 4) assertEquals(0, Checksum.finish(Checksum.sum(p, 0, 20)))
            assertTrue(Checksum.verifyTransport(p, ip.srcOff, ip.dstOff, ip.addrLen, 17, ip.l4Off, ip.end - ip.l4Off))
        }
    }

    @Test
    fun builtTcpPacketsVerify() {
        for ((src, dst) in listOf("10.0.0.1" to "1.1.1.1", "fd00::1" to "2a00::1")) {
            val p = TestPackets.tcp(src, 40000, dst, 443, 1, 2, 0x18, payload = ByteArray(101) { 7 }, mss = 1460)
            val ip = IpPacket()
            assertTrue(ip.parse(p, p.size))
            assertTrue(Checksum.verifyTransport(p, ip.srcOff, ip.dstOff, ip.addrLen, 6, ip.l4Off, ip.end - ip.l4Off))
        }
    }

    @Test
    fun oddLengthIsPadded() {
        val b = byteArrayOf(0x01, 0x02, 0x03)
        assertEquals(0x0102L + 0x0300L, Checksum.sum(b, 0, 3))
    }
}
