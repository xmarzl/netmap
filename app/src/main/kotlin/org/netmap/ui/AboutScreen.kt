package org.netmap.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.netmap.AppEnvironment
import org.netmap.R

private data class Credit(val name: String, val license: String, val url: String)

private val CREDITS = listOf(
    Credit("DB-IP IP to City Lite", "CC BY 4.0", "https://db-ip.com"),
    Credit("OpenStreetMap (Kartendaten)", "ODbL 1.0 · © OpenStreetMap contributors", "https://www.openstreetmap.org/copyright"),
    Credit("osmdroid", "Apache License 2.0", "https://github.com/osmdroid/osmdroid"),
    Credit("MaxMind DB Reader", "Apache License 2.0", "https://github.com/maxmind/MaxMind-DB-Reader-java"),
    Credit("AndroidX, Jetpack Compose, Room, Paging, Navigation", "Apache License 2.0", "https://developer.android.com/jetpack/androidx"),
    Credit("Kotlin, kotlinx.coroutines", "Apache License 2.0", "https://kotlinlang.org"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(env: AppEnvironment, onBack: () -> Unit) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.app_name) + " " + env.versionName, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
            Text(stringResource(R.string.about_privacy_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.about_privacy), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(stringResource(R.string.about_license), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.about_sources_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            CREDITS.forEach { c ->
                Column(Modifier.fillMaxWidth().clickable { open(c.url) }.padding(vertical = 8.dp)) {
                    Text(c.name, style = MaterialTheme.typography.bodyLarge)
                    Text(c.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
            Text(stringResource(R.string.about_dbip_attribution), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
