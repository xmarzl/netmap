package org.netmap.feature.legend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.CompareKind
import org.netmap.core.model.CompareRow
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.TimeRange
import org.netmap.core.model.TimelineBucket
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.formatDateTime
import org.netmap.core.ui.formatTime
import org.netmap.core.ui.R as UiR

private val LockedColor = Color(0xFFEF6C00)
private val BackgroundColor = Color(0xFF00897B)
private val MobileColor = Color(0xFF1E88E5)
private val MaterialSelection = Color(0xFF555555)

/** Verlauf-Tab: Säulendiagramm, darunter Hintergrundverkehr und Wochenvergleich. */
@Composable
fun TimelineScreen(vm: TimelineViewModel, onOpenLog: (TimeRange) -> Unit) {
    val period by vm.period.collectAsStateWithLifecycle()
    val buckets by vm.timeline.collectAsStateWithLifecycle()
    val background by vm.background.collectAsStateWithLifecycle()
    val compare by vm.compare.collectAsStateWithLifecycle()
    val mobile by vm.mobileUsage.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<TimelineBucket?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TimelinePeriod.entries.forEach { p ->
                FilterChip(selected = period == p, onClick = { vm.setPeriod(p) }, label = { Text(periodLabel(p)) })
            }
        }
        BarChart(buckets, period, selected) { selected = it }
        selected?.let { b ->
            BucketCard(b, period) { onOpenLog(period.range) }
        }
        ExpandableCard(stringResource(R.string.timeline_section_mobile)) {
            MobileSection(mobile)
        }
        ExpandableCard(stringResource(R.string.timeline_section_bg)) {
            if (background.isEmpty()) Text(stringResource(R.string.detail_empty), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            background.forEach { BackgroundRow(it) }
        }
        ExpandableCard(stringResource(R.string.timeline_section_compare)) {
            CompareSection(compare)
        }
    }
}

@Composable
private fun periodLabel(p: TimelinePeriod): String = stringResource(
    when (p) {
        TimelinePeriod.HOUR -> UiR.string.range_hour
        TimelinePeriod.DAY -> UiR.string.range_day
        TimelinePeriod.WEEK -> UiR.string.range_week
    },
)

/** Säulendiagramm: Gesamtanzahl, am Boden der Anteil Hintergrund (türkis) und Handy gesperrt (orange). */
@Composable
private fun BarChart(buckets: List<TimelineBucket>, period: TimelinePeriod, selected: TimelineBucket?, onTap: (TimelineBucket) -> Unit) {
    val barColor = MaterialTheme.colorScheme.primary
    var maxCount by remember { mutableIntStateOf(1) }
    maxCount = buckets.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .pointerInput(buckets, period) {
                    // Einfacher Treffer: Säulenbreite = Breite / Anzahl, Zeitachse läuft aufsteigend.
                    detectTapGestures { pos ->
                        if (buckets.isNotEmpty()) {
                            val barW = size.width.toFloat() / buckets.size
                            val i = (pos.x / barW).toInt().coerceIn(0, buckets.size - 1)
                            onTap(buckets[i])
                        }
                    }
                },
        ) {
            if (buckets.isEmpty()) return@Canvas
            val barW = size.width / buckets.size
            val gap = (barW * 0.15f).coerceAtMost(4.dp.toPx())
            buckets.forEachIndexed { i, b ->
                val x = i * barW + gap / 2
                val w = barW - gap
                val sel = selected != null && b.start == selected.start
                val hTotal = size.height * b.count / maxCount
                val hBg = size.height * b.backgroundCount / maxCount
                val hLock = size.height * b.screenOffCount / maxCount
                drawRect(
                    barColor,
                    topLeft = Offset(x, size.height - hTotal),
                    size = Size(w, hTotal),
                )
                drawRect(
                    BackgroundColor,
                    topLeft = Offset(x, size.height - hBg),
                    size = Size(w, hBg),
                )
                drawRect(
                    LockedColor,
                    topLeft = Offset(x, size.height - hBg - hLock),
                    size = Size(w, hLock),
                )
                if (sel) {
                    // Auswahl: Unterstrich unter der angetippten Säule.
                    drawRect(
                        MaterialSelection,
                        topLeft = Offset(x, size.height - 3.dp.toPx()),
                        size = Size(w, 3.dp.toPx()),
                    )
                }
            }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(barColor, stringResource(R.string.timeline_total))
            LegendDot(BackgroundColor, stringResource(R.string.timeline_background))
            LegendDot(LockedColor, stringResource(R.string.timeline_locked))
        }
        if (buckets.isEmpty()) Text(stringResource(R.string.legend_empty), Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall)
    }
}

