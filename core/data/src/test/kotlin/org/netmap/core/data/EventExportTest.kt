package org.netmap.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.core.data.repo.EventExport
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.Protocol
import java.io.StringWriter

class EventExportTest {
    private val e = ConnectionEvent(
        id = 7, timestamp = 0, uid = 10001, packageName = "com.x", appLabel = "X, \"Quote\"",
        protocol = Protocol.TCP, status = FlowStatus.CLOSED, domain = "=evil()", ip = "1.2.3.4", port = 443,
        bytesOut = 10, bytesIn = 20, countryCode = "DE", lat = 52.5, lon = 13.4,
    )

    @Test
    fun csvEscapesAndProtectsFormulas() {
        val w = StringWriter()
        EventExport.csvHeader(w)
        EventExport.csvRows(w, listOf(e))
        val lines = w.toString().split("\r\n")
        assertTrue(lines[0].startsWith("id,time_utc,"))
        assertTrue(lines[1].contains("\"X, \"\"Quote\"\"\""))
        assertTrue(lines[1].contains(",'=evil(),"))
        assertTrue(lines[1].contains("1970-01-01T00:00:00.000Z"))
    }

    @Test
    fun jsonIsWellFormed() {
        val w = StringWriter()
        EventExport.jsonStart(w)
        val first = EventExport.jsonRows(w, listOf(e), true)
        EventExport.jsonRows(w, listOf(e.copy(id = 8, domain = "tab\there\n")), first)
        EventExport.jsonEnd(w)
        val s = w.toString()
        assertTrue(s.trim().startsWith("[") && s.trim().endsWith("]"))
        assertEquals(2, Regex("\"id\": ").findAll(s).count())
        assertTrue(s.contains("\"app\": \"X, \\\"Quote\\\"\""))
        assertTrue(s.contains("tab\\there\\n"))
        assertTrue(s.contains("\"sni\": null"))
        assertTrue(s.contains("},\n  {"))
    }
}
