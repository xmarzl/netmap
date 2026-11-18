package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets
import org.netmap.capture.TestPackets.addr
import org.netmap.capture.packet.Checksum
import org.netmap.capture.packet.DnsParser
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.u16
import org.netmap.core.model.CaptureMode
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread
import kotlin.random.Random

class TunEngineUdpTest {
    private val server = DatagramSocket(0, InetAddress.getLoopbackAddress())
    private val tun = FakeTun()
    private val listener = RecordingListener()
    private var engine: TunEngine? = null

    private fun engine(mode: CaptureMode = CaptureMode.DNS): TunEngine {
        val config = EngineConfig(
            mode = mode,
            virtualDns4 = addr(VDNS4),
            virtualDns6 = addr(VDNS6),
            upstreamDns = InetSocketAddress(server.localAddress, server.localPort),
        )
        return TunEngine(tun, SocketProtector.NONE, listener, config).also {
            engine = it
            it.start()
        }
    }

    /** Fake-Upstream: beantwortet jede Frage mit 93.184.216.34. */
    private fun serveDns(count: Int = 1) = thread(isDaemon = true) {
        repeat(count) {
            val buf = ByteArray(1500)
            val p = DatagramPacket(buf, buf.size)
            server.receive(p)
            val q = DnsParser.parse(buf, 0, p.length)!!
            val resp = TestPackets.dnsResponse(q.id, q.question!!, listOf("93.184.216.34"))
            server.send(DatagramPacket(resp, resp.size, p.socketAddress))
        }
    }

    @After
    fun tearDown() {
        engine?.stop()
        server.close()
    }

    @Test
    fun forwardsDnsOverIpv4() = roundTrip(CLIENT4, VDNS4)

    @Test
    fun forwardsDnsOverIpv6() = roundTrip(CLIENT6, VDNS6)

    private fun roundTrip(client: String, vdns: String) {
        serveDns()
        engine()
        val query = TestPackets.dnsQuery(0x4242, "example.org")
        tun.toEngine.put(TestPackets.udp(client, 40000, vdns, 53, query))

        val out = tun.next()!!
        val ip = IpPacket()
        assertTrue(ip.parse(out, out.size))
        assertEquals(17, ip.protocol)
        assertArrayEquals(addr(vdns), out.copyOfRange(ip.srcOff, ip.srcOff + ip.addrLen))
        assertArrayEquals(addr(client), out.copyOfRange(ip.dstOff, ip.dstOff + ip.addrLen))
        assertEquals(53, out.u16(ip.l4Off))
        assertEquals(40000, out.u16(ip.l4Off + 2))
        if (ip.version == 4) assertEquals(0, Checksum.finish(Checksum.sum(out, 0, 20)))
        assertTrue(Checksum.verifyTransport(out, ip.srcOff, ip.dstOff, ip.addrLen, 17, ip.l4Off, ip.end - ip.l4Off))
        val answer = DnsParser.parse(out, ip.l4Off + 8, ip.end - ip.l4Off - 8)!!
        assertEquals(0x4242, answer.id)
        assertEquals(InetAddress.getByName("93.184.216.34"), answer.addresses.single())

        Thread.sleep(100)
        assertEquals(1, listener.started.size)
        val flow = listener.started.single()
        assertTrue(flow.isVirtualDns)
        assertEquals(InetAddress.getByName(client), flow.localAddress)
        assertEquals(40000, flow.localPort)
        assertEquals(query.size.toLong(), flow.bytesOut)
        assertEquals(1, listener.dns.size)
    }

    @Test
    fun dnsModeIgnoresOtherTraffic() {
        engine()
        tun.toEngine.put(TestPackets.udp(CLIENT4, 1000, "192.0.2.1", 9999, ByteArray(10)))
        assertNull(tun.next(300))
        assertEquals(0, listener.started.size)
    }

    @Test
    fun tcpToClosedPortGetsReset() {
        engine()
        tun.toEngine.put(TestPackets.tcp(CLIENT4, 41000, VDNS4, 53, seq = 1000, ack = 0, flags = 0x02))
        val out = tun.next()!!
        val ip = IpPacket()
        assertTrue(ip.parse(out, out.size))
        assertEquals(6, ip.protocol)
        assertEquals(0x14, out[ip.l4Off + 13].toInt() and 0xFF) // RST+ACK
        assertEquals(1001, org.netmap.capture.packet.Bytes.u32(out, ip.l4Off + 8))
        assertTrue(Checksum.verifyTransport(out, ip.srcOff, ip.dstOff, ip.addrLen, 6, ip.l4Off, ip.end - ip.l4Off))
    }

    @Test
    fun survivesGarbage() {
        val e = engine()
        val r = Random(3)
        repeat(20_000) {
            val len = r.nextInt(1, 200)
            val p = ByteArray(len).also { r.nextBytes(it) }
            if (r.nextBoolean()) p[0] = 0x45
            tun.toEngine.put(p)
        }
        // Gültiges Paket danach muss noch beantwortet werden
        serveDns()
        Thread.sleep(500)
        tun.fromEngine.clear()
        tun.toEngine.put(TestPackets.udp(CLIENT4, 40001, VDNS4, 53, TestPackets.dnsQuery(9, "after.fuzz")))
        var found = false
        val deadline = System.currentTimeMillis() + 3000
        while (!found && System.currentTimeMillis() < deadline) {
            val out = tun.next(500) ?: continue
            val ip = IpPacket()
            if (ip.parse(out, out.size) && ip.protocol == 17 && out.u16(ip.l4Off + 2) == 40001) found = true
        }
        assertTrue(found)
        assertTrue(e.isRunning)
        assertNull(e.failure)
    }

    companion object {
        const val CLIENT4 = "10.111.222.1"
        const val VDNS4 = "10.111.222.53"
        const val CLIENT6 = "fd6e:6574:6d61:7000::1"
        const val VDNS6 = "fd6e:6574:6d61:7000::53"
    }
}
