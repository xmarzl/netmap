package org.netmap.core.data.repo

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import org.netmap.core.model.AppPurposeStat
import org.netmap.core.model.AppStat
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.CompareRow
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.LogScope
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.Place
import org.netmap.core.model.Purpose
import org.netmap.core.model.PurposeClassifier
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TimelineBucket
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
    val alpn: String? = null,
    val httpRequestLine: String? = null,
    val purpose: Purpose? = null,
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
    fun appPurposeStats(range: TimeRange, now: Long): Flow<List<AppPurposeStat>>
    fun countryStats(range: TimeRange, now: Long): Flow<List<CountryStat>>
    fun serverStats(filter: EventFilter, now: Long): Flow<List<ServerStat>>
    fun appsOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<AppStat>>
    fun serversOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<ServerStat>>
    fun observeCountSince(since: Long): Flow<Int>
    suspend fun event(id: Long): ConnectionEvent?
    suspend fun todaySummary(dayStart: Long): TodaySummary

    /** Server-Detail: alle Daten dieses Ziels ohne globalen Filter. */
    suspend fun serverDetail(serverKey: String): ServerStat?
    suspend fun serverKinds(serverKey: String): List<ServerKindStat>
    suspend fun serverApps(serverKey: String): List<ServerAppStat>
    suspend fun purposesOfApp(packageName: String, range: TimeRange, now: Long): List<PurposeStat>

    /** Zeitleiste: Einträge in Abschnitte der Länge [bucketMillis] (5 Minuten, 1 Stunde, 1 Tag). */
    fun timeline(filter: EventFilter, now: Long, bucketMillis: Long): Flow<List<TimelineBucket>>

    /** Wochenvergleich: letzte 7 Tage gegen die 7 Tage davor, je Art höchstens die 50 größten. */
    fun compare(now: Long): Flow<List<CompareRow>>

    /** Hintergrundverkehr je App: Anzahl und Bytes im Hintergrund und gesamt. */
    fun backgroundStats(range: TimeRange, now: Long): Flow<List<BackgroundStat>>

    /** Mobilfunk-Verbrauch je App (mobile = 1): Bytes und Anzahl, absteigend nach Bytes. */
    fun mobileUsage(sinceMillis: Long): Flow<List<MobileUsage>>

    /** Summe der Mobilfunk-Bytes (mobile = 1) seit [sinceMillis], 0 wenn keine Einträge. */
    suspend fun mobileBytesSince(sinceMillis: Long): Long

    /** Anzahl Tracker-Verbindungen seit [sinceMillis]. */
    suspend fun trackerCountSince(sinceMillis: Long): Int

    /** Anzahl Server, die seit [sinceMillis] zum ersten Mal kontaktiert wurden. */
    suspend fun newServerCountSince(sinceMillis: Long): Int

    /** Liefert alle passenden Einträge in Blöcken (für den Export). */
    suspend fun export(filter: EventFilter, scope: LogScope, now: Long, sink: suspend (List<ConnectionEvent>) -> Unit)

    /**
     * Trägt den Zweck (Suffix-Regeln des [PurposeClassifier]) in Zeilen nach, die noch keinen haben.
     * Für den ersten Start im Hintergrund gedacht. Rückgabe: Anzahl geänderter Zeilen.
     */
    suspend fun backfillPurposes(classifier: PurposeClassifier): Int

    // Schreiben
    suspend fun insert(events: List<ConnectionEvent>): List<Long>
    suspend fun updateFlows(updates: List<FlowUpdate>)
    suspend fun markAppCountry(packageName: String, countryCode: String, now: Long): CountryNovelty
    suspend fun closeDanglingFlows(): Int
    suspend fun deleteOlderThan(timestamp: Long): Int
    suspend fun clear()
}
