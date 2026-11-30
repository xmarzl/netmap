package org.netmap.feature.logs

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.Protocol
import org.netmap.core.model.Purpose
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.PurposeChip
import org.netmap.core.ui.connectionKindLabel
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.formatDateTime
import org.netmap.core.ui.formatTime
import org.netmap.core.ui.R as UiR

/** Chronologische Liste mit Paging. Wird im Log-Tab, in Log-Bereichen und im Orts-Sheet benutzt. */
@Composable
fun LogList(
    items: LazyPagingItems<ConnectionEvent>,
    onOpen: (ConnectionEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.itemCount == 0 && items.loadState.refresh is LoadState.NotLoading) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.logs_empty), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        items(count = items.itemCount, key = items.itemKey { it.id }) { i ->
            val e = items[i]
            if (e != null) {
                LogRow(e, onOpen)
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun LogRow(e: ConnectionEvent, onOpen: (ConnectionEvent) -> Unit) {
    val unknown = stringResource(UiR.string.unknown_country)
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(e) }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(e.packageName, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.appLabel,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (DateUtils.isToday(e.timestamp)) formatTime(e.timestamp) else formatDateTime(e.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                e.displayHost + if (e.displayHost != e.ip) "  ·  ${e.ip}" else "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    countryFlag(e.countryCode) + " " +
                        (e.city?.let { "$it, " } ?: "") + countryDisplayName(e.countryCode, e.countryName, unknown),
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ProtocolBadge(e)
                e.purpose?.takeIf { it != Purpose.OTHER }?.let { PurposeChip(it) }
                if (e.totalBytes > 0) Text(formatBytes(e.totalBytes), style = MaterialTheme.typography.labelSmall)
                if (e.status == FlowStatus.BLOCKED) {
                    Text(
                        stringResource(R.string.status_blocked),
                        Modifier
                            .background(Color(0xFFC62828).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFC62828),
                    )
                }
                if (e.status == FlowStatus.ACTIVE) {
                    Box(Modifier.size(8.dp).background(Color(0xFF2E7D32), CircleShape))
                }
            }
        }
    }
}

/** Chip für die Verbindungsart: gespeichertes Etikett, sonst abgeleitet aus Protokoll und Port. */
@Composable
private fun ProtocolBadge(e: ConnectionEvent) {
    val text = e.connectionKind?.let { connectionKindLabel(it) }
        ?: if (e.protocol == Protocol.DNS || e.port == 0) e.protocol.name else "${e.protocol.name} ${e.port}"
    Text(
        text,
        Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
    )
}
