package org.netmap.capture.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.TestPackets
import kotlin.random.Random

class IpPacketTest {
    private val ip = IpPacket()

    @Test
    fun parsesIpv4Udp() {
        val p = TestPackets.udp("10.111.222.1", 5000, "10.111.222.53", 53, ByteArray(20))
        assertTrue(ip.parse(p, p.size))
        assertEquals(4, ip.version)
        assertEquals(17, ip.protocol)
        assertEquals(20, ip.l4Off)
        assertEquals(p.size, ip.end)
    }

    @Test
    fun parsesIpv6WithExtensionHeader() {
        val inner = TestPackets.udp("fd00::1", 5000, "fd00::53", 53, ByteArray(10))
        // Hop-by-Hop-Header (8 Byte) zwischen IPv6-Header und UDP einfügen
        val p = ByteArray(inner.size + 8)
        System.arraycopy(inner, 0, p, 0, 40)
        p[6] = 0 // next = Hop-by-Hop
        p[40] = 17 // dahinter UDP
        p[41] = 0 // Länge (0+1)*8
        System.arraycopy(inner, 40, p, 48, inner.size - 40)
        Bytes.put16(p, 4, inner.size - 40 + 8)
        assertTrue(ip.parse(p, p.size))
        assertEquals(6, ip.version)
        assertEquals(17, ip.protocol)
        assertEquals(48, ip.l4Off)
    }

    @Test
    fun rejectsFragmentsAndGarbage() {
        val p = TestPackets.udp("10.0.0.1", 1, "10.0.0.2", 2, ByteArray(4))
        Bytes.put16(p, 6, 0x2000) // More Fragments
        assertFalse(ip.parse(p, p.size))
        assertFalse(ip.parse(ByteArray(0), 0))
        assertFalse(ip.parse(byteArrayOf(0x45), 1))
        assertFalse(ip.parse(ByteArray(40) { 0x60 }, 39))
    }

    @Test
    fun fuzzNeverThrows() {
        val r = Random(42)
        val buf = ByteArray(2048)
        repeat(200_000) {
            val len = r.nextInt(0, 120)
            r.nextBytes(buf, 0, len)
            if (r.nextBoolean() && len > 0) buf[0] = (if (r.nextBoolean()) 0x45 else 0x60).toByte()
            if (ip.parse(buf, len)) {
                assertTrue(ip.l4Off <= ip.end)
                assertTrue(ip.end <= len)
            }
        }
    }
}