/** Details der angetippten Säule mit Knopf, der das Log für den passenden Zeitraum öffnet. */
@Composable
private fun BucketCard(b: TimelineBucket, period: TimelinePeriod, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            val end = b.start + period.bucketMillis
            Text(formatDateTime(b.start) + " – " + formatTime(end), style = MaterialTheme.typography.titleSmall)
            val c = pluralStringResource(UiR.plurals.connections, b.count, b.count)
            Text(
                c + (if (b.bytes > 0) " · " + formatBytes(b.bytes) else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onOpen) { Text(stringResource(R.string.show_connections)) }
        }
    }
}

/** Einklappbare Karte mit Auf/Zurück-Pfeil. */
@Composable
private fun ExpandableCard(title: String, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
            }
            if (open) content()
        }
    }
}

/** Abschnitt Mobilfunk: Gesamtsumme und Balkenliste je App seit Monatsbeginn. */
@Composable
private fun MobileSection(usage: List<MobileUsage>) {
    val total = usage.sumOf { it.bytes }
    val max = usage.maxOfOrNull { it.bytes } ?: 0L
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(
            stringResource(R.string.timeline_mobile_total, formatBytes(total)),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (usage.isEmpty()) Text(stringResource(R.string.detail_empty), Modifier.padding(horizontal = 16.dp))
        usage.forEach { u ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        u.appLabel,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(formatBytes(u.bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val fraction = if (max > 0) u.bytes.toFloat() / max else 0f
                Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxSize().background(MobileColor))
                }
            }
        }
    }
}

/** Zeile Hintergrundverkehr: App mit Balken (Anteil Hintergrund) und Zahl. */
@Composable
private fun BackgroundRow(s: BackgroundStat) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.appLabel,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.timeline_bg_count, s.backgroundCount, s.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val fraction = if (s.count > 0) s.backgroundCount.toFloat() / s.count else 0f
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(
                Modifier.fillMaxWidth(fraction).fillMaxSize().background(BackgroundColor),
            )
        }
    }
}

/** Wochenvergleich: Umschalter App | Server | Land, je Zeile diese/letzte Woche und Veränderung. */
@Composable
private fun CompareSection(rows: List<CompareRow>) {
    var kind by rememberSaveable { mutableStateOf(CompareKind.APP) }
    var byChange by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.padding(bottom = 8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = kind == CompareKind.APP, onClick = { kind = CompareKind.APP }, label = { Text(stringResource(R.string.compare_kind_app)) })
            FilterChip(selected = kind == CompareKind.SERVER, onClick = { kind = CompareKind.SERVER }, label = { Text(stringResource(R.string.compare_kind_server)) })
            FilterChip(selected = kind == CompareKind.COUNTRY, onClick = { kind = CompareKind.COUNTRY }, label = { Text(stringResource(R.string.compare_kind_country)) })
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !byChange, onClick = { byChange = false }, label = { Text(stringResource(R.string.compare_sort_name)) })
            FilterChip(selected = byChange, onClick = { byChange = true }, label = { Text(stringResource(R.string.compare_sort_change)) })
        }
        val shown = remember(rows, kind, byChange) {
            val of = rows.filter { it.kind == kind }
            if (byChange) {
                of.sortedByDescending { kotlin.math.abs(changePercent(it) ?: 0) }
            } else {
                of.sortedBy { it.label.lowercase() }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(stringResource(R.string.compare_this), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            Text(stringResource(R.string.compare_prev), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            Text(stringResource(R.string.compare_change), style = MaterialTheme.typography.labelSmall)
        }
        if (shown.isEmpty()) Text(stringResource(R.string.detail_empty), Modifier.padding(horizontal = 16.dp))
        shown.forEach { CompareRowView(it) }
    }
}

private fun changePercent(r: CompareRow): Int? =
    if (r.countPrev > 0) ((r.countThis - r.countPrev) * 100 + r.countPrev / 2) / r.countPrev else null

@Composable
private fun CompareRowView(r: CompareRow) {
    val pct = changePercent(r)
    val color = when {
        pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
        pct > 0 -> MaterialTheme.colorScheme.error
        else -> Color(0xFF2E7D32)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(r.label, Modifier.weight(2f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${r.countThis}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text("${r.countPrev}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text(pct?.let { (if (it > 0) "+" else "") + "$it %" } ?: "", style = MaterialTheme.typography.bodySmall, color = color)
    }
}
