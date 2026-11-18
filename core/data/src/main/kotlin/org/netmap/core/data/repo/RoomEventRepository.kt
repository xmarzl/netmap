package org.netmap.core.data.repo

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.netmap.core.data.db.AppCountry
import org.netmap.core.data.db.EventDao
import org.netmap.core.data.db.NetMapDatabase
import org.netmap.core.model.AppStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import org.netmap.core.model.Place
import org.netmap.core.model.TimeRange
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
                q.since, q.allApps, q.apps, q.allCountries, q.countries, q.like,
                q.scopeApp, q.scopeCountry, q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
            )
        }.flow
    }

    override fun places(filter: EventFilter, now: Long): Flow<List<Place>> {
        val q = QueryArgs.of(filter, LogScope.All, now)
        return dao.placeStats(
            q.since, q.allApps, q.apps, q.allCountries, q.countries, q.like,
            q.scopeApp, q.scopeCountry, q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon,
        ).map { it.toPlaces() }
    }

    override fun appStats(range: TimeRange, now: Long): Flow<List<AppStat>> = dao.appStats(range.since(now))

    override fun countryStats(range: TimeRange, now: Long): Flow<List<CountryStat>> = dao.countryStats(range.since(now))

    override fun observeCountSince(since: Long): Flow<Int> = dao.observeCountSince(since)

    override suspend fun event(id: Long): ConnectionEvent? = dao.byId(id)

    override suspend fun todaySummary(dayStart: Long): TodaySummary =
        TodaySummary(dao.countSince(dayStart), dao.topCountries(dayStart, 3))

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
                q.since, q.allApps, q.apps, q.allCountries, q.countries, q.like,
                q.scopeApp, q.scopeCountry, q.hasArea, q.minLat, q.maxLat, q.minLon, q.maxLon, EXPORT_CHUNK, offset,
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
            for (u in updates) dao.updateFlow(u.id, u.bytesOut, u.bytesIn, u.durationMs, u.status, u.sni, u.domain)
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
    }
}

/** Übersetzt Filter + Log-Bereich in die Parameter der DAO-Abfragen. */
internal data class QueryArgs(
    val since: Long,
    val allApps: Boolean,
    val apps: List<String>,
    val allCountries: Boolean,
    val countries: List<String>,
    val like: String,
    val scopeApp: String?,
    val scopeCountry: String?,
    val hasArea: Boolean,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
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
                like = likePattern(filter.query),
                scopeApp = (scope as? LogScope.App)?.packageName,
                scopeCountry = (scope as? LogScope.Country)?.countryCode,
                hasArea = area != null,
                minLat = area?.minLat ?: 0.0,
                maxLat = area?.maxLat ?: 0.0,
                minLon = area?.minLon ?: 0.0,
                maxLon = area?.maxLon ?: 0.0,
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
