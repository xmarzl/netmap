package org.netmap.feature.legend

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.core.model.AppStat
import org.netmap.core.model.CountryStat
import org.netmap.core.model.SortOrder
import org.netmap.core.model.TimeRange
import org.netmap.core.model.sortedBy
import org.netmap.core.ui.AppDot
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.timeRangeLabel
import org.netmap.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegendScreen(
    vm: LegendViewModel,
    onOpenAppLog: (packageName: String, label: String) -> Unit,
    onOpenCountryLog: (countryCode: String) -> Unit,
) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val countriesRaw by vm.countries.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val unknown = stringResource(UiR.string.unknown_country)
    val countries = remember(countriesRaw, sort) {
        countriesRaw.sortedBy(sort) { countryDisplayName(it.countryCode, it.countryName, unknown) }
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
            Text(stringResource(R.string.sort_label), style = MaterialTheme.typography.labelMedium)
            SortOrder.entries.filter { it == SortOrder.ALPHABETICAL || it == SortOrder.COUNT || it == SortOrder.BYTES }.forEach { s ->
                FilterChip(
                    selected = sort == s,
                    onClick = { vm.setSort(s) },
                    label = {
                        Text(
                            stringResource(
                                when (s) {
                                    SortOrder.ALPHABETICAL -> R.string.sort_alpha
                                    SortOrder.COUNT -> R.string.sort_count
                                    SortOrder.BYTES -> R.string.sort_bytes
                                    else -> R.string.sort_count
                                },
                            ),
                        )
                    },
                )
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
        }
        if (tab == 0) {
            if (apps.isEmpty()) Empty()
            LazyColumn(Modifier.fillMaxSize()) {
                items(apps, key = { it.packageName }) { a ->
                    AppRow(a, a.packageName in filter.apps, { vm.toggleApp(a.packageName) }, { onOpenAppLog(a.packageName, a.appLabel) })
                    HorizontalDivider()
                }
            }
        } else {
            if (countries.isEmpty()) Empty()
            LazyColumn(Modifier.fillMaxSize()) {
                items(countries, key = { it.countryCode }) { c ->
                    CountryRow(c, c.countryCode in filter.countries, unknown, { vm.toggleCountry(c.countryCode) }, { onOpenCountryLog(c.countryCode) })
                    HorizontalDivider()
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
private fun AppRow(a: AppStat, selected: Boolean, onToggle: () -> Unit, onLog: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        AppIcon(a.packageName, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.appLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stats(a.count, a.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppDot(a.packageName)
        IconButton(onClick = onLog) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.open_log)) }
    }
}

@Composable
private fun CountryRow(c: CountryStat, selected: Boolean, unknown: String, onToggle: () -> Unit, onLog: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Text(countryFlag(c.countryCode), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(countryDisplayName(c.countryCode, c.countryName, unknown), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stats(c.count, c.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onLog) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.open_log)) }
    }
}

@Composable
private fun stats(count: Int, bytes: Long): String {
    val c = androidx.compose.ui.res.pluralStringResource(UiR.plurals.connections, count, count)
    return if (bytes > 0) "$c · ${formatBytes(bytes)}" else c
}
