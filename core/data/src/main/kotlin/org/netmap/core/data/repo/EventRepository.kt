package org.netmap.core.data.repo

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import org.netmap.core.model.AppStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.LogScope
import org.netmap.core.model.Place
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TodaySummary

/** Änderung an einem bereits gespeicherten Verbindungs-Eintrag. */
data class FlowUpdate(
    val id: Long,
    val bytesOut: Long,
    val bytesIn: Long,
    val durationMs: Long,
    val status: FlowStatus,
    val sni: String?,
    val domain: String?,
)

/** Ergebnis von [EventRepository.markAppCountry]. */
enum class CountryNovelty {
    /** Land war für diese App schon bekannt. */
    KNOWN,
    /** Allererstes Land dieser App (keine Warnung, sonst warnt jede neue App). */
    FIRST_OF_APP,
    /** App kennt schon andere Länder und kontaktiert jetzt ein neues. */
    NEW_FOR_APP,
}

interface EventRepository {
    // Lesen
    fun pagedEvents(filter: EventFilter, scope: LogScope, now: Long): Flow<PagingData<ConnectionEvent>>
    fun places(filter: EventFilter, now: Long): Flow<List<Place>>
    fun appStats(range: TimeRange, now: Long): Flow<List<AppStat>>
    fun countryStats(range: TimeRange, now: Long): Flow<List<CountryStat>>
    fun observeCountSince(since: Long): Flow<Int>
    suspend fun event(id: Long): ConnectionEvent?
    suspend fun todaySummary(dayStart: Long): TodaySummary

    /** Liefert alle passenden Einträge in Blöcken (für den Export). */
    suspend fun export(filter: EventFilter, scope: LogScope, now: Long, sink: suspend (List<ConnectionEvent>) -> Unit)

    // Schreiben
    suspend fun insert(events: List<ConnectionEvent>): List<Long>
    suspend fun updateFlows(updates: List<FlowUpdate>)
    suspend fun markAppCountry(packageName: String, countryCode: String, now: Long): CountryNovelty
    suspend fun closeDanglingFlows(): Int
    suspend fun deleteOlderThan(timestamp: Long): Int
    suspend fun clear()
}
