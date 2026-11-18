package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets
import org.netmap.capture.TestPackets.addr
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.packet.ServerName
import org.netmap.capture.u16
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.Protocol
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.random.Random

class TunEngineTcpTest {
    private val tun = FakeTun()
    private val listener = RecordingListener()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val port = server.localPort
    private val engine = TunEngine(
        tun, SocketProtector.NONE, listener,
        EngineConfig(CaptureMode.FULL, addr("10.111.222.53"), null, InetSocketAddress(InetAddress.getLoopbackAddress(), 1)),
    ).also { it.start() }

    @After
    fun tearDown() {
        engine.stop()
        server.close()
    }

    private fun client(sPort: Int = 40000 + Random.nextInt(20000), dPort: Int = port) =
        AppTcpClient(tun, APP, sPort, "127.0.0.1", dPort)

    private fun waitFor(ms: Long = 5000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(20)
        }
        return cond()
    }

    @Test
    fun echoRoundTripAndGracefulClose() {
        thread(isDaemon = true) {
            server.accept().use { s ->
                val buf = ByteArray(64)
                val n = s.getInputStream().read(buf)
                s.getOutputStream().write(buf, 0, n)
                // auf FIN der App warten, dann schließen
                while (s.getInputStream().read(buf) >= 0) Unit
            }
        }
        val c = client()
        assertTrue(c.connect())
        assertTrue(c.synAckMss in 536..1460)
        assertTrue(c.write("hello".toByteArray()))
        assertTrue(c.pump { c.received.size() == 5 })
        assertEquals("hello", c.received.toString())
        c.fin()
        assertTrue("FIN von der Engine", c.pump { c.finReceived })
        assertTrue(waitFor { listener.closed.isNotEmpty() })
        val f = listener.closed.single()
        assertEquals(Protocol.TCP, f.protocol)
        assertEquals(5L, f.bytesOut)
        assertEquals(5L, f.bytesIn)
        assertEquals(port, f.remotePort)
        assertEquals(0, engine.stats.activeFlows)
    }

    @Test
    fun largeDownloadArrivesIntact() {
        val data = Random(5).nextBytes(3 * 1024 * 1024)
        thread(isDaemon = true) {
            server.accept().use { s -> s.getOutputStream().write(data) }
        }
        val c = client()
        assertTrue(c.connect())
        assertTrue(c.pump(30_000) { c.finReceived })
        assertEquals(data.size, c.received.size())
        assertArrayEquals(sha(data), sha(c.received.toByteArray()))
        c.fin()
        assertTrue(waitFor { listener.closed.isNotEmpty() })
        assertEquals(data.size.toLong(), listener.closed.single().bytesIn)
    }

    @Test
    fun largeUploadArrivesIntact() {
        val data = Random(6).nextBytes(2 * 1024 * 1024)
        val got = ByteArrayOutputStream()
        val done = thread(isDaemon = true) {
            server.accept().use { s ->
                s.getInputStream().copyTo(got)
                s.getOutputStream().write("ok".toByteArray())
            }
        }
        val c = client()
        assertTrue(c.connect())
        assertTrue(c.write(data, timeoutMs = 30_000))
        c.fin()
        assertTrue(c.pump(10_000) { c.received.size() == 2 && c.finReceived })
        done.join(5000)
        assertArrayEquals(sha(data), sha(got.toByteArray()))
    }

    @Test
    fun refusedConnectionGetsReset() {
        val closedPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val c = client(dPort = closedPort)
        assertFalse(c.connect())
        assertTrue(c.reset)
        assertTrue(waitFor { engine.stats.activeFlows == 0 })
    }

    @Test
    fun appResetClosesRemoteSocket() {
        var remoteSawEnd = false
        val t = thread(isDaemon = true) {
            server.accept().use { s ->
                remoteSawEnd = try {
                    s.getInputStream().read() < 0
                } catch (e: java.io.IOException) {
                    true
                }
            }
        }
        val c = client()
        assertTrue(c.connect())
        Thread.sleep(100)
        c.rst()
        t.join(3000)
        assertTrue(remoteSawEnd)
        assertTrue(waitFor { listener.closed.isNotEmpty() })
    }

    @Test
    fun retransmitsUnacknowledgedData() {
        thread(isDaemon = true) {
            server.accept().use { s ->
                s.getOutputStream().write("data!".toByteArray())
                Thread.sleep(3000)
            }
        }
        val c = client()
        assertTrue(c.connect())
        c.autoAck = false
        // Erstes Segment ankommen lassen, aber nicht bestätigen
        assertTrue(c.pump { c.seenSeqs.size >= 2 })
        assertEquals("gleiche Sequenznummer erneut gesendet", c.seenSeqs[0], c.seenSeqs[1])
        assertEquals("data!", c.received.toString())
    }

    @Test
    fun clientHelloOverTwoSegmentsGivesSni() {
        thread(isDaemon = true) { server.accept().use { s -> s.getInputStream().readNBytes(5000) } }
        val hello = clientHello("split.example.net", 2500)
        val c = client()
        assertTrue(c.connect())
        assertTrue(c.write(hello, segment = 1400))
        assertTrue(waitFor { listener.payloads.isNotEmpty() })
        val data = listener.payloads.single().second
        assertEquals(ServerName.Result.Found("split.example.net"), ServerName.parse(data, 0, data.size))
    }

    @Test
    fun udpIsRelayedInFullMode() {
        val echo = DatagramSocket(0, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            val buf = ByteArray(2000)
            val p = DatagramPacket(buf, buf.size)
            echo.receive(p)
            echo.send(DatagramPacket(buf, p.length, p.socketAddress))
        }
        tun.toEngine.put(TestPackets.udp(APP, 5353, "127.0.0.1", echo.localPort, "ping-udp".toByteArray()))
        var reply: String? = null
        val ip = IpPacket()
        val end = System.currentTimeMillis() + 3000
        while (reply == null && System.currentTimeMillis() < end) {
            val p = tun.next(200) ?: continue
            if (ip.parse(p, p.size) && ip.protocol == 17 && p.u16(ip.l4Off + 2) == 5353) {
                reply = String(p, ip.l4Off + 8, ip.end - ip.l4Off - 8)
            }
        }
        echo.close()
        assertEquals("ping-udp", reply)
    }

    @Test
    fun manyParallelConnections() {
        val n = 40
        thread(isDaemon = true) {
            repeat(n) {
                val s = server.accept()
                thread(isDaemon = true) {
                    s.use { x ->
                        val b = x.getInputStream().readNBytes(4)
                        x.getOutputStream().write(b)
                    }
                }
            }
        }
        // Ein Client nach dem anderen aufbauen, Pakete teilen sich aber dasselbe TUN.
        repeat(n) { i ->
            val c = client(sPort = 20000 + i)
            assertTrue(c.connect())
            assertTrue(c.write(byteArrayOf(1, 2, 3, i.toByte())))
            assertTrue(c.pump { c.received.size() == 4 && c.finReceived })
            c.fin()
        }
        assertTrue(waitFor(10_000) { listener.closed.size == n })
        assertEquals(n.toLong(), engine.stats.totalFlows)
    }

    @Test
    fun dotToVirtualDnsIsRejectedWithoutFlow() {
        val c = AppTcpClient(tun, APP, 41853, "10.111.222.53", 853)
        assertFalse(c.connect())
        assertTrue(c.reset)
        assertEquals(0, listener.started.size)
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)

    private fun clientHello(sni: String, pad: Int): ByteArray {
        val name = sni.toByteArray()
        val ext = ByteArrayOutputStream().apply {
            write(0x00); write(0x15); write(pad ushr 8); write(pad and 0xFF); write(ByteArray(pad))
            write(0); write(0)
            val listLen = 3 + name.size
            write((listLen + 2) ushr 8); write((listLen + 2) and 0xFF)
            write(listLen ushr 8); write(listLen and 0xFF)
            write(0); write(name.size ushr 8); write(name.size and 0xFF); write(name)
        }.toByteArray()
        val body = ByteArrayOutputStream().apply {
            write(3); write(3); write(ByteArray(32)); write(0)
            write(0); write(2); write(0x13); write(0x01)
            write(1); write(0)
            write(ext.size ushr 8); write(ext.size and 0xFF); write(ext)
        }.toByteArray()
        val hs = byteArrayOf(1, 0, (body.size ushr 8).toByte(), body.size.toByte()) + body
        return byteArrayOf(0x16, 3, 1, (hs.size ushr 8).toByte(), hs.size.toByte()) + hs
    }

    companion object {
        const val APP = "10.111.222.1"
    }
}
