package org.netmap.ui

import android.net.InetAddresses
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netmap.AppEnvironment
import org.netmap.DeviceSettings
import org.netmap.R
import org.netmap.core.data.repo.Settings
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.DnsMode
import org.netmap.core.ui.formatBytes
import org.netmap.core.ui.formatDateTime
import org.netmap.core.ui.formatDuration
import org.netmap.geo.GeoDbState
import androidx.core.content.FileProvider
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(env: AppEnvironment, onBack: () -> Unit) {
    val s by env.settings.settings.collectAsStateWithLifecycle()
    val geo by env.geoDb.state.collectAsStateWithLifecycle()
    val stats by env.capture.stats.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    var dnsText by remember { mutableStateOf(s.upstreamDns) }
    var dotText by remember { mutableStateOf(s.dotHost) }
    val dotValid = remember(dotText) { dotText.trim().isNotEmpty() && !dotText.trim().contains(' ') }
    var limitText by remember(s.mobileLimitMb) { mutableStateOf(s.mobileLimitMb.toString()) }
    val limitMb = remember(limitText) { limitText.trim().toIntOrNull()?.coerceAtLeast(0) }
    var storage by remember { mutableStateOf<StorageStats?>(null) }
    var storageLoading by remember { mutableStateOf(false) }
    val dnsValid = remember(dnsText) { runCatching { InetAddresses.parseNumericAddress(dnsText.trim()) }.isSuccess }

    fun change(restart: Boolean = false, f: (Settings) -> Settings) {
        env.settings.update(f)
        if (restart) env.capture.restartIfRunning()
    }

    fun refreshStorage() {
        if (storageLoading) return
        storageLoading = true
        scope.launch {
            storage = withContext(Dispatchers.IO) { storageStats(ctx, env.events) }
            storageLoading = false
        }
    }

    LaunchedEffect(Unit) { refreshStorage() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Section(R.string.s_capture)
            ModeOption(
                selected = s.captureMode == CaptureMode.DNS,
                title = R.string.mode_dns,
                desc = R.string.mode_dns_desc,
                onClick = { change(restart = true) { it.copy(captureMode = CaptureMode.DNS) } },
            )
            ModeOption(
                selected = s.captureMode == CaptureMode.FULL,
                title = R.string.mode_full,
                desc = R.string.mode_full_desc,
                onClick = { change(restart = true) { it.copy(captureMode = CaptureMode.FULL) } },
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = dnsText,
                    onValueChange = { dnsText = it },
                    label = { Text(stringResource(R.string.upstream_dns)) },
                    isError = !dnsValid,
                    supportingText = { Text(stringResource(if (dnsValid) R.string.upstream_dns_hint else R.string.upstream_dns_invalid)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("9.9.9.9" to "Quad9", "149.112.112.112" to "Quad9 2", "2620:fe::fe" to "Quad9 IPv6").forEach { (ip, name) ->
                        FilterChip(selected = dnsText == ip, onClick = { dnsText = ip }, label = { Text(name) })
                    }
                    TextButton(
                        enabled = dnsValid && dnsText.trim() != s.upstreamDns,
                        onClick = { change(restart = true) { it.copy(upstreamDns = dnsText.trim()) } },
                    ) { Text(stringResource(R.string.action_apply)) }
                }
                Text(
                    stringResource(R.string.dns_mode),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 8.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FilterChip(
                        selected = s.dnsMode == DnsMode.UDP,
                        onClick = { change(restart = true) { it.copy(dnsMode = DnsMode.UDP) } },
                        label = { Text(stringResource(R.string.dns_mode_udp)) },
                    )
                    FilterChip(
                        selected = s.dnsMode == DnsMode.DOT,
                        onClick = { change(restart = true) { it.copy(dnsMode = DnsMode.DOT) } },
                        label = { Text(stringResource(R.string.dns_mode_dot)) },
                    )
                }
                if (s.dnsMode == DnsMode.DOT) {
                    OutlinedTextField(
                        value = dotText,
                        onValueChange = { dotText = it },
                        label = { Text(stringResource(R.string.dot_host)) },
                        isError = !dotValid,
                        supportingText = { Text(stringResource(if (dotValid) R.string.dot_host_hint else R.string.dot_host_invalid)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    TextButton(
                        enabled = dotValid && dotText.trim() != s.dotHost,
                        onClick = { change(restart = true) { it.copy(dotHost = dotText.trim()) } },
                    ) { Text(stringResource(R.string.action_apply)) }
                }
            }
            Toggle(R.string.exclude_lan, R.string.exclude_lan_desc, s.excludeLan, enabled = s.captureMode == CaptureMode.FULL) {
                change(restart = true) { st -> st.copy(excludeLan = it) }
            }
            Toggle(R.string.start_on_boot, R.string.start_on_boot_desc, s.startOnBoot) { v -> change { it.copy(startOnBoot = v) } }
            ActionRow(R.string.always_on, R.string.always_on_desc) { DeviceSettings.openVpnSettings(ctx) }

            Section(R.string.s_pcap)
            Toggle(R.string.pcap_capture, R.string.pcap_capture_desc, s.pcapCapture) { v ->
                change { it.copy(pcapCapture = v) }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { sharePcap(ctx) }, enabled = pcapFiles(ctx).isNotEmpty()) {
                    Text(stringResource(R.string.pcap_share))
                }
                OutlinedButton(onClick = { deletePcap(ctx) }, enabled = pcapFiles(ctx).isNotEmpty()) {
                    Text(stringResource(R.string.pcap_delete))
                }
            }

            Section(R.string.s_data)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.retention), style = MaterialTheme.typography.bodyLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Settings.RETENTION_CHOICES.forEach { d ->
                        FilterChip(
                            selected = s.retentionDays == d,
                            onClick = { change { it.copy(retentionDays = d) } },
                            label = { Text(if (d == 0) stringResource(R.string.retention_forever_default) else stringResource(R.string.retention_days, d)) },
                        )
                    }
                }
            }
            Toggle(R.string.mobile_limit_warning, R.string.mobile_limit_warning_desc, s.mobileLimitWarning) { v ->
                change { it.copy(mobileLimitWarning = v) }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it },
                    label = { Text(stringResource(R.string.mobile_limit_mb)) },
                    supportingText = { Text(stringResource(R.string.mobile_limit_mb_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    enabled = limitMb != null && limitMb != s.mobileLimitMb,
                    onClick = { change { it.copy(mobileLimitMb = limitMb!!) } },
                ) { Text(stringResource(R.string.action_apply)) }
            }
            Toggle(R.string.weekly_report, R.string.weekly_report_desc, s.weeklyReport) { v ->
                change { it.copy(weeklyReport = v) }
            }
            Toggle(R.string.new_country_alerts, R.string.new_country_alerts_desc, s.newCountryAlerts) { v -> change { it.copy(newCountryAlerts = v) } }
            Toggle(R.string.ask_new_connections, R.string.ask_new_connections_desc, s.askNewConnections) { v -> change { it.copy(askNewConnections = v) } }
            ActionRow(R.string.clear_logs, R.string.clear_logs_desc) { confirmClear = true }

            Section(R.string.s_storage)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                val st = storage
                if (st == null) {
                    Text(stringResource(R.string.storage_loading), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Stat(R.string.storage_db, formatBytes(st.dbBytes))
                    Stat(R.string.storage_geo, formatBytes(st.geoDbBytes))
                    Stat(R.string.storage_tiles, formatBytes(st.tilesBytes))
                    Stat(R.string.storage_total, formatBytes(st.totalBytes))
                    Stat(R.string.storage_events, st.eventCount.toString())
                }
                OutlinedButton(
                    onClick = ::refreshStorage,
                    enabled = !storageLoading,
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(stringResource(R.string.action_refresh)) }
                Text(stringResource(R.string.storage_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }

            Section(R.string.s_map)
            Toggle(R.string.show_lines, R.string.show_lines_desc, s.showLines) { v -> change { it.copy(showLines = v) } }
            Toggle(R.string.own_location, R.string.own_location_desc, s.ownLocationFromIp) { v ->
                change { it.copy(ownLocationFromIp = v, ownLat = if (v) it.ownLat else null, ownLon = if (v) it.ownLon else null) }
                if (v) env.refreshOwnLocation()
            }
            Toggle(R.string.size_by_bytes, R.string.size_by_bytes_desc, s.dotSizeByBytes) { v -> change { it.copy(dotSizeByBytes = v) } }

            Section(R.string.s_geo)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    when (val g = geo) {
                        GeoDbState.Missing -> stringResource(R.string.geo_missing)
                        is GeoDbState.Downloading -> stringResource(R.string.banner_geo_downloading, ((g.progress ?: 0f) * 100).toInt())
                        is GeoDbState.Ready -> stringResource(R.string.geo_ready, g.month ?: "?", formatBytes(g.fileSize), formatDateTime(g.updatedAt))
                        is GeoDbState.Failed -> stringResource(R.string.banner_geo_failed, g.message)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                (geo as? GeoDbState.Downloading)?.progress?.let { p ->
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (geo is GeoDbState.Downloading) {
                        OutlinedButton(onClick = env.geoDb::cancelDownload) { Text(stringResource(R.string.action_cancel)) }
                    } else {
                        OutlinedButton(onClick = env.geoDb::download) {
                            Text(stringResource(if (geo is GeoDbState.Ready) R.string.action_update else R.string.action_download))
                        }
                        if (geo is GeoDbState.Ready) OutlinedButton(onClick = env.geoDb::delete) { Text(stringResource(R.string.action_delete)) }
                    }
                }
                Text(stringResource(R.string.geo_source), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
            Toggle(R.string.geo_auto_update, R.string.geo_auto_update_desc, s.geoAutoUpdate) { v -> change { it.copy(geoAutoUpdate = v) } }

            Section(R.string.s_device)
            if (DeviceSettings.isXiaomi) {
                ActionRow(R.string.xiaomi_autostart, R.string.xiaomi_autostart_desc) { DeviceSettings.openAutostart(ctx) }
            }
            ActionRow(
                R.string.battery,
                if (DeviceSettings.isIgnoringBatteryOptimizations(ctx)) R.string.battery_ok else R.string.battery_desc,
            ) { DeviceSettings.openBatterySettings(ctx) }
            ActionRow(R.string.private_dns, R.string.private_dns_desc) { DeviceSettings.openPrivateDnsSettings(ctx) }

            Section(R.string.s_performance)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (stats.startedAt == 0L) {
                    Text(stringResource(R.string.perf_not_running), style = MaterialTheme.typography.bodyMedium)
                } else {
                    val up = System.currentTimeMillis() - stats.startedAt
                    Stat(R.string.perf_uptime, formatDuration(up))
                    Stat(R.string.perf_cpu, formatDuration(stats.cpuTimeMs) + " (" + String.format("%.2f", 100.0 * stats.cpuTimeMs / up.coerceAtLeast(1)) + " %)")
                    Stat(R.string.perf_packets, "${stats.packetsFromApps} ↑ / ${stats.packetsToApps} ↓")
                    Stat(R.string.perf_bytes, "${formatBytes(stats.bytesFromApps)} ↑ / ${formatBytes(stats.bytesToApps)} ↓")
                    Stat(R.string.perf_flows, "${stats.activeFlows} / ${stats.totalFlows}")
                    Stat(R.string.perf_dns, stats.dnsAnswers.toString())
                    Stat(R.string.perf_stored, stats.eventsStored.toString())
                }
                Text(stringResource(R.string.perf_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_logs)) },
            text = { Text(stringResource(R.string.clear_logs_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { env.events.clear() }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Section(title: Int) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        stringResource(title),
        Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ModeOption(selected: Boolean, title: Int, desc: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(top = 10.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Toggle(title: Int, desc: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ActionRow(title: Int, desc: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Stat(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------------------------------------------------------- PCAP-Mitschnitt

private const val PCAP_MIME = "application/vnd.tcpdump.pcap"

/** Muss zur Provider-Deklaration im Manifest passen. */
private fun pcapAuthority(ctx: android.content.Context) = "${ctx.packageName}.exports"

private fun pcapDir(ctx: android.content.Context) = File(ctx.filesDir, "pcap")

private fun pcapFiles(ctx: android.content.Context): List<File> =
    pcapDir(ctx).listFiles()?.filter { it.isFile && it.length() > 0 }?.sortedBy { it.name } ?: emptyList()

/** Mitschnitt über das Teilen-Menü anbieten (alle Dateien, MIME application/vnd.tcpdump.pcap). */
private fun sharePcap(ctx: android.content.Context) {
    val files = pcapFiles(ctx)
    if (files.isEmpty()) return
    val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, pcapAuthority(ctx), it) })
    val intent = if (uris.size == 1) {
        android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType(PCAP_MIME)
            .putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
    } else {
        android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE)
            .setType(PCAP_MIME)
            .putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
    }
    intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(
        android.content.Intent.createChooser(intent, ctx.getString(org.netmap.R.string.pcap_share))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Alle Mitschnitt-Dateien auf dem Gerät löschen. */
private fun deletePcap(ctx: android.content.Context) {
    pcapFiles(ctx).forEach { runCatching { it.delete() } }
}
