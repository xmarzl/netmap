package org.netmap.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.netmap.core.model.EventFilter
import org.netmap.core.model.TimeRange

@Composable
fun timeRangeLabel(range: TimeRange): String = stringResource(
    when (range) {
        TimeRange.LIVE -> R.string.range_live
        TimeRange.HOUR -> R.string.range_hour
        TimeRange.DAY -> R.string.range_day
        TimeRange.WEEK -> R.string.range_week
        TimeRange.ALL -> R.string.range_all
    },
)

/** Zwei Chips für „Handy gesperrt“ und „Nur Hintergrund“ – derselbe Filter in Logs, Karte und Legende. */
@Composable
fun ScreenFilterChips(
    filter: EventFilter,
    onScreenOff: (Boolean) -> Unit,
    onBackgroundOnly: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = filter.screenOff,
            onClick = { onScreenOff(!filter.screenOff) },
            label = { Text(stringResource(R.string.filter_screen_off)) },
        )
        FilterChip(
            selected = filter.backgroundOnly,
            onClick = { onBackgroundOnly(!filter.backgroundOnly) },
            label = { Text(stringResource(R.string.filter_background_only)) },
        )
    }
}

/** Zeigt aktive Filter als Chip mit Zurücksetzen. Unsichtbar ohne Filter. */
@Composable
fun ActiveFilterBar(filter: EventFilter, onReset: () -> Unit, modifier: Modifier = Modifier) {
    if (!filter.isActive) return
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AssistChip(
            onClick = onReset,
            label = {
                val parts = buildList {
                    if (filter.range != TimeRange.ALL) add(timeRangeLabel(filter.range))
                    val n = filter.apps.size + filter.countries.size + (if (filter.query.isNotBlank()) 1 else 0)
                    if (n > 0) add(pluralStringResource(R.plurals.filters_active, n, n))
                }
                Text(parts.joinToString(" · "))
            },
            leadingIcon = { Icon(Icons.Filled.FilterList, null, Modifier.size(AssistChipDefaults.IconSize)) },
            trailingIcon = {
                Icon(Icons.Filled.Close, stringResource(R.string.filter_reset), Modifier.size(AssistChipDefaults.IconSize))
            },
        )
    }
}
