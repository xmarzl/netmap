package org.netmap.feature.logs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import org.netmap.core.ui.ActiveFilterBar
import org.netmap.core.ui.ScreenFilterChips

/**
 * Log-Ansicht. Ohne [title] = Gesamtlog im Tab (Kopfzeile kommt von :app),
 * mit [title] = eigener Bildschirm für App, Land oder Ort mit Zurück-Pfeil.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    vm: LogsViewModel,
    onOpenEvent: (Long) -> Unit,
    title: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val items = vm.paged.collectAsLazyPagingItems()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val export by vm.export.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    val shareTitle = stringResource(R.string.export_share_title)
    val failedText = stringResource(R.string.export_failed)

    LaunchedEffect(export) {
        when (val s = export) {
            is ExportState.Done -> {
                Exporter.share(ctx, s.uri, s.format, shareTitle)
                vm.exportHandled()
            }
            is ExportState.Failed -> {
                snackbar.showSnackbar("$failedText: ${s.message}")
                vm.exportHandled()
            }
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            if (title != null) {
                TopAppBar(
                    title = { Text(title, maxLines = 1) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // Im Tab liefert der äußere Scaffold von :app die Abstände zu den Systemleisten
        contentWindowInsets = if (title == null) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = filter.query,
                    onValueChange = vm::setQuery,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (filter.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Filled.Clear, stringResource(R.string.search_clear)) }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
                Box {
                    IconButton(onClick = { menu = true }, enabled = export !is ExportState.Running) {
                        if (export is ExportState.Running) CircularProgressIndicator(Modifier.padding(12.dp))
                        else Icon(Icons.Filled.Share, stringResource(R.string.export))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.export_csv)) }, onClick = {
                            menu = false
                            vm.startExport(ctx, ExportFormat.CSV)
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.export_json)) }, onClick = {
                            menu = false
                            vm.startExport(ctx, ExportFormat.JSON)
                        })
                    }
                }
            }
            ActiveFilterBar(filter, vm::resetFilter)
            ScreenFilterChips(filter, vm::setScreenOff, vm::setBackgroundOnly, Modifier.padding(start = 12.dp, top = 4.dp))
            LogList(items, onOpen = { onOpenEvent(it.id) })
        }
    }
}

/** Nur die Liste (für das Bottom-Sheet der Karte). */
@Composable
fun PlaceLogList(vm: LogsViewModel, onOpenEvent: (Long) -> Unit) {
    val items = vm.paged.collectAsLazyPagingItems()
    LogList(items, onOpen = { onOpenEvent(it.id) })
}
