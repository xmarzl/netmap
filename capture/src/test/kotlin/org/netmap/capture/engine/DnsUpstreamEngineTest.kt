package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets
import org.netmap.capture.TestPackets.addr
import org.netmap.capture.dns.DnsUpstream
import org.netmap.capture.packet.Checksum
import org.netmap.capture.packet.DnsParser
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.u16
import org.netmap.core.model.CaptureMode
import java.net.InetAddress
import java.net.InetSocketAddress

/** Der DNS-Weg über DnsUpstream muss die Antwort an den richtigen Absender zurückgeben. */
class DnsUpstreamEngineTest {
    private val tun = FakeTun()
    private val listener = RecordingListener()
    private var engine: TunEngine? = null

    private val upstream = object : DnsUpstream {
        override fun query(request: ByteArray): ByteArray? {
            val q = DnsParser.parse(request, 0, request.size)!!
            return TestPackets.dnsResponse(q.id, q.question!!, listOf("93.184.216.34"))
        }

        override fun close() {}
    }

    private fun start(): TunEngine {
        val config = EngineConfig(
            mode = CaptureMode.FULL,
            virtualDns4 = addr("10.111.222.53"),
            virtualDns6 = null,
            upstreamDns = InetSocketAddress(InetAddress.getLoopbackAddress(), 1),
        )
        return TunEngine(tun, SocketProtector.NONE, listener, config, dnsUpstream = upstream).also {
            engine = it
            it.start()
        }
    }

    @After
    fun tearDown() {
        engine?.stop()
    }

    @Test
    fun answerGoesBackToTheAskingApp() {
        start()
        // Vorher anderer Verkehr, damit ein veralteter Schlüssel auffällt
        tun.toEngine.put(TestPackets.udp("10.111.222.9", 50000, "192.0.2.77", 9999, ByteArray(5)))
        tun.toEngine.put(TestPackets.udp("10.111.222.1", 40000, "10.111.222.53", 53, TestPackets.dnsQuery(0x1111, "example.org")))
        var found = false
        val end = System.currentTimeMillis() + 5000
        while (!found && System.currentTimeMillis() < end) {
            val out = tun.next(500) ?: continue
            val ip = IpPacket()
            if (!ip.parse(out, out.size) || ip.protocol != 17) continue
            if (out.u16(ip.l4Off) != 53) continue
            assertArrayEquals(addr("10.111.222.1"), out.copyOfRange(ip.dstOff, ip.dstOff + ip.addrLen))
            assertArrayEquals(addr("10.111.222.53"), out.copyOfRange(ip.srcOff, ip.srcOff + ip.addrLen))
            assertEquals(40000, out.u16(ip.l4Off + 2))
            // Prüfsummen müssen stimmen, sonst verwirft Android die Antwort
            assertEquals(0, Checksum.finish(Checksum.sum(out, 0, 20)))
            assertTrue(Checksum.verifyTransport(out, ip.srcOff, ip.dstOff, ip.addrLen, 17, ip.l4Off, ip.end - ip.l4Off))
            val a = DnsParser.parse(out, ip.l4Off + 8, ip.end - ip.l4Off - 8)!!
            assertEquals(0x1111, a.id)
            assertTrue(a.addresses.isNotEmpty())
            found = true
        }
        assertTrue("DNS-Antwort kam nicht beim Absender an", found)
    }
}
