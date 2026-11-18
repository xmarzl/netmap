package org.netmap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.AppEnvironment
import org.netmap.DeviceSettings
import org.netmap.R
import org.netmap.core.data.repo.Settings
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.CaptureState
import org.netmap.geo.GeoDbState

/** Hinweise über der Karte/den Logs: Fehler, fehlende GeoIP-Datenbank, Privates DNS. */
@Composable
fun Banners(env: AppEnvironment, state: CaptureState, settings: Settings, onStart: () -> Unit) {
    val ctx = LocalContext.current
    val geo by env.geoDb.state.collectAsStateWithLifecycle()
    var privateDns by rememberSaveable { mutableStateOf(false) }
    var privateDnsDismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state) { privateDns = DeviceSettings.isPrivateDnsActive(ctx) }

    Column(Modifier.fillMaxWidth()) {
        when (state) {
            is CaptureState.Failed -> Banner(
                text = stringResource(R.string.banner_failed, state.reason),
                action = stringResource(R.string.action_retry),
                onAction = onStart,
                warn = true,
            )
            CaptureState.Revoked -> Banner(
                text = stringResource(R.string.banner_revoked),
                action = stringResource(R.string.action_start),
                onAction = onStart,
                warn = true,
            )
            else -> Unit
        }
        when (val g = geo) {
            GeoDbState.Missing -> Banner(
                text = stringResource(R.string.banner_geo_missing),
                action = stringResource(R.string.action_download),
                onAction = env.geoDb::download,
            )
            is GeoDbState.Downloading -> Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.banner_geo_downloading, ((g.progress ?: 0f) * 100).toInt()))
                    val p = g.progress
                    if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            is GeoDbState.Failed -> Banner(
                text = stringResource(R.string.banner_geo_failed, g.message),
                action = stringResource(R.string.action_retry),
                onAction = env.geoDb::download,
                warn = true,
            )
            is GeoDbState.Ready -> Unit
        }
        if (privateDns && !privateDnsDismissed && settings.captureMode == CaptureMode.DNS) {
            Banner(
                text = stringResource(R.string.banner_private_dns),
                action = stringResource(R.string.action_open_settings),
                onAction = { DeviceSettings.openPrivateDnsSettings(ctx) },
                onDismiss = { privateDnsDismissed = true },
            )
        }
    }
}

@Composable
private fun Banner(
    text: String,
    action: String,
    onAction: () -> Unit,
    warn: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        colors = if (warn) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        } else {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        },
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = if (warn) MaterialTheme.colorScheme.onErrorContainer else Color.Unspecified)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (onDismiss != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_dismiss)) }
                TextButton(onClick = onAction) { Text(action) }
            }
        }
    }
}
