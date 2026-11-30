package org.netmap.feature.legend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.model.AppStat
import org.netmap.core.model.CountryStat
import org.netmap.core.model.EventFilter
import org.netmap.core.model.Purpose
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ScoredApp
import org.netmap.core.model.ServerStat
import org.netmap.core.model.SortOrder
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TrackerScore
import org.netmap.core.model.sortedBy

@OptIn(ExperimentalCoroutinesApi::class)
class LegendViewModel(
    private val events: EventRepository,
    private val filters: FilterRepository,
) : ViewModel() {

    val filter: StateFlow<EventFilter> = filters.filter
    val sort: StateFlow<SortOrder> = filters.sort

    /** Zeitraum + mitlaufender Zeitpunkt, damit LIVE/1 h wirklich gleiten. */
    private val window = filters.filter.map { it.range }.distinctUntilChanged().flatMapLatest { r ->
        flow {
            while (true) {
                emit(r to System.currentTimeMillis())
                delay(if (r == TimeRange.LIVE) 15_000 else 60_000)
            }
        }
    }

    val apps: StateFlow<List<AppStat>> = combine(
        window.flatMapLatest { (r, now) -> events.appStats(r, now) },
        filters.sort,
    ) { list, s -> list.sortedBy(s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Sortierung nach Namen passiert in der UI (lokalisierte Ländernamen). */
    val countries: StateFlow<List<CountryStat>> = window.flatMapLatest { (r, now) -> events.countryStats(r, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Server-Liste mit vollem Filter (inkl. Suche und Zweck-Filter), sortiert nach der gemeinsamen Sortierung. */
    val servers: StateFlow<List<ServerStat>> = combine(window, filters.filter) { (_, now), f -> f to now }
        .flatMapLatest { (f, now) -> events.serverStats(f, now) }
        .combine(filters.sort) { list, s -> list.sortedBy(s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Apps mit Tracker-Bewertung aus den Zweck-Zeilen (appStats + appPurposeStats → ScoredApp). */
    val scoredApps: StateFlow<List<ScoredApp>> = combine(
        window.flatMapLatest { (r, now) -> events.appStats(r, now) },
        window.flatMapLatest { (r, now) -> events.appPurposeStats(r, now) },
        filters.sort,
    ) { appList, purposeRows, s ->
        val byPackage = purposeRows.groupBy { it.packageName }
        appList.map { a ->
            val stats = byPackage[a.packageName].orEmpty().map { PurposeStat(it.purpose, it.count, it.bytes) }
            ScoredApp(a, TrackerScore.of(stats))
        }.sortedBy(s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleApp(p: String) = filters.toggleApp(p)
    fun toggleCountry(c: String) = filters.toggleCountry(c)
    fun toggleServer(key: String) = filters.toggleServer(key)
    fun togglePurpose(purpose: Purpose) = filters.togglePurpose(purpose)
    fun setRange(r: TimeRange) = filters.setRange(r)
    fun setScreenOff(on: Boolean) = filters.setScreenOff(on)
    fun setBackgroundOnly(on: Boolean) = filters.setBackgroundOnly(on)
    fun setSort(s: SortOrder) = filters.setSort(s)
    fun setQuery(q: String) = filters.setQuery(q)
    fun reset() = filters.reset()
}
