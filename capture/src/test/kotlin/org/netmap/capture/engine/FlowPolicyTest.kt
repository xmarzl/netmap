package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets.addr
import org.netmap.core.model.CaptureMode
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.random.Random

class FlowPolicyTest {
    private val tun = FakeTun()
    private val listener = RecordingListener()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val port = server.localPort
    @Volatile private var allowAll = false
    private val engine = TunEngine(
        tun, SocketProtector.NONE, listener,
        EngineConfig(CaptureMode.FULL, addr("10.111.222.53"), null, InetSocketAddress(InetAddress.getLoopbackAddress(), 1)),
        policy = FlowPolicy { allowAll },
    ).also { it.start() }

    @After
    fun tearDown() {
        engine.stop()
        server.close()
    }

    private fun client() = AppTcpClient(tun, "10.111.222.1", 40000 + Random.nextInt(20000), "127.0.0.1", port)

    @Test
    fun blockedTcpGetsRstAndNoSocketIsOpened() {
        var accepted = false
        thread(isDaemon = true) { runCatching { server.accept().close(); accepted = true } }
        val c = client()
        assertFalse(c.connect())
        assertTrue("RST von der Engine", c.reset)
        Thread.sleep(300)
        assertFalse("Der Server darf nichts sehen", accepted)
        assertTrue(listener.started.single().blocked)
        assertEquals(0, engine.stats.activeFlows)
    }

    @Test
    fun allowedTcpStillConnects() {
        allowAll = true
        thread(isDaemon = true) { runCatching { server.accept().use { Thread.sleep(500) } } }
        val c = client()
        assertTrue(c.connect())
        assertFalse(listener.started.single().blocked)
    }
}
