package org.netmap.feature.legend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.CompareRow
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TimelineBucket
import org.netmap.core.model.filledTo
import java.util.Calendar

/** Zeitraum der Zeitleiste: Säulenbreite und zugehöriger Zeitraum-Filter. */
enum class TimelinePeriod(val range: TimeRange, val bucketMillis: Long) {
    HOUR(TimeRange.HOUR, 5 * 60_000L),
    DAY(TimeRange.DAY, 60 * 60_000L),
    WEEK(TimeRange.WEEK, 24 * 60 * 60_000L),
}

@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModel(
    private val events: EventRepository,
    private val filters: FilterRepository,
) : ViewModel() {

    private val periodState = MutableStateFlow(TimelinePeriod.HOUR)
    val period: StateFlow<TimelinePeriod> = periodState.asStateFlow()

    /** Neuer Zeitpunkt jede Minute, damit das Zeitfenster mitläuft. */
    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }

    val timeline: StateFlow<List<TimelineBucket>> =
        combine(periodState, filters.filter, ticker) { p, f, now -> Triple(p, f.copy(range = p.range), now) }
            .flatMapLatest { (p, f, now) ->
                events.timeline(f, now, p.bucketMillis).map { it.filledTo(p.bucketMillis, p.range.millis ?: 0L, now) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Hintergrundverkehr je App (letzte 7 Tage), absteigend nach Hintergrund-Verbindungen. */
    val background: StateFlow<List<BackgroundStat>> =
        ticker.flatMapLatest { now -> events.backgroundStats(TimeRange.WEEK, now) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Mobilfunk-Verbrauch je App seit Monatsbeginn, absteigend nach Bytes. */
    val mobileUsage: StateFlow<List<MobileUsage>> =
        ticker.flatMapLatest { now -> events.mobileUsage(monthStart(now)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val compare: StateFlow<List<CompareRow>> =
        ticker.flatMapLatest { now -> events.compare(now) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setPeriod(p: TimelinePeriod) {
        periodState.value = p
    }

    private companion object {
        /** Monatserster 0 Uhr, lokale Zeitzone. */
        fun monthStart(now: Long): Long {
            val c = Calendar.getInstance()
            c.timeInMillis = now
            c.set(Calendar.DAY_OF_MONTH, 1)
            c.set(Calendar.HOUR_OF_DAY, 0)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
    }
}
