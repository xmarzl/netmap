package org.netmap.capture.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets.addr
import org.netmap.core.model.CaptureMode
import java.lang.management.ManagementFactory
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Misst Durchsatz und Speicher-Allokation des Engine-Threads bei einem großen Download.
 * Ziel der Spezifikation: keine Allokation pro Paket. Gemessen wird der Durchschnitt
 * über alle Pakete inkl. gelegentlicher Iteratoren des Selectors.
 */
class EngineBenchmarkTest {
    private val tun = FakeTun()
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val engine = TunEngine(
        tun, SocketProtector.NONE, RecordingListener(),
        EngineConfig(CaptureMode.FULL, addr("10.111.222.53"), null, InetSocketAddress(InetAddress.getLoopbackAddress(), 1)),
    ).also { it.start() }

    @After
    fun tearDown() {
        engine.stop()
        server.close()
    }

    private fun allocatedBytes(t: Thread): Long {
        val mx = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        return mx.getThreadAllocatedBytes(t.id)
    }

    @Test
    fun throughputAndAllocationPerPacket() {
        val size = 20 * 1024 * 1024
        val chunk = ByteArray(64 * 1024) { it.toByte() }
        thread(isDaemon = true) {
            server.accept().use { s ->
                val o = s.getOutputStream()
                var left = size
                while (left > 0) {
                    val n = minOf(left, chunk.size)
                    o.write(chunk, 0, n)
                    left -= n
                }
            }
        }
        val c = AppTcpClient(tun, "10.111.222.1", 45000, "127.0.0.1", server.localPort)
        assertTrue(c.connect())
        // Aufwärmen (JIT), dann messen
        assertTrue(c.pump(30_000) { c.received.size() >= 2 * 1024 * 1024 })
        val engineThread = Thread.getAllStackTraces().keys.first { it.name == "netmap-engine" }
        val packetsBefore = engine.stats.packetsFromApps + engine.stats.packetsToApps
        val allocBefore = allocatedBytes(engineThread) - tun.writerAllocatedBytes
        val t0 = System.nanoTime()
        val startBytes = c.received.size()
        assertTrue(c.pump(60_000) { c.finReceived })
        val seconds = (System.nanoTime() - t0) / 1e9
        val packets = engine.stats.packetsFromApps + engine.stats.packetsToApps - packetsBefore
        val alloc = allocatedBytes(engineThread) - tun.writerAllocatedBytes - allocBefore
        val mb = (c.received.size() - startBytes) / 1048576.0
        assertEquals(size, c.received.size())
        val perPacket = alloc.toDouble() / packets
        println("NETMAP-BENCH: %.1f MB in %.2f s = %.1f MB/s, %d Pakete, %.1f Byte Allokation pro Paket".format(mb, seconds, mb / seconds, packets, perPacket))
        assertTrue("Allokation pro Paket zu hoch: $perPacket", perPacket < 64)
    }
}
