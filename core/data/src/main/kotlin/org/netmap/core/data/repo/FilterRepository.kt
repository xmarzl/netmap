package org.netmap.core.data.repo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.netmap.core.model.EventFilter
import org.netmap.core.model.Purpose
import org.netmap.core.model.SortOrder
import org.netmap.core.model.TimeRange

/** Gemeinsamer Filterzustand. Karte, Logs und Legende lesen und schreiben dieselbe Instanz. */
class FilterRepository {
    private val state = MutableStateFlow(EventFilter())
    val filter: StateFlow<EventFilter> = state.asStateFlow()

    private val sortState = MutableStateFlow(SortOrder.COUNT)
    val sort: StateFlow<SortOrder> = sortState.asStateFlow()

    fun toggleApp(packageName: String) = state.update { it.copy(apps = it.apps.toggle(packageName)) }
    fun toggleCountry(countryCode: String) = state.update { it.copy(countries = it.countries.toggle(countryCode)) }
    fun toggleServer(serverKey: String) = state.update { it.copy(servers = it.servers.toggle(serverKey)) }
    fun togglePurpose(purpose: Purpose) = state.update { it.copy(purposes = it.purposes.toggle(purpose)) }
    fun setRange(range: TimeRange) = state.update { it.copy(range = range) }
    fun setQuery(query: String) = state.update { it.copy(query = query) }
    fun setScreenOff(on: Boolean) = state.update { it.copy(screenOff = on) }
    fun setBackgroundOnly(on: Boolean) = state.update { it.copy(backgroundOnly = on) }
    fun setSort(order: SortOrder) { sortState.value = order }
    fun reset() { state.value = EventFilter() }

    private fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x
}
