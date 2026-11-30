package org.netmap.core.data

import androidx.paging.PagingSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.netmap.core.data.db.AppCountry
import org.netmap.core.data.db.EventDao
import org.netmap.core.model.AppStat
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.AppPurposeStat
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.PlaceAppStat
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimelineBucket

/** Speicher-DAO für Repository-Tests. Die SQL-Abfragen selbst prüft der Instrumented-Test. */
class FakeEventDao : EventDao {
    val events = ArrayList<ConnectionEvent>()
    private val countries = LinkedHashSet<Pair<String, String>>()

    override suspend fun insertAll(events: List<ConnectionEvent>): List<Long> = events.map {
        val id = this.events.size + 1L
        this.events += it.copy(id = id)
        id
    }

    override suspend fun updateFlow(id: Long, bytesOut: Long, bytesIn: Long, durationMs: Long, status: FlowStatus, sni: String?, domain: String?, alpn: String?, httpRequestLine: String?, purpose: String?) {
        val i = events.indexOfFirst { it.id == id }
        if (i >= 0) events[i] = events[i].copy(bytesOut = bytesOut, bytesIn = bytesIn, durationMs = durationMs, status = status)
    }

    override suspend fun closeDanglingFlows() = 0
    override suspend fun byId(id: Long) = events.firstOrNull { it.id == id }
    override fun pagingSource(since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>, allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>, like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?, hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, screenOff: Boolean, backgroundOnly: Boolean): PagingSource<Int, ConnectionEvent> = error("not used")
    override suspend fun page(since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>, allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>, like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?, hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, screenOff: Boolean, backgroundOnly: Boolean, limit: Int, offset: Int) = events.drop(offset).take(limit)
    override fun placeStats(since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>, allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>, like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?, hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, screenOff: Boolean, backgroundOnly: Boolean): Flow<List<PlaceAppStat>> = flowOf(emptyList())
    override suspend fun mobileBytesSince(since: Long): Long? = null
    override suspend fun trackerCountSince(since: Long): Int = 0
    override suspend fun newServerCountSince(since: Long): Int = 0
    override fun mobileUsage(since: Long): Flow<List<MobileUsage>> = flowOf(emptyList())
    override fun appPurposeStats(since: Long): Flow<List<AppPurposeStat>> = flowOf(emptyList())
    override fun serverStats(since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>, allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>, like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?, hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, screenOff: Boolean, backgroundOnly: Boolean): Flow<List<ServerStat>> = flowOf(emptyList())
    override fun appsOfCountry(countryCode: String, since: Long, limit: Int): Flow<List<AppStat>> = flowOf(emptyList())
    override fun serversOfCountry(countryCode: String, since: Long, limit: Int): Flow<List<ServerStat>> = flowOf(emptyList())
    override suspend fun serverDetail(serverKey: String): ServerStat? = null
    override suspend fun serverKinds(serverKey: String): List<ServerKindStat> = emptyList()
    override suspend fun serverApps(serverKey: String): List<ServerAppStat> = emptyList()
    override suspend fun purposesOfApp(packageName: String, since: Long): List<PurposeStat> = emptyList()
    override fun timeline(since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>, allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>, like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?, hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double, screenOff: Boolean, backgroundOnly: Boolean, bucketMillis: Long): Flow<List<TimelineBucket>> = flowOf(emptyList())
    override suspend fun compareApps(since: Long, prevSince: Long, limit: Int): List<EventDao.CompareRowData> = emptyList()
    override suspend fun compareServers(since: Long, prevSince: Long, limit: Int): List<EventDao.CompareRowData> = emptyList()
    override suspend fun compareCountries(since: Long, prevSince: Long, limit: Int): List<EventDao.CompareRowData> = emptyList()
    override fun backgroundStats(since: Long): Flow<List<BackgroundStat>> = flowOf(emptyList())
    override suspend fun namesWithoutPurpose(): List<String> = emptyList()
    override suspend fun updatePurpose(name: String, purpose: String): Int = 0
    override suspend fun updatePurposeOfNameless(purpose: String): Int = 0
    override fun appStats(since: Long): Flow<List<AppStat>> = flowOf(emptyList())
    override fun countryStats(since: Long): Flow<List<CountryStat>> = flowOf(emptyList())
    override suspend fun topCountries(since: Long, limit: Int) = emptyList<CountryStat>()
    override suspend fun countSince(since: Long) = events.count { it.timestamp >= since }
    override fun observeCountSince(since: Long): Flow<Int> = flowOf(events.size)
    override suspend fun deleteOlderThan(timestamp: Long): Int {
        val n = events.count { it.timestamp < timestamp }
        events.removeAll { it.timestamp < timestamp }
        return n
    }
    override suspend fun clear() = events.clear()
    override suspend fun insertAppCountry(entry: AppCountry): Long = if (countries.add(entry.packageName to entry.countryCode)) countries.size.toLong() else -1L
    override suspend fun countriesOfApp(packageName: String) = countries.count { it.first == packageName }
    override suspend fun clearAppCountries() = countries.clear()
}
