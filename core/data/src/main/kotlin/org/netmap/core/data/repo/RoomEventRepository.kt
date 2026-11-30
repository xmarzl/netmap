package org.netmap.core.data.repo

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.netmap.core.data.db.AppCountry
import org.netmap.core.data.db.EventDao
import org.netmap.core.data.db.NetMapDatabase
import org.netmap.core.model.AppPurposeStat
import org.netmap.core.model.AppStat
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.CompareKind
import org.netmap.core.model.CompareRow
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.Place
import org.netmap.core.model.PurposeClassifier
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TimelineBucket
import org.netmap.core.model.TodaySummary
import org.netmap.core.model.toPlaces

class RoomEventRepository(
    private val db: NetMapDatabase?,
    private val dao: EventDao = db!!.events(),
) : EventRepository {

    override fun pagedEvents(filter: EventFilter, scope: LogScope, now: Long): Flow<PagingData<ConnectionEvent>> {
        val q = QueryArgs.of(filter, scope, now)
        return Pager(PagingConfig(pageSize = 60, enablePlaceholders = false)) {
            dao.pagingSource(
                q.since, q.allApps, q.apps, q.allCountries, q.countries,
                q.allPurposes, q.purposes, q.allServers, q.servers,
                q.like, q.scopeApp, q.scopeCountry, q.scopeServer,
                q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
                q.screenOff, q.backgroundOnly,
            )
        }.flow
    }

    override fun places(filter: EventFilter, now: Long): Flow<List<Place>> {
        val q = QueryArgs.of(filter, LogScope.All, now)
        return dao.placeStats(
            q.since, q.allApps, q.apps, q.allCountries, q.countries,
            q.allPurposes, q.purposes, q.allServers, q.servers,
            q.like, q.scopeApp, q.scopeCountry, q.scopeServer,
            q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
            q.screenOff, q.backgroundOnly,
        ).map { it.toPlaces() }
    }

    override fun appStats(range: TimeRange, now: Long): Flow<List<AppStat>> = dao.appStats(range.since(now))

    override fun appPurposeStats(range: TimeRange, now: Long): Flow<List<AppPurposeStat>> =
        dao.appPurposeStats(range.since(now))

    override fun countryStats(range: TimeRange, now: Long): Flow<List<CountryStat>> = dao.countryStats(range.since(now))

    override fun serverStats(filter: EventFilter, now: Long): Flow<List<ServerStat>> {
        val q = QueryArgs.of(filter, LogScope.All, now)
        return dao.serverStats(
            q.since, q.allApps, q.apps, q.allCountries, q.countries,
            q.allPurposes, q.purposes, q.allServers, q.servers,
            q.like, q.scopeApp, q.scopeCountry, q.scopeServer,
            q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
            q.screenOff, q.backgroundOnly,
        )
    }

    override fun appsOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<AppStat>> =
        dao.appsOfCountry(countryCode, range.since(now), PEEK_LIMIT)

    override fun serversOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<ServerStat>> =
        dao.serversOfCountry(countryCode, range.since(now), PEEK_LIMIT)

    override fun observeCountSince(since: Long): Flow<Int> = dao.observeCountSince(since)

    override suspend fun event(id: Long): ConnectionEvent? = dao.byId(id)

    override suspend fun todaySummary(dayStart: Long): TodaySummary =
        TodaySummary(dao.countSince(dayStart), dao.topCountries(dayStart, 3))

    override suspend fun serverDetail(serverKey: String): ServerStat? = dao.serverDetail(serverKey)

    override suspend fun serverKinds(serverKey: String): List<ServerKindStat> = dao.serverKinds(serverKey)

    override suspend fun serverApps(serverKey: String): List<ServerAppStat> = dao.serverApps(serverKey)

    override suspend fun purposesOfApp(packageName: String, range: TimeRange, now: Long): List<PurposeStat> =
        dao.purposesOfApp(packageName, range.since(now))

    override fun timeline(filter: EventFilter, now: Long, bucketMillis: Long): Flow<List<TimelineBucket>> {
        val q = QueryArgs.of(filter, LogScope.All, now)
        return dao.timeline(
            q.since, q.allApps, q.apps, q.allCountries, q.countries,
            q.allPurposes, q.purposes, q.allServers, q.servers,
            q.like, q.scopeApp, q.scopeCountry, q.scopeServer,
            q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
            q.screenOff, q.backgroundOnly, bucketMillis,
        )
    }

    override fun compare(now: Long): Flow<List<CompareRow>> {
        val since = now - WEEK_MS
        val prevSince = now - 2 * WEEK_MS
        fun List<EventDao.CompareRowData>.rows(kind: CompareKind) = map {
            CompareRow(kind, it.key, it.label ?: it.key, it.countThis, it.countPrev, it.bytesThis, it.bytesPrev)
        }
        return flow {
            val apps = dao.compareApps(since, prevSince, COMPARE_LIMIT).rows(CompareKind.APP)
            val servers = dao.compareServers(since, prevSince, COMPARE_LIMIT).rows(CompareKind.SERVER)
            val countries = dao.compareCountries(since, prevSince, COMPARE_LIMIT).rows(CompareKind.COUNTRY)
            emit(apps + servers + countries)
        }
    }

    override fun backgroundStats(range: TimeRange, now: Long): Flow<List<BackgroundStat>> =
        dao.backgroundStats(range.since(now))

    override fun mobileUsage(sinceMillis: Long): Flow<List<MobileUsage>> = dao.mobileUsage(sinceMillis)

    override suspend fun mobileBytesSince(sinceMillis: Long): Long = dao.mobileBytesSince(sinceMillis) ?: 0L

    override suspend fun trackerCountSince(sinceMillis: Long): Int = dao.trackerCountSince(sinceMillis)

    override suspend fun newServerCountSince(sinceMillis: Long): Int = dao.newServerCountSince(sinceMillis)

    override suspend fun backfillPurposes(classifier: PurposeClassifier): Int {
        var changed = 0
        // Erst die Zeilen ohne Zielnamen auf den Standard-Zweck setzen …
        changed += dao.updatePurposeOfNameless(org.netmap.core.model.Purpose.OTHER.name)
        // … dann die benannten Zielnamen klassifizieren (SNI vor DNS-Name, wie beim Aufzeichnen).
        for (name in dao.namesWithoutPurpose()) {
            changed += dao.updatePurpose(name, classifier.classify(name).name)
        }
        return changed
    }

    override suspend fun export(
        filter: EventFilter,
        scope: LogScope,
        now: Long,
        sink: suspend (List<ConnectionEvent>) -> Unit,
    ) {
        val q = QueryArgs.of(filter, scope, now)
        var offset = 0
        while (true) {
            val chunk = dao.page(
                q.since, q.allApps, q.apps, q.allCountries, q.countries,
                q.allPurposes, q.purposes, q.allServers, q.servers,
                q.like, q.scopeApp, q.scopeCountry, q.scopeServer,
                q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
                q.screenOff, q.backgroundOnly, EXPORT_CHUNK, offset,
            )
            if (chunk.isEmpty()) break
            sink(chunk)
            if (chunk.size < EXPORT_CHUNK) break
            offset += chunk.size
        }
    }

    override suspend fun insert(events: List<ConnectionEvent>): List<Long> =
        if (events.isEmpty()) emptyList() else dao.insertAll(events)

    override suspend fun updateFlows(updates: List<FlowUpdate>) {
        if (updates.isEmpty()) return
        val block: suspend () -> Unit = {
            for (u in updates) {
                dao.updateFlow(
                    u.id, u.bytesOut, u.bytesIn, u.durationMs, u.status, u.sni, u.domain,
                    u.alpn, u.httpRequestLine, u.purpose?.name,
                )
            }
        }
        if (db != null) db.withTransaction { block() } else block()
    }

    override suspend fun markAppCountry(packageName: String, countryCode: String, now: Long): CountryNovelty {
        val inserted = dao.insertAppCountry(AppCountry(packageName, countryCode, now)) != -1L
        if (!inserted) return CountryNovelty.KNOWN
        return if (dao.countriesOfApp(packageName) > 1) CountryNovelty.NEW_FOR_APP else CountryNovelty.FIRST_OF_APP
    }

    override suspend fun closeDanglingFlows(): Int = dao.closeDanglingFlows()

    override suspend fun deleteOlderThan(timestamp: Long): Int = dao.deleteOlderThan(timestamp)

    override suspend fun clear() {
        dao.clear()
        dao.clearAppCountries()
    }

    private companion object {
        const val EXPORT_CHUNK = 2000

        /** Länge der kurzen Listen (Apps, Server) auf der Länder-Seite. */
        const val PEEK_LIMIT = 5

        /** Wochenvergleich: 7 Tage, höchstens die 50 größten je Art. */
        const val WEEK_MS = 7 * 24 * 60 * 60_000L
        const val COMPARE_LIMIT = 50
    }
}

