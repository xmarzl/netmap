package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets.addr
import org.netmap.core.model.CaptureMode
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.random.Random

/** TCP über IPv6: Die App im TUN verbindet zu einem IPv6-Ziel, die Engine muss SYN-ACK senden. */
class TunEngineTcpV6Test {
    private val tun = FakeTun()
    private val listener = RecordingListener()
    private val server: ServerSocket? = runCatching {
        ServerSocket(0, 50, InetAddress.getByName("::1"))
    }.getOrNull()
    private val engine = TunEngine(
        tun, SocketProtector.NONE, listener,
        EngineConfig(
            CaptureMode.FULL, addr("10.111.222.53"), addr("fd6e:6574:6d61:7000::53"),
            InetSocketAddress(InetAddress.getLoopbackAddress(), 1),
        ),
    ).also { it.start() }

    @After
    fun tearDown() {
        engine.stop()
        server?.close()
    }

    @Test
    fun echoOverIpv6() {
        assumeTrue("kein IPv6-Loopback auf diesem Rechner", server != null)
        val srv = server!!
        thread(isDaemon = true) {
            runCatching {
                srv.accept().use { s ->
                    val buf = ByteArray(64)
                    val n = s.getInputStream().read(buf)
                    s.getOutputStream().write(buf, 0, n)
                    while (s.getInputStream().read(buf) >= 0) Unit
                }
            }
        }
        val c = AppTcpClient(tun, "fd6e:6574:6d61:7000::1", 40000 + Random.nextInt(20000), "::1", srv.localPort)
        assertTrue("SYN-ACK über IPv6", c.connect())
        assertTrue(c.write("hallo".toByteArray()))
        assertTrue(c.pump { c.received.size() == 5 })
        assertEquals("hallo", c.received.toString())
    }
}
