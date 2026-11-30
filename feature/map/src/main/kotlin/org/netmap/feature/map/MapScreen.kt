package org.netmap.feature.map

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.netmap.core.model.LogScope
import org.netmap.core.model.Place
import org.netmap.core.ui.ActiveFilterBar
import org.netmap.core.ui.AppDot
import org.netmap.core.ui.ScreenFilterChips
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.core.ui.formatBytes
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.netmap.core.ui.R as UiR

/**
 * Weltkarte mit allen Orten. Tippen auf einen Punkt öffnet ein Bottom-Sheet;
 * dessen Inhalt (Log dieses Ortes) liefert :app über [placeContent], damit :feature:map
 * nicht von :feature:logs abhängt.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    vm: MapViewModel,
    placeContent: @Composable (LogScope.Area) -> Unit,
    modifier: Modifier = Modifier,
) {
    val places by vm.places.collectAsStateWithLifecycle()
    val options by vm.options.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<List<Place>?>(null) }
    // Anzeige-Modus der Karte (lokal, kein App-Setting): Heatmap und Farbe App | Zweck.
    var heatmap by rememberSaveable { mutableStateOf(false) }
    var colorByPurpose by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val dark = isSystemInDarkTheme()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val overlay = remember { PlacesOverlay(density) { selected = it } }
    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 2.0
            maxZoomLevel = 18.0
            isHorizontalMapRepetitionEnabled = true
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            controller.setZoom(vm.zoom)
            controller.setCenter(GeoPoint(vm.centerLat, vm.centerLon))
            overlays.add(overlay)
            overlays.add(CopyrightOverlay(ctx))
        }
    }

    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) DARK_TILES else null)
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            vm.centerLat = mapView.mapCenter.latitude
            vm.centerLon = mapView.mapCenter.longitude
            vm.zoom = mapView.zoomLevelDouble
            mapView.onPause()
            mapView.onDetach()
        }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { map ->
                overlay.sizeByBytes = options.sizeByBytes
                overlay.showLines = options.showLines
                overlay.heatmap = heatmap
                overlay.colorByPurpose = colorByPurpose
                overlay.origin = if (options.originLat != null && options.originLon != null) {
                    GeoPoint(options.originLat!!, options.originLon!!)
                } else null
                overlay.setPlaces(places)
                map.invalidate()
            },
        )

        Column(Modifier.align(Alignment.TopStart).padding(top = 8.dp)) {
            ActiveFilterBar(filter, vm::resetFilter)
            ScreenFilterChips(filter, vm::setScreenOff, vm::setBackgroundOnly, Modifier.padding(start = 8.dp, top = 4.dp))
            Row(
                Modifier.padding(start = 8.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = !colorByPurpose,
                    onClick = { colorByPurpose = false },
                    label = { Text(stringResource(R.string.map_color_app)) },
                )
                FilterChip(
                    selected = colorByPurpose,
                    onClick = { colorByPurpose = true },
                    label = { Text(stringResource(R.string.map_color_purpose)) },
                )
                FilterChip(
                    selected = heatmap,
                    onClick = { heatmap = !heatmap },
                    label = { Text(stringResource(R.string.map_heatmap)) },
                )
            }
        }

        if (places.isEmpty()) {
            Card(Modifier.align(Alignment.Center).padding(32.dp)) {
                Text(
                    stringResource(if (filter.isActive) R.string.map_empty_filtered else R.string.map_empty),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            SmallFloatingActionButton(onClick = vm::toggleLines) {
                Icon(
                    Icons.Filled.Timeline,
                    stringResource(R.string.map_toggle_lines),
                    tint = if (options.showLines) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SmallFloatingActionButton(onClick = vm::toggleSizeMode) {
                Icon(
                    if (options.sizeByBytes) Icons.Filled.DataUsage else Icons.Filled.Numbers,
                    stringResource(if (options.sizeByBytes) R.string.map_size_bytes else R.string.map_size_count),
                )
            }
        }

        Text(
            stringResource(R.string.dbip_attribution),
            Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 24.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (dark) Color(0xCCFFFFFF) else Color(0xCC000000),
        )
    }

    selected?.let { members ->
        ModalBottomSheet(
            onDismissRequest = { selected = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            PlaceHeader(members)
            Box(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 600.dp)) { placeContent(LogScope.Area.of(members)) }
        }
    }
}

/**
 * Dunkle Karte: Helligkeit umkehren, Farbton grob behalten (Invertieren + Farbdrehung um 180°),
 * dann abdunkeln. Wasser bleibt bläulich, Land dunkelgrau.
 */
private val DARK_TILES = android.graphics.ColorMatrixColorFilter(
    android.graphics.ColorMatrix().apply {
        val invert = android.graphics.ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        // Farbdrehung um 180° (Näherung über Luminanz-Gewichte)
        val hue = android.graphics.ColorMatrix(
            floatArrayOf(
                -0.574f, 1.430f, 0.144f, 0f, 0f,
                0.426f, 0.430f, 0.144f, 0f, 0f,
                0.426f, 1.430f, -0.856f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val dim = android.graphics.ColorMatrix().apply { setScale(0.75f, 0.78f, 0.85f, 1f) }
        set(invert)
        postConcat(hue)
        postConcat(dim)
    },
)

@Composable
private fun PlaceHeader(members: List<Place>) {
    val unknown = stringResource(UiR.string.unknown_country)
    val p = members.maxBy { it.count }
    val count = members.sumOf { it.count }
    val bytes = members.sumOf { it.bytes }
    val apps = members.maxOf { it.apps }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(countryFlag(p.countryCode), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(8.dp))
            Column {
                val cities = members.mapNotNull { it.city?.substringBefore(" (") }.distinct()
                val title = if (members.size == 1 || cities.size <= 1) {
                    listOfNotNull(cities.firstOrNull(), countryDisplayName(p.countryCode, p.countryName, unknown)).joinToString(", ")
                } else {
                    cities.take(3).joinToString(", ") + if (cities.size > 3) " …" else ""
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppDot(p.topPackage)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        pluralStringResource(UiR.plurals.connections, count, count) +
                            (if (members.size > 1) " · " + pluralStringResource(R.plurals.place_count, members.size, members.size) else "") +
                            " · " + pluralStringResource(R.plurals.place_apps, apps, apps) +
                            (if (bytes > 0) " · " + formatBytes(bytes) else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
