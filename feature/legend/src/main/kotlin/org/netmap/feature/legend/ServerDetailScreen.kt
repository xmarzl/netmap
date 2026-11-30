package org.netmap.feature.legend

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.model.Purpose
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.ui.PurposeChip
import org.netmap.core.ui.connectionKindLabel
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.formatDateTime
import org.netmap.core.ui.R as UiR

/** Daten der Server-Detailseite: Server, Verbindungsarten und Apps (alle ohne globalen Filter). */
data class ServerDetailData(
    val server: ServerStat,
    val kinds: List<ServerKindStat>,
    val apps: List<ServerAppStat>,
)

class ServerDetailViewModel(events: EventRepository, serverKey: String) : ViewModel() {

    private val mutable = MutableStateFlow<ServerDetailData?>(null)
    val detail: StateFlow<ServerDetailData?> = mutable.asStateFlow()

    init {
        viewModelScope.launch {
            mutable.value = events.serverDetail(serverKey)?.let { s ->
                ServerDetailData(s, events.serverKinds(serverKey), events.serverApps(serverKey))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailScreen(
    vm: ServerDetailViewModel,
    onBack: () -> Unit,
    onOpenLog: (name: String) -> Unit,
    blockedTargets: Set<String> = emptySet(),
    onToggleBlock: (org.netmap.core.model.RuleKind, String) -> Unit = { _, _ -> },
) {
    val detail by vm.detail.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.server_detail_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { pad ->
        val d = detail
        if (d == null) {
            Text(stringResource(R.string.detail_empty), Modifier.padding(pad).padding(24.dp), style = MaterialTheme.typography.bodyMedium)
            return@Scaffold
        }
        ServerDetailContent(
            d,
            Modifier.padding(pad).fillMaxSize(),
            onOpenLog,
            blockedTargets,
            onToggleBlock,
        )
    }
}

@Composable
private fun ServerDetailContent(
    d: ServerDetailData,
    modifier: Modifier,
    onOpenLog: (String) -> Unit,
    blockedTargets: Set<String>,
    onToggleBlock: (org.netmap.core.model.RuleKind, String) -> Unit,
) {
    val s = d.server
    val unknownCountry = stringResource(UiR.string.unknown_country)
    val unknown = stringResource(UiR.string.unknown)
    var confirm by remember { mutableStateOf(false) }
    // Ziel der Schnellsperre: Servername als Domain, sonst die erste IP.
    val blockKind = if (s.displayName.contains('.')) org.netmap.core.model.RuleKind.DOMAIN else org.netmap.core.model.RuleKind.IP
    val blockTarget = if (blockKind == org.netmap.core.model.RuleKind.DOMAIN) s.displayName else s.ipList.firstOrNull() ?: return
    val blocked = blockTarget in blockedTargets
    if (confirm) {
        ConfirmBlockDialog(
            name = blockTarget,
            blocked = blocked,
            onConfirm = {
                onToggleBlock(blockKind, blockTarget)
                confirm = false
            },
            onDismiss = { confirm = false },
        )
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(s.displayName, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.padding(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(countryFlag(s.countryCode), style = MaterialTheme.typography.titleMedium)
            Text(
                countryDisplayName(s.countryCode, s.countryName, unknownCountry) + (s.city?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            s.purpose?.takeIf { it != Purpose.OTHER }?.let { PurposeChip(it) }
        }
        Button(onClick = { confirm = true }) {
            Text(stringResource(if (blocked) R.string.unblock else R.string.block))
        }
        Spacer(Modifier.padding(8.dp))
        SelectionContainer {
            Column {
                DetailRow(stringResource(R.string.f_ips), s.ipList.joinToString("\n").ifEmpty { unknown })
                DetailRow(stringResource(R.string.f_sent), "↑ ${formatBytes(s.bytesOut)}")
                DetailRow(stringResource(R.string.f_received), "↓ ${formatBytes(s.bytesIn)}")
                DetailRow(stringResource(R.string.f_first_seen), formatDateTime(s.firstSeen))
                DetailRow(stringResource(R.string.f_last_seen), formatDateTime(s.lastSeen))
            }
        }
        Section(stringResource(R.string.section_kinds))
        d.kinds.forEach { k ->
            DetailRow(
                k.kind?.let { connectionKindLabel(it) } ?: unknown,
                k.count.toString(),
            )
        }
        Section(stringResource(R.string.section_apps))
        d.apps.forEach { a ->
            DetailRow(a.appLabel, "${a.count} · ${formatBytes(a.bytes)}")
        }
        Spacer(Modifier.padding(12.dp))
        Button(onClick = { onOpenLog(s.displayName) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.show_connections))
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.padding(8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall)
    HorizontalDivider()
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