/** Übersetzt Filter + Log-Bereich in die Parameter der DAO-Abfragen. */
internal data class QueryArgs(
    val since: Long,
    val allApps: Boolean,
    val apps: List<String>,
    val allCountries: Boolean,
    val countries: List<String>,
    val allPurposes: Boolean,
    val purposes: List<String>,
    val allServers: Boolean,
    val servers: List<String>,
    val like: String,
    val scopeApp: String?,
    val scopeCountry: String?,
    val scopeServer: String?,
    val hasArea: Boolean,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val screenOff: Boolean,
    val backgroundOnly: Boolean,
) {
    companion object {
        fun of(filter: EventFilter, scope: LogScope, now: Long): QueryArgs {
            val area = scope as? LogScope.Area
            return QueryArgs(
                since = filter.range.since(now),
                allApps = filter.apps.isEmpty(),
                apps = filter.apps.toList(),
                allCountries = filter.countries.isEmpty(),
                countries = filter.countries.toList(),
                allPurposes = filter.purposes.isEmpty(),
                purposes = filter.purposes.map { it.name },
                allServers = filter.servers.isEmpty(),
                servers = filter.servers.toList(),
                like = likePattern(filter.query),
                scopeApp = (scope as? LogScope.App)?.packageName,
                scopeCountry = (scope as? LogScope.Country)?.countryCode,
                scopeServer = (scope as? LogScope.Server)?.key,
                hasArea = area != null,
                minLat = area?.minLat ?: 0.0,
                maxLat = area?.maxLat ?: 0.0,
                minLon = area?.minLon ?: 0.0,
                maxLon = area?.maxLon ?: 0.0,
                screenOff = filter.screenOff,
                backgroundOnly = filter.backgroundOnly,
            )
        }

        /** Suchtext → LIKE-Muster mit Escape für %, _ und \. Leer = keine Suche. */
        fun likePattern(query: String): String {
            val q = query.trim()
            if (q.isEmpty()) return ""
            val escaped = buildString {
                for (c in q) {
                    if (c == '\\' || c == '%' || c == '_') append('\\')
                    append(c)
                }
            }
            return "%$escaped%"
        }
    }
}
