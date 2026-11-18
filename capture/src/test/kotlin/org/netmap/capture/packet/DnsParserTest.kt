package org.netmap.capture.packet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.TestPackets
import java.net.InetAddress
import kotlin.random.Random

class DnsParserTest {

    @Test
    fun parsesAnswersWithCompression() {
        val r = TestPackets.dnsResponse(0x1234, "Example.ORG", listOf("93.184.216.34", "93.184.216.35"))
        val m = DnsParser.parse(r, 0, r.size)!!
        assertEquals(0x1234, m.id)
        assertTrue(m.isResponse)
        assertEquals("example.org", m.question)
        assertEquals(listOf(InetAddress.getByName("93.184.216.34"), InetAddress.getByName("93.184.216.35")), m.addresses)
        assertEquals(300, m.minTtl)
    }

    @Test
    fun parsesCnameChainAndAaaa() {
        val r = TestPackets.dnsResponse(7, "www.example.com", listOf("2606:2800:220:1::1"), cname = "edge.cdn.net", type = 28)
        val m = DnsParser.parse(r, 0, r.size)!!
        assertEquals("www.example.com", m.question)
        assertEquals(listOf("edge.cdn.net"), m.cnames)
        assertEquals(InetAddress.getByName("2606:2800:220:1::1"), m.addresses.single())
        assertEquals(28, m.questionType)
    }

    @Test
    fun parsesAtOffset() {
        val r = TestPackets.dnsResponse(1, "a.b", listOf("1.2.3.4"))
        val padded = ByteArray(r.size + 30)
        System.arraycopy(r, 0, padded, 30, r.size)
        assertEquals("a.b", DnsParser.parse(padded, 30, r.size)!!.question)
    }

    @Test
    fun queryHasNoAnswers() {
        val q = TestPackets.dnsQuery(5, "netmap.test")
        val m = DnsParser.parse(q, 0, q.size)!!
        assertEquals(false, m.isResponse)
        assertTrue(m.addresses.isEmpty())
    }

    @Test
    fun rejectsPointerLoopAndTruncation() {
        val r = TestPackets.dnsResponse(1, "loop.test", listOf("1.2.3.4"))
        // Fragename durch Zeiger auf sich selbst ersetzen
        val loop = r.copyOf()
        loop[12] = 0xC0.toByte(); loop[13] = 12
        assertNull(DnsParser.parse(loop, 0, loop.size))
        for (cut in 0 until r.size) DnsParser.parse(r, 0, cut)
        assertNull(DnsParser.parse(r, 0, 11))
        assertNull(DnsParser.parse(r, r.size - 2, 12)) // außerhalb des Arrays
        assertEquals(0L, DnsParser.safetyNetHits)
    }

    @Test
    fun fuzzRandomAndMutated() {
        val rnd = Random(1)
        val seeds = listOf(
            TestPackets.dnsResponse(1, "example.org", listOf("1.2.3.4", "5.6.7.8")),
            TestPackets.dnsResponse(2, "www.example.com", listOf("2001:db8::1"), cname = "x.example.net", type = 28),
            TestPackets.dnsQuery(3, "a.very.long.name.with.many.labels.example"),
        )
        val buf = ByteArray(600)
        repeat(300_000) { i ->
            val len: Int
            if (i % 3 == 0) {
                len = rnd.nextInt(0, 300)
                rnd.nextBytes(buf, 0, len)
            } else {
                val s = seeds[i % seeds.size]
                len = minOf(buf.size, s.size + rnd.nextInt(-10, 10).coerceAtLeast(-s.size))
                System.arraycopy(s, 0, buf, 0, minOf(s.size, len))
                repeat(rnd.nextInt(1, 6)) { if (len > 0) buf[rnd.nextInt(len)] = rnd.nextInt(256).toByte() }
            }
            DnsParser.parse(buf, 0, len)
        }
        assertEquals("Grenzprüfungen haben ein Paket übersehen", 0L, DnsParser.safetyNetHits)
    }
}
