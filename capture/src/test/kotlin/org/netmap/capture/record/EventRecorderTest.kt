package org.netmap.capture.record

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.capture.TestPackets
import org.netmap.capture.engine.Flow
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.GeoInfo
import org.netmap.core.model.GeoResolver
import org.netmap.core.model.Protocol
import java.net.InetAddress

class EventRecorderTest {
    private val repo = FakeRepository()
    private val geo = GeoResolver { ip ->
        when (ip.hostAddress) {
            "93.184.216.34" -> GeoInfo("US", "United States", "Los Angeles", 34.05, -118.24)
            "2001:db8:0:0:0:0:0:1" -> GeoInfo("DE", "Germany", "Berlin", 52.5, 13.4)
            "198.51.100.7" -> GeoInfo("JP", "Japan", "Tokyo", 35.68, 139.69)
            else -> null
        }
    }
    private val alerts = mutableListOf<String>()

    private fun recorder(mode: CaptureMode) = EventRecorder(
        repo = repo,
        geo = geo,
        apps = FakeApps(),
        uids = UidResolver { 10123 },
        mode = mode,
        alert = CountryAlert { app, cc, _ -> alerts += "${app.packageName}:$cc" },
        alertsEnabled = { true },
    ).also { it.start(CoroutineScope(Dispatchers.IO)) }

    private fun dnsFlow(id: Long) = Flow(
        id, Protocol.UDP, 4, InetAddress.getByName("10.111.222.1"), 40000 + id.toInt(),
        InetAddress.getByName("10.111.222.53"), 53, System.currentTimeMillis(), isVirtualDns = true,
    )

    @Test
    fun dnsModeStoresOneEventPerAddressWithGeoAndApp() = runBlocking {
        val r = recorder(CaptureMode.DNS)
        val f = dnsFlow(1)
        r.onFlowStarted(f)
        val resp = TestPackets.dnsResponse(1, "example.org", listOf("93.184.216.34", "2001:db8::1"))
        r.onDnsResponse(f, resp)
        r.onDnsResponse(f, resp) // Duplikat innerhalb von 30 s
        r.onFlowClosed(f)
        r.stopAndFlush()

        assertEquals(2, repo.events.size)
        val us = repo.events.first { it.countryCode == "US" }
        assertEquals(Protocol.DNS, us.protocol)
        assertEquals(FlowStatus.RESOLVED, us.status)
        assertEquals("example.org", us.domain)
        assertEquals(10123, us.uid)
        assertEquals("com.example.app10123", us.packageName)
        assertEquals("Los Angeles", us.city)
        assertEquals(34.05, us.lat!!, 1e-9)
        // Zweites Land derselben App → Warnung, erstes nicht
        assertEquals(listOf("com.example.app10123:DE"), alerts)
    }

    @Test
    fun fullModeLinksDnsAndTracksFlow() = runBlocking {
        val r = recorder(CaptureMode.FULL)
        val d = dnsFlow(1)
        r.onFlowStarted(d)
        r.onDnsResponse(d, TestPackets.dnsResponse(1, "cdn.example.org", listOf("198.51.100.7")))

        val tcp = Flow(
            2, Protocol.TCP, 4, InetAddress.getByName("10.111.222.1"), 50000,
            InetAddress.getByName("198.51.100.7"), 443, System.currentTimeMillis(), isVirtualDns = false,
        )
        r.onFlowStarted(tcp)
        tcp.bytesOut = 517
        tcp.bytesIn = 4096
        r.onFlowPayload(tcp, "GET / HTTP/1.1\r\nHost: real.example.org\r\n\r\n".toByteArray())
        tcp.endedAt = tcp.startedAt + 1500
        tcp.closed = true
        r.onFlowClosed(tcp)
        r.stopAndFlush()

        // Virtuelle DNS-Flüsse werden im FULL-Modus nicht gespeichert
        assertEquals(1, repo.events.size)
        val e = repo.events.single()
        assertEquals(Protocol.TCP, e.protocol)
        assertEquals("cdn.example.org", e.domain)
        assertEquals("JP", e.countryCode)
        assertEquals(443, e.port)
        val last = repo.updates.last { it.id == e.id }
        assertEquals(FlowStatus.CLOSED, last.status)
        assertEquals(517L, last.bytesOut)
        assertEquals(4096L, last.bytesIn)
        assertEquals(1500L, last.durationMs)
        assertEquals("real.example.org", last.sni)
        assertTrue(r.dnsCache.size >= 1)
    }
}
