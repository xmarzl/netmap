package org.netmap.feature.logs

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.ConnectionKinds
import org.netmap.core.model.Direction
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.Protocol
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.connectionKindLabel
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.formatDateTime
import org.netmap.core.ui.formatDuration
import org.netmap.core.ui.purposeLabel
import java.util.Locale
import org.netmap.core.ui.R as UiR

object Whois {
    /** RDAP-Suche der ARIN; leitet für Adressen anderer Regionen (RIPE, APNIC …) automatisch weiter. */
    fun ipUrl(ip: String): String = "https://search.arin.net/rdap/?query=" + Uri.encode(ip)

    /** Offizielle ICANN-Registrierungsdaten-Suche. */
    fun domainUrl(domain: String): String = "https://lookup.icann.org/en/lookup?name=" + Uri.encode(registrable(domain))

    /** Grobe Näherung an die registrierbare Domain (letzte zwei Labels). */
    fun registrable(domain: String): String {
        val parts = domain.trimEnd('.').split('.')
        return if (parts.size <= 2) domain else parts.takeLast(2).joinToString(".")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    vm: EventDetailViewModel,
    onBack: () -> Unit,
    onOpenApp: (packageName: String, label: String) -> Unit,
    onOpenCountry: (countryCode: String) -> Unit,
    blockedTargets: Set<String> = emptySet(),
    onToggleBlock: (org.netmap.core.model.RuleKind, String) -> Unit = { _, _ -> },
) {
    val e by vm.event.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { pad ->
        val event = e ?: return@Scaffold
        var confirm by remember { mutableStateOf(false) }
        val blocked = event.packageName in blockedTargets
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(if (blocked) R.string.unblock else R.string.block)) },
                text = { Text(stringResource(R.string.block_confirm, event.appLabel)) },
                confirmButton = {
                    TextButton(onClick = {
                        onToggleBlock(org.netmap.core.model.RuleKind.APP, event.packageName)
                        confirm = false
                    }) { Text(stringResource(if (blocked) R.string.unblock else R.string.block)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
        DetailContent(
            event,
            Modifier.padding(pad),
            onOpenApp,
            onOpenCountry,
            blocked,
            { confirm = true },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    e: ConnectionEvent,
    modifier: Modifier,
    onOpenApp: (String, String) -> Unit,
    onOpenCountry: (String) -> Unit,
    appBlocked: Boolean,
    onToggleAppBlock: () -> Unit,
) {
    val ctx = LocalContext.current
    val unknown = stringResource(UiR.string.unknown)
    fun open(url: String) = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(e.packageName, size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(e.appLabel, style = MaterialTheme.typography.titleLarge)
                Text(e.displayHost, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.padding(4.dp))
        SelectionContainer {
            Column {
                Field(R.string.f_time, formatDateTime(e.timestamp))
                Field(R.string.f_app, "${e.appLabel}\n${e.packageName}")
                Field(R.string.f_uid, if (e.uid >= 0) e.uid.toString() else unknown)
                Field(R.string.f_protocol, e.protocol.name)
                if (e.protocol != Protocol.DNS) {
                    Field(R.string.f_direction, stringResource(if (e.direction == Direction.OUTBOUND) R.string.dir_out else R.string.dir_in))
                }
                // Bytes und Dauer stehen im Block „Was wurde gesendet“ weiter unten.
                Field(
                    R.string.f_status,
                    stringResource(
                        when (e.status) {
                            FlowStatus.RESOLVED -> R.string.status_resolved
                            FlowStatus.ACTIVE -> R.string.status_active
                            FlowStatus.CLOSED -> R.string.status_closed
                            FlowStatus.BLOCKED -> R.string.status_blocked
                        },
                    ),
                )
                e.domain?.let { Field(R.string.f_domain, it) }
                e.sni?.let { Field(R.string.f_sni, it) }
                Field(R.string.f_ip, e.ip)
                if (e.port > 0) Field(R.string.f_port, e.port.toString())
                if (e.localPort > 0) Field(R.string.f_local_port, e.localPort.toString())
                Field(R.string.f_country, countryFlag(e.countryCode) + " " + countryDisplayName(e.countryCode, e.countryName, unknown))
                e.city?.let { Field(R.string.f_city, it) }
                if (e.lat != null && e.lon != null) {
                    Field(R.string.f_coordinates, String.format(Locale.ROOT, "%.4f, %.4f", e.lat, e.lon))
                }
            }
        }
        if (e.protocol != Protocol.DNS) {
            Spacer(Modifier.padding(12.dp))
            Text(stringResource(R.string.sent_section), style = MaterialTheme.typography.titleSmall)
            val kind = e.connectionKind
            SelectionContainer {
                Column {
                    Field(R.string.f_target_name, e.displayHost)
                    if (kind != null) Field(R.string.f_kind, connectionKindLabel(kind))
                    e.alpn?.let { Field(R.string.f_alpn, it) }
                    e.httpRequestLine?.let { Field(R.string.f_http_line, it) }
                    e.purpose?.let { Field(R.string.f_purpose, purposeLabel(it)) }
                    Field(R.string.f_bytes_out, formatBytes(e.bytesOut))
                    Field(R.string.f_bytes_in, formatBytes(e.bytesIn))
                    Field(R.string.f_duration, formatDuration(e.durationMs))
                }
            }
            if (kind != null && kind in ConnectionKinds.ENCRYPTED) {
                Text(
                    stringResource(R.string.encrypted_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.padding(8.dp))
        Text(stringResource(R.string.whois_hint), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { open(Whois.ipUrl(e.ip)) }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.whois_ip))
            }
            (e.domain ?: e.sni)?.let { d ->
                OutlinedButton(onClick = { open(Whois.domainUrl(d)) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.whois_domain))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onToggleAppBlock) {
                Text(stringResource(if (appBlocked) R.string.unblock else R.string.block))
            }
            AssistChip(onClick = { onOpenApp(e.packageName, e.appLabel) }, label = { Text(stringResource(R.string.log_of_app)) })
            AssistChip(onClick = { onOpenCountry(e.countryCode ?: "??") }, label = { Text(stringResource(R.string.log_of_country)) })
        }
    }
}

@Composable
private fun Field(label: Int, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
    HorizontalDivider()
}
