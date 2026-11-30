package org.netmap.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import org.netmap.core.data.CaptureController
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.data.repo.SettingsRepository
import org.netmap.core.model.CaptureState
import org.netmap.core.model.EventFilter
import org.netmap.core.model.Place
import org.netmap.core.model.TimeRange

data class MapOptions(
    val showLines: Boolean,
    val sizeByBytes: Boolean,
    val originLat: Double?,
    val originLon: Double?,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MapViewModel(
    private val events: EventRepository,
    private val filters: FilterRepository,
    private val settings: SettingsRepository,
    capture: CaptureController,
) : ViewModel() {

    val filter: StateFlow<EventFilter> = filters.filter

    /** Neuer Zeitpunkt alle 15 s (LIVE) bzw. 60 s, damit das Zeitfenster mitwandert. */
    private val ticker = filters.filter.map { it.range }.flatMapLatest { range ->
        flow {
            while (true) {
                emit(System.currentTimeMillis())
                delay(if (range == TimeRange.LIVE) 15_000 else 60_000)
            }
        }
    }


    val places: StateFlow<List<Place>> = combine(filters.filter, ticker) { f, now -> f to now }
        .flatMapLatest { (f, now) -> events.places(f, now) }
        .conflate()
        .onEach { delay(250) } // höchstens ~4 Aktualisierungen pro Sekunde
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val options: StateFlow<MapOptions> = settings.settings.map {
        MapOptions(it.showLines, it.dotSizeByBytes, it.ownLat, it.ownLon)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MapOptions(false, false, null, null))

    val captureState: StateFlow<CaptureState> = capture.state

    // Kartenposition über Tab-Wechsel merken
    var centerLat = 30.0
    var centerLon = 10.0
    var zoom = 2.5

    fun resetFilter() = filters.reset()
    fun setScreenOff(on: Boolean) = filters.setScreenOff(on)
    fun setBackgroundOnly(on: Boolean) = filters.setBackgroundOnly(on)
    fun toggleSizeMode() = settings.update { it.copy(dotSizeByBytes = !it.dotSizeByBytes) }
    fun toggleLines() = settings.update { it.copy(showLines = !it.showLines) }
}
