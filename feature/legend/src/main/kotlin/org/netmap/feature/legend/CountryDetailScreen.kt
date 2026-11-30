package org.netmap.feature.legend

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.model.AppStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimeRange
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.R as UiR

/** Länder-Detail: Apps und Server in diesem Land, im globalen Zeitfenster. */
@OptIn(ExperimentalCoroutinesApi::class)
class CountryDetailViewModel(
    events: EventRepository,
    filters: FilterRepository,
    val countryCode: String,
) : ViewModel() {

    private val window = filters.filter.map { it.range }.distinctUntilChanged().flatMapLatest { r ->
        flow {
            while (true) {
                emit(r to System.currentTimeMillis())
                delay(if (r == TimeRange.LIVE) 15_000 else 60_000)
            }
        }
    }

    val apps: StateFlow<List<AppStat>> = window.flatMapLatest { (r, now) -> events.appsOfCountry(countryCode, r, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val servers: StateFlow<List<ServerStat>> = window.flatMapLatest { (r, now) -> events.serversOfCountry(countryCode, r, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountryDetailScreen(
    vm: CountryDetailViewModel,
    onBack: () -> Unit,
    onOpenLog: () -> Unit,
    blockedTargets: Set<String> = emptySet(),
    onToggleBlock: (org.netmap.core.model.RuleKind, String) -> Unit = { _, _ -> },
) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val servers by vm.servers.collectAsStateWithLifecycle()
    val unknownCountry = stringResource(UiR.string.unknown_country)
    var confirm by remember { mutableStateOf(false) }
    val blocked = vm.countryCode in blockedTargets
    if (confirm) {
        ConfirmBlockDialog(
            name = countryDisplayName(vm.countryCode, null, unknownCountry),
            blocked = blocked,
            onConfirm = {
                onToggleBlock(org.netmap.core.model.RuleKind.COUNTRY, vm.countryCode)
                confirm = false
            },
            onDismiss = { confirm = false },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        countryFlag(vm.countryCode) + " " + countryDisplayName(vm.countryCode, null, unknownCountry),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Section(stringResource(R.string.section_apps))
            if (apps.isEmpty()) Text(stringResource(R.string.detail_empty), style = MaterialTheme.typography.bodyMedium)
            apps.forEach { a -> AppEntry(a) }
            Section(stringResource(R.string.section_servers))
            if (servers.isEmpty()) Text(stringResource(R.string.detail_empty), style = MaterialTheme.typography.bodyMedium)
            servers.forEach { s -> ServerEntry(s) }
            Spacer(Modifier.padding(12.dp))
            Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (blocked) R.string.unblock else R.string.block))
            }
            Spacer(Modifier.padding(8.dp))
            OutlinedButton(onClick = onOpenLog, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.show_connections))
            }
        }
    }
}

@Composable
private fun AppEntry(a: AppStat) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(a.packageName, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Text(a.appLabel, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${a.count} · ${formatBytes(a.bytes)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ServerEntry(s: ServerStat) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(countryFlag(s.countryCode), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(10.dp))
        Text(s.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(s.count.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.padding(8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall)
}
