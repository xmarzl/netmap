package org.netmap.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.AppEnvironment
import org.netmap.DeviceSettings
import org.netmap.R
import org.netmap.geo.GeoDbState

/**
 * Erster Start: Erklärung, Hersteller-Einstellungen (Xiaomi: Autostart + „Keine Einschränkungen“),
 * Benachrichtigungen, GeoIP-Download.
 */
@Composable
fun OnboardingDialog(env: AppEnvironment, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val geo by env.geoDb.state.collectAsStateWithLifecycle()
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val steps = listOf(0, 1, 2)
    val last = steps.size - 1

    AlertDialog(
        onDismissRequest = { },
        title = {
            Text(
                stringResource(
                    when (step) {
                        0 -> R.string.ob_welcome_title
                        1 -> if (DeviceSettings.isXiaomi) R.string.ob_xiaomi_title else R.string.ob_battery_title
                        else -> R.string.ob_geo_title
                    },
                ),
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    0 -> {
                        Text(stringResource(R.string.ob_welcome_text))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            OutlinedButton(onClick = { notif.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.ob_allow_notifications))
                            }
                        }
                    }
                    1 -> {
                        Text(stringResource(if (DeviceSettings.isXiaomi) R.string.ob_xiaomi_text else R.string.ob_battery_text))
                        if (DeviceSettings.isXiaomi) {
                            OutlinedButton(onClick = { DeviceSettings.openAutostart(ctx) }, Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.ob_open_autostart))
                            }
                        }
                        OutlinedButton(onClick = { DeviceSettings.openBatterySettings(ctx) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.ob_open_battery))
                        }
                        Text(stringResource(R.string.ob_always_on_text), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { DeviceSettings.openVpnSettings(ctx) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.ob_open_vpn))
                        }
                    }
                    else -> {
                        Text(stringResource(R.string.ob_geo_text))
                        when (val g = geo) {
                            is GeoDbState.Downloading -> {
                                val p = g.progress
                                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(stringResource(R.string.banner_geo_downloading, ((p ?: 0f) * 100).toInt()))
                            }
                            is GeoDbState.Ready -> Text(stringResource(R.string.ob_geo_ready))
                            is GeoDbState.Failed -> Text(stringResource(R.string.banner_geo_failed, g.message))
                            GeoDbState.Missing -> OutlinedButton(onClick = env.geoDb::download, Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.action_download))
                            }
                        }
                        if (DeviceSettings.isPrivateDnsActive(ctx)) {
                            Text(stringResource(R.string.banner_private_dns), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (step < last) step++ else onDone() }) {
                Text(stringResource(if (step < last) R.string.action_next else R.string.action_done))
            }
        },
        dismissButton = {
            if (step > 0) TextButton(onClick = { step-- }) { Text(stringResource(R.string.back)) }
        },
        modifier = Modifier.padding(8.dp),
    )
}
