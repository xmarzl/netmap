package org.netmap.capture.engine

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets
import org.netmap.capture.TestPackets.addr
import org.netmap.core.model.CaptureMode
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.random.Random

/**
 * Zufällige und verstümmelte Pakete im Vollmodus. Der Schutz-Callback verweigert jeden Socket,
 * damit der Test nie echte Verbindungen zu Zufallsadressen öffnet.
 */
class FullModeFuzzTest {
    private val refuse = object : SocketProtector {
        override fun protect(socket: Socket) = false
        override fun protect(socket: DatagramSocket) = false
    }

    @Test
    fun survivesGarbageAndMutatedPackets() {
        val tun = FakeTun()
        val engine = TunEngine(
            tun, refuse, RecordingListener(),
            EngineConfig(CaptureMode.FULL, addr("10.111.222.53"), addr("fd00::53"), InetSocketAddress(InetAddress.getLoopbackAddress(), 1)),
        )
        engine.start()
        val r = Random(11)
        val seeds = listOf(
            TestPackets.tcp("10.111.222.1", 40000, "198.51.100.1", 443, 1, 0, 0x02, mss = 1460),
            TestPackets.tcp("fd00::1", 40000, "2001:db8::1", 443, 1, 5, 0x18, payload = ByteArray(40)),
            TestPackets.udp("10.111.222.1", 5000, "198.51.100.2", 443, ByteArray(30)),
            TestPackets.udp("10.111.222.1", 5001, "10.111.222.53", 53, TestPackets.dnsQuery(1, "x.test")),
        )
        repeat(60_000) { i ->
            val p = if (i % 2 == 0) {
                ByteArray(r.nextInt(1, 160)).also { r.nextBytes(it); it[0] = if (r.nextBoolean()) 0x45 else 0x60 }
            } else {
                seeds[i % seeds.size].copyOf().also { b -> repeat(r.nextInt(1, 4)) { b[r.nextInt(b.size)] = r.nextInt(256).toByte() } }
            }
            tun.toEngine.put(p)
            if (i % 5000 == 0) tun.fromEngine.clear()
        }
        val deadline = System.currentTimeMillis() + 20_000
        while (tun.toEngine.isNotEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(50)
        Thread.sleep(300)
        assertTrue(engine.isRunning)
        assertNull(engine.failure)
        engine.stop()
    }
}
