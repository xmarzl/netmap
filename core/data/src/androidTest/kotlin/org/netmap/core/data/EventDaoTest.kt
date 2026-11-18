package org.netmap.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.netmap.core.data.db.NetMapDatabase
import org.netmap.core.data.repo.FlowUpdate
import org.netmap.core.data.repo.QueryArgs
import org.netmap.core.data.repo.RoomEventRepository
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.EventFilter
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.LogScope
import org.netmap.core.model.Protocol
import org.netmap.core.model.TimeRange

/** Prüft die echten SQL-Abfragen (Filter, Gruppierung, Bereinigung) gegen SQLite auf dem Gerät. */
@RunWith(AndroidJUnit4::class)
class EventDaoTest {
    private val db = NetMapDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
    private val dao = db.events()
    private val repo = RoomEventRepository(db)
    private val now = 1_800_000_000_000L

    private fun ev(pkg: String, cc: String?, ts: Long, domain: String, lat: Double? = 1.0, bytes: Long = 0) = ConnectionEvent(
        timestamp = ts, uid = 10000, packageName = pkg, appLabel = pkg.uppercase(), protocol = Protocol.TCP,
        status = FlowStatus.ACTIVE, domain = domain, ip = "192.0.2.${(ts % 200)}", port = 443,
        bytesOut = bytes, countryCode = cc, countryName = cc, lat = lat, lon = lat,
    )

    private suspend fun seed() {
        repo.insert(
            listOf(
                ev("a.app", "DE", now - 1_000, "api.example.de", bytes = 100),
                ev("a.app", "US", now - 2 * 3_600_000, "cdn.example.com", lat = 2.0),
                ev("b.app", "US", now - 10_000, "tracker_x.net", lat = 2.0, bytes = 50),
                ev("b.app", null, now - 20_000, "nowhere.test", lat = null),
            ),
        )
    }

    @After
    fun close() = db.close()

    private suspend fun page(f: EventFilter, scope: LogScope = LogScope.All): List<ConnectionEvent> {
        val q = QueryArgs.of(f, scope, now)
        return dao.page(q.since, q.allApps, q.apps, q.allCountries, q.countries, q.like, q.scopeApp, q.scopeCountry, q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon, 100, 0)
    }

    @Test
    fun filtersCombine() = runTest {
        seed()
        assertEquals(4, page(EventFilter()).size)
        assertEquals(3, page(EventFilter(range = TimeRange.HOUR)).size)
        assertEquals(2, page(EventFilter(apps = setOf("b.app"))).size)
        assertEquals(1, page(EventFilter(countries = setOf("??"))).size)
        assertEquals(2, page(EventFilter(countries = setOf("US"))).size)
        assertEquals(1, page(EventFilter(apps = setOf("a.app"), countries = setOf("US"))).size)
        // Suche: Unterstrich wird nicht als Platzhalter gewertet
        assertEquals(1, page(EventFilter(query = "tracker_x")).size)
        assertEquals(0, page(EventFilter(query = "tracker_y")).size)
        assertEquals(1, page(EventFilter(query = "B.APP"), LogScope.Country("??")).size)
        assertEquals(2, page(EventFilter(), LogScope.Area(2.0, 2.0, 2.0, 2.0)).size)
        assertEquals(3, page(EventFilter(), LogScope.Area(0.5, 2.5, 0.5, 2.5)).size)
        assertEquals(2, page(EventFilter(), LogScope.App("a.app")).size)
        // Neueste zuerst
        assertEquals("api.example.de", page(EventFilter()).first().domain)
    }

    @Test
    fun aggregates() = runTest {
        seed()
        val places = repo.places(EventFilter(), now).first().sortedBy { it.lat }
        assertEquals(2, places.size)
        assertEquals(2, places[1].count)
        assertEquals(2, places[1].apps)
        val apps = repo.appStats(TimeRange.ALL, now).first().associateBy { it.packageName }
        assertEquals(2, apps.getValue("a.app").count)
        assertEquals(100L, apps.getValue("a.app").bytes)
        val countries = repo.countryStats(TimeRange.ALL, now).first().associateBy { it.countryCode }
        assertEquals(2, countries.getValue("US").count)
        assertEquals(1, countries.getValue("??").count)
        assertEquals(4, repo.todaySummary(0).count)
        assertEquals("US", repo.todaySummary(0).topCountries.first().countryCode)
    }

    @Test
    fun updateCleanupAndDangling() = runTest {
        seed()
        val id = page(EventFilter()).first().id
        repo.updateFlows(listOf(FlowUpdate(id, 10, 20, 300, FlowStatus.CLOSED, "sni.example", "late.example")))
        val e = repo.event(id)!!
        assertEquals(FlowStatus.CLOSED, e.status)
        assertEquals("sni.example", e.sni)
        assertEquals("api.example.de", e.domain) // vorhandene Domain bleibt
        assertEquals(3, repo.closeDanglingFlows())
        assertEquals(1, repo.deleteOlderThan(now - 3_600_000))
        assertEquals(3, page(EventFilter()).size)
    }
}
