package org.netmap.feature.legend

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.core.model.CountryStat
import org.netmap.core.model.Purpose
import org.netmap.core.model.ScoredApp
import org.netmap.core.model.ServerStat
import org.netmap.core.model.SortOrder
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TrackerScore
import org.netmap.core.model.sortedBy
import org.netmap.core.ui.AppDot
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.PurposeChip
import org.netmap.core.ui.ScreenFilterChips
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.purposeLabel
import org.netmap.core.ui.timeRangeLabel
import org.netmap.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegendScreen(
    vm: LegendViewModel,
    onOpenAppLog: (packageName: String, label: String) -> Unit,
    onOpenCountryLog: (countryCode: String) -> Unit,
    onOpenServerLog: (serverKey: String, name: String) -> Unit,
    onOpenServerDetail: (serverKey: String) -> Unit,
    onOpenCountryDetail: (countryCode: String) -> Unit,
    blockedApps: Set<String> = emptySet(),
    onToggleAppBlock: (packageName: String) -> Unit = {},
) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val apps by vm.scoredApps.collectAsStateWithLifecycle()
    val countriesRaw by vm.countries.collectAsStateWithLifecycle()
    val servers by vm.servers.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val unknown = stringResource(UiR.string.unknown_country)
    val countries = remember(countriesRaw, sort) {
        countriesRaw.sortedBy(sort) { countryDisplayName(it.countryCode, it.countryName, unknown) }
    }
    val sortEntries = if (tab == 0) SortOrder.entries else SortOrder.entries.filter { it != SortOrder.SCORE }
    var blockRequest by remember { mutableStateOf<String?>(null) }
    blockRequest?.let { pkg ->
        val label = apps.firstOrNull { it.app.packageName == pkg }?.app?.appLabel ?: pkg
        ConfirmBlockDialog(
            name = label,
            blocked = pkg in blockedApps,
            onConfirm = {
                onToggleAppBlock(pkg)
                blockRequest = null
            },
            onDismiss = { blockRequest = null },
        )
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = filter.query,
            onValueChange = vm::setQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.legend_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Filled.Clear, null) }
            },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TimeRange.entries.forEach { r ->
                FilterChip(selected = filter.range == r, onClick = { vm.setRange(r) }, label = { Text(timeRangeLabel(r)) })
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScreenFilterChips(filter, vm::setScreenOff, vm::setBackgroundOnly)
            Text(stringResource(R.string.purpose_label), style = MaterialTheme.typography.labelMedium)
            Purpose.entries.forEach { p ->
                FilterChip(
                    selected = p in filter.purposes,
                    onClick = { vm.togglePurpose(p) },
                    label = { Text(purposeLabel(p)) },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.sort_label), style = MaterialTheme.typography.labelMedium)
            sortEntries.forEach { s ->
                FilterChip(selected = sort == s, onClick = { vm.setSort(s) }, label = { Text(sortLabel(s)) })
            }
            if (filter.isActive) TextButton(onClick = vm::reset) { Text(stringResource(UiR.string.filter_reset)) }
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = {
                Text(stringResource(R.string.tab_apps, apps.size) + selectedSuffix(filter.apps.size))
            })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = {
                Text(stringResource(R.string.tab_countries, countries.size) + selectedSuffix(filter.countries.size))
            })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = {
                Text(stringResource(R.string.tab_servers, servers.size) + selectedSuffix(filter.servers.size))
            })
        }
        when (tab) {
            0 -> {
                if (apps.isEmpty()) Empty()
                LazyColumn(Modifier.fillMaxSize()) {
                    items(apps, key = { it.app.packageName }) { a ->
                        AppRow(
                            a,
                            a.app.packageName in filter.apps,
                            { vm.toggleApp(a.app.packageName) },
                            { onOpenAppLog(a.app.packageName, a.app.appLabel) },
                            a.app.packageName in blockedApps,
                            { blockRequest = a.app.packageName },
                        )
                        HorizontalDivider()
                    }
                }
            }
            1 -> {
                if (countries.isEmpty()) Empty()
                LazyColumn(Modifier.fillMaxSize()) {
                    items(countries, key = { it.countryCode }) { c ->
                        CountryRow(
                            c,
                            c.countryCode in filter.countries,
                            unknown,
                            { vm.toggleCountry(c.countryCode) },
                            { onOpenCountryLog(c.countryCode) },
                            { onOpenCountryDetail(c.countryCode) },
                        )
                        HorizontalDivider()
                    }
                }
            }
            else -> {
                if (servers.isEmpty()) Empty()
                LazyColumn(Modifier.fillMaxSize()) {
                    items(servers, key = { it.serverKey }) { s ->
                        ServerRow(
                            s,
                            s.serverKey in filter.servers,
                            { vm.toggleServer(s.serverKey) },
                            { onOpenServerLog(s.serverKey, s.displayName) },
                            { onOpenServerDetail(s.serverKey) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun selectedSuffix(n: Int) = if (n > 0) " · " + stringResource(R.string.selected, n) else ""

@Composable
private fun Empty() {
    Text(stringResource(R.string.legend_empty), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun sortLabel(s: SortOrder): String = stringResource(
    when (s) {
        SortOrder.ALPHABETICAL -> R.string.sort_alpha
        SortOrder.COUNT -> R.string.sort_count
        SortOrder.BYTES -> R.string.sort_bytes
        SortOrder.LAST_SEEN -> R.string.sort_last_seen
        SortOrder.SCORE -> R.string.sort_score
    },
)

@Composable
private fun AppRow(a: ScoredApp, selected: Boolean, onToggle: () -> Unit, onLog: () -> Unit, blocked: Boolean, onBlock: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        AppIcon(a.app.packageName, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.app.appLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stats(a.app.count, a.app.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ScoreBadge(a.trackerScore)
        Spacer(Modifier.width(6.dp))
        AppDot(a.app.packageName)
        IconButton(onClick = onBlock) {
            Icon(
                Icons.Filled.Block,
                stringResource(if (blocked) R.string.unblock else R.string.block),
                tint = if (blocked) MaterialTheme.colorScheme.error else LocalContentColor.current,
            )
        }
        IconButton(onClick = onLog) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.open_log)) }
    }
}

/** Bestätigung für Schnellsperren. */
@Composable
fun ConfirmBlockDialog(name: String, blocked: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (blocked) R.string.unblock else R.string.block)) },
        text = { Text(stringResource(R.string.block_confirm, name)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(if (blocked) R.string.unblock else R.string.block)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ScoreBadge(score: Int) {
    val color = when (TrackerScore.level(score)) {
        TrackerScore.Level.GREEN -> Color(0xFF2E7D32)
        TrackerScore.Level.YELLOW -> Color(0xFFF9A825)
        TrackerScore.Level.RED -> Color(0xFFC62828)
    }
    Text(
        score.toString(),
        Modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
    )
}

@Composable
private fun CountryRow(c: CountryStat, selected: Boolean, unknown: String, onToggle: () -> Unit, onLog: () -> Unit, onDetail: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Text(countryFlag(c.countryCode), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(countryDisplayName(c.countryCode, c.countryName, unknown), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stats(c.count, c.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onDetail) { Icon(Icons.Filled.Info, stringResource(R.string.open_details)) }
        IconButton(onClick = onLog) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.open_log)) }
    }
}

@Composable
private fun ServerRow(s: ServerStat, selected: Boolean, onToggle: () -> Unit, onLog: () -> Unit, onDetail: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Text(countryFlag(s.countryCode), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(s.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(serverStatsLine(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            s.purpose?.takeIf { it != Purpose.OTHER }?.let { PurposeChip(it) }
        }
        IconButton(onClick = onDetail) { Icon(Icons.Filled.Info, stringResource(R.string.open_details)) }
        IconButton(onClick = onLog) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.open_log)) }
    }
}

@Composable
private fun serverStatsLine(s: ServerStat): String {
    val c = androidx.compose.ui.res.pluralStringResource(UiR.plurals.connections, s.count, s.count)
    return "$c · ↑ ${formatBytes(s.bytesOut)} · ↓ ${formatBytes(s.bytesIn)}"
}

@Composable
private fun stats(count: Int, bytes: Long): String {
    val c = androidx.compose.ui.res.pluralStringResource(UiR.plurals.connections, count, count)
    return if (bytes > 0) "$c · ${formatBytes(bytes)}" else c
}
