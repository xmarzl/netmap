package org.netmap.capture.record

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.netmap.core.data.AppDirectory
import org.netmap.core.data.repo.CountryNovelty
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FlowUpdate
import org.netmap.core.model.AppInfo
import org.netmap.core.model.AppPurposeStat
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.CompareRow
import org.netmap.core.model.TimelineBucket
import org.netmap.core.model.AppStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import org.netmap.core.model.Place
import org.netmap.core.model.PurposeClassifier
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TodaySummary
import java.util.Collections

class FakeRepository : EventRepository {
    val events: MutableList<ConnectionEvent> = Collections.synchronizedList(ArrayList())
    val updates: MutableList<FlowUpdate> = Collections.synchronizedList(ArrayList())
    private val appCountries = HashSet<Pair<String, String>>()

    override suspend fun insert(events: List<ConnectionEvent>): List<Long> = events.map { e ->
        val id = this.events.size + 1L
        this.events += e.copy(id = id)
        id
    }

    override suspend fun updateFlows(updates: List<FlowUpdate>) { this.updates += updates }

    override suspend fun markAppCountry(packageName: String, countryCode: String, now: Long): CountryNovelty {
        if (!appCountries.add(packageName to countryCode)) return CountryNovelty.KNOWN
        return if (appCountries.count { it.first == packageName } > 1) CountryNovelty.NEW_FOR_APP else CountryNovelty.FIRST_OF_APP
    }

    override fun pagedEvents(filter: EventFilter, scope: LogScope, now: Long): Flow<PagingData<ConnectionEvent>> = emptyFlow()
    override fun places(filter: EventFilter, now: Long): Flow<List<Place>> = emptyFlow()
    override fun appStats(range: TimeRange, now: Long): Flow<List<AppStat>> = emptyFlow()
    override fun countryStats(range: TimeRange, now: Long): Flow<List<CountryStat>> = emptyFlow()
    override fun timeline(filter: EventFilter, now: Long, bucketMillis: Long): Flow<List<TimelineBucket>> = emptyFlow()
    override fun compare(now: Long): Flow<List<CompareRow>> = emptyFlow()
    override fun backgroundStats(range: TimeRange, now: Long): Flow<List<BackgroundStat>> = emptyFlow()
    override fun mobileUsage(sinceMillis: Long): Flow<List<org.netmap.core.model.MobileUsage>> = emptyFlow()
    override suspend fun mobileBytesSince(sinceMillis: Long): Long = 0L
    override suspend fun trackerCountSince(sinceMillis: Long): Int = 0
    override suspend fun newServerCountSince(sinceMillis: Long): Int = 0
    override fun appPurposeStats(range: TimeRange, now: Long): Flow<List<AppPurposeStat>> = emptyFlow()
    override fun serverStats(filter: EventFilter, now: Long): Flow<List<ServerStat>> = emptyFlow()
    override fun appsOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<AppStat>> = emptyFlow()
    override fun serversOfCountry(countryCode: String, range: TimeRange, now: Long): Flow<List<ServerStat>> = emptyFlow()
    override suspend fun serverDetail(serverKey: String): ServerStat? = null
    override suspend fun serverKinds(serverKey: String): List<ServerKindStat> = emptyList()
    override suspend fun serverApps(serverKey: String): List<ServerAppStat> = emptyList()
    override suspend fun purposesOfApp(packageName: String, range: TimeRange, now: Long): List<PurposeStat> = emptyList()
    override suspend fun backfillPurposes(classifier: PurposeClassifier): Int = 0
    override fun observeCountSince(since: Long): Flow<Int> = emptyFlow()
    override suspend fun event(id: Long): ConnectionEvent? = events.firstOrNull { it.id == id }
    override suspend fun todaySummary(dayStart: Long) = TodaySummary(events.size, emptyList())
    override suspend fun export(filter: EventFilter, scope: LogScope, now: Long, sink: suspend (List<ConnectionEvent>) -> Unit) = sink(events)
    override suspend fun closeDanglingFlows() = 0
    override suspend fun deleteOlderThan(timestamp: Long) = 0
    override suspend fun clear() = events.clear()
}

class FakeApps : AppDirectory {
    override fun resolve(uid: Int) = AppInfo(uid, "com.example.app$uid", "App $uid", false)
    override fun label(packageName: String): String? = null
    override fun icon(packageName: String) = null
}
