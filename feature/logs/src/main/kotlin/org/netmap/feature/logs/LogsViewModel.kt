package org.netmap.feature.logs

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope

enum class ExportFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"),
    JSON("json", "application/json"),
}

sealed interface ExportState {
    data object Idle : ExportState
    data object Running : ExportState
    data class Done(val uri: Uri, val format: ExportFormat) : ExportState
    data class Failed(val message: String) : ExportState
}

@OptIn(ExperimentalCoroutinesApi::class)
class LogsViewModel(
    private val events: EventRepository,
    private val filters: FilterRepository,
    val scope: LogScope,
) : ViewModel() {

    val filter: StateFlow<EventFilter> = filters.filter

    val paged: Flow<PagingData<ConnectionEvent>> = filters.filter
        .flatMapLatest { events.pagedEvents(it, scope, System.currentTimeMillis()) }
        .cachedIn(viewModelScope)

    private val mutableExport = MutableStateFlow<ExportState>(ExportState.Idle)
    val export: StateFlow<ExportState> = mutableExport.asStateFlow()

    fun setQuery(q: String) = filters.setQuery(q)
    fun setScreenOff(on: Boolean) = filters.setScreenOff(on)
    fun setBackgroundOnly(on: Boolean) = filters.setBackgroundOnly(on)
    fun resetFilter() = filters.reset()

    fun startExport(context: Context, format: ExportFormat) {
        if (mutableExport.value is ExportState.Running) return
        val app = context.applicationContext
        mutableExport.value = ExportState.Running
        viewModelScope.launch {
            mutableExport.value = try {
                val uri = withContext(Dispatchers.IO) {
                    Exporter.write(app, events, filter.value, scope, format)
                }
                ExportState.Done(uri, format)
            } catch (e: Exception) {
                ExportState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun exportHandled() {
        mutableExport.value = ExportState.Idle
    }
}

class EventDetailViewModel(private val events: EventRepository, id: Long) : ViewModel() {
    private val mutable = MutableStateFlow<ConnectionEvent?>(null)
    val event: StateFlow<ConnectionEvent?> = mutable.asStateFlow()

    init {
        viewModelScope.launch { mutable.value = events.event(id) }
    }
}
