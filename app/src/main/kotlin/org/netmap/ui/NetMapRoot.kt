package org.netmap.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.netmap.AppEnvironment
import org.netmap.R
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.CaptureState
import org.netmap.core.model.LogScope
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind
import org.netmap.core.ui.countryDisplayName
import org.netmap.core.ui.countryFlag
import org.netmap.feature.legend.CountryDetailScreen
import org.netmap.feature.legend.CountryDetailViewModel
import org.netmap.feature.legend.LegendScreen
import org.netmap.feature.legend.LegendViewModel
import org.netmap.feature.legend.ServerDetailScreen
import org.netmap.feature.legend.ServerDetailViewModel
import org.netmap.feature.legend.TimelineScreen
import org.netmap.feature.legend.TimelineViewModel
import org.netmap.feature.logs.EventDetailScreen
import org.netmap.feature.logs.EventDetailViewModel
import org.netmap.feature.logs.LogsScreen
import org.netmap.feature.logs.LogsViewModel
import org.netmap.feature.logs.PlaceLogList
import org.netmap.feature.map.MapScreen
import org.netmap.feature.map.MapViewModel
import org.netmap.ui.RulesScreen
import org.netmap.ui.RulesViewModel
import org.netmap.core.ui.R as UiR

object Routes {
    const val MAP = "map"
    const val LOGS = "logs"
    const val LEGEND = "legend"
    const val TIMELINE = "timeline"
    const val APP_LOG = "log/app/{pkg}?label={label}"
    const val COUNTRY_LOG = "log/country/{cc}"
    const val SERVER_LOG = "log/server/{key}?name={name}"
    const val SERVER_DETAIL = "server/{key}"
    const val COUNTRY_DETAIL = "country/{cc}"
    const val EVENT = "event/{id}"
    const val RULES = "rules"
    const val SETTINGS = "settings"
    const val ABOUT = "about"

    fun appLog(pkg: String, label: String) = "log/app/${Uri.encode(pkg)}?label=${Uri.encode(label)}"
    fun countryLog(cc: String) = "log/country/${Uri.encode(cc)}"
    fun serverLog(key: String, name: String) = "log/server/${Uri.encode(key)}?name=${Uri.encode(name)}"
    fun serverDetail(key: String) = "server/${Uri.encode(key)}"
    fun countryDetail(cc: String) = "country/${Uri.encode(cc)}"
    fun event(id: Long) = "event/$id"
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(Routes.MAP, R.string.tab_map, Icons.Filled.Map),
    Tab(Routes.LOGS, R.string.tab_logs, Icons.AutoMirrored.Filled.List),
    Tab(Routes.TIMELINE, R.string.tab_timeline, Icons.Filled.Timeline),
    Tab(Routes.LEGEND, R.string.tab_legend, Icons.Filled.Public),
    Tab(Routes.RULES, R.string.tab_rules, Icons.Filled.Block),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetMapRoot(env: AppEnvironment, onStartCapture: () -> Unit, onStopCapture: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val topLevel = route == null || TABS.any { it.route == route }
    val state by env.capture.state.collectAsStateWithLifecycle()
    val settings by env.settings.settings.collectAsStateWithLifecycle()
    var onboarding by rememberSaveable { mutableStateOf(!env.settings.current.onboardingDone) }

    // Schnellsperren: Ziele aktiver BLOCK-Regeln; Klick legt sie an oder entfernt sie.
    val rules by env.rules.rules.collectAsStateWithLifecycle(initialValue = emptyList())
    val blockedTargets = remember(rules) {
        val now = System.currentTimeMillis()
        rules
            .filter { it.enabled && it.action == RuleAction.BLOCK && (it.expiresAt.let { e -> e == null || e > now }) }
            .mapTo(HashSet()) { it.target }
    }
    val toggleBlock: (RuleKind, String) -> Unit = { kind, target ->
        env.appScope.launch {
            val now = System.currentTimeMillis()
            val existing = env.rules.rules.first().filter { it.kind == kind && it.target == target }
            if (existing.isEmpty()) {
                env.rules.add(Rule(kind = kind, target = target, action = RuleAction.BLOCK, createdAt = now))
            } else {
                existing.forEach { env.rules.delete(it.id) }
            }
        }
    }

    Scaffold(
        topBar = {
            if (topLevel) {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.app_name))
                            Text(
                                statusText(state),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        CaptureButton(state, onStartCapture, onStopCapture)
                        OverflowMenu(nav)
                    },
                )
            }
        },
        bottomBar = {
            if (topLevel) {
                NavigationBar {
                    TABS.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, null) },
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }
        },
        contentWindowInsets = if (topLevel) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0),
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (topLevel) Banners(env, state, settings, onStartCapture)
            NavHost(nav, startDestination = Routes.MAP, modifier = Modifier.weight(1f)) {
                composable(Routes.MAP) {
                    val vm = viewModel { MapViewModel(env.events, env.filters, env.settings, env.capture) }
                    MapScreen(vm, placeContent = { area ->
                        val lvm = viewModel(key = "area:$area") { LogsViewModel(env.events, env.filters, area) }
                        PlaceLogList(lvm) { id -> nav.navigate(Routes.event(id)) }
                    })
                }
                composable(Routes.LOGS) {
                    val vm = viewModel(key = "logs:all") { LogsViewModel(env.events, env.filters, LogScope.All) }
                    LogsScreen(vm, onOpenEvent = { nav.navigate(Routes.event(it)) })
                }
                composable(Routes.TIMELINE) {
                    val vm = viewModel { TimelineViewModel(env.events, env.filters) }
                    TimelineScreen(vm, onOpenLog = { range ->
                        env.filters.setRange(range)
                        nav.navigate(Routes.LOGS) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    })
                }
                composable(Routes.LEGEND) {
                    val vm = viewModel { LegendViewModel(env.events, env.filters) }
                    LegendScreen(
                        vm,
                        onOpenAppLog = { pkg, label -> nav.navigate(Routes.appLog(pkg, label)) },
                        onOpenCountryLog = { cc -> nav.navigate(Routes.countryLog(cc)) },
                        onOpenServerLog = { key, name -> nav.navigate(Routes.serverLog(key, name)) },
                        onOpenServerDetail = { key -> nav.navigate(Routes.serverDetail(key)) },
                        onOpenCountryDetail = { cc -> nav.navigate(Routes.countryDetail(cc)) },
                        blockedApps = blockedTargets,
                        onToggleAppBlock = { pkg -> toggleBlock(RuleKind.APP, pkg) },
                    )
                }
                composable(Routes.RULES) {
                    val app = LocalContext.current.applicationContext as android.app.Application
                    val vm = viewModel { RulesViewModel(env, app) }
                    RulesScreen(vm)
                }
                composable(
                    Routes.APP_LOG,
                    arguments = listOf(
                        navArgument("pkg") { type = NavType.StringType },
                        navArgument("label") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    val pkg = e.arguments?.getString("pkg").orEmpty()
                    val label = e.arguments?.getString("label").orEmpty().ifEmpty { pkg }
                    val vm = viewModel(key = "logs:app:$pkg") { LogsViewModel(env.events, env.filters, LogScope.App(pkg)) }
                    LogsScreen(vm, onOpenEvent = { nav.navigate(Routes.event(it)) }, title = label, onBack = { nav.popBackStack() })
                }
                composable(Routes.COUNTRY_LOG, arguments = listOf(navArgument("cc") { type = NavType.StringType })) { e ->
                    val cc = e.arguments?.getString("cc").orEmpty()
                    val unknown = stringResource(UiR.string.unknown_country)
                    val vm = viewModel(key = "logs:cc:$cc") { LogsViewModel(env.events, env.filters, LogScope.Country(cc)) }
                    LogsScreen(
                        vm,
                        onOpenEvent = { nav.navigate(Routes.event(it)) },
                        title = countryFlag(cc) + " " + countryDisplayName(cc, null, unknown),
                        onBack = { nav.popBackStack() },
                    )
                }
                composable(
                    Routes.SERVER_LOG,
                    arguments = listOf(
                        navArgument("key") { type = NavType.StringType },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e ->
                    val key = e.arguments?.getString("key").orEmpty()
                    val name = e.arguments?.getString("name").orEmpty().ifEmpty { key }
                    val vm = viewModel(key = "logs:server:$key") { LogsViewModel(env.events, env.filters, LogScope.Server(key)) }
                    LogsScreen(vm, onOpenEvent = { nav.navigate(Routes.event(it)) }, title = name, onBack = { nav.popBackStack() })
                }
                composable(Routes.SERVER_DETAIL, arguments = listOf(navArgument("key") { type = NavType.StringType })) { e ->
                    val key = e.arguments?.getString("key").orEmpty()
                    val vm = viewModel(key = "server:$key") { ServerDetailViewModel(env.events, key) }
                    ServerDetailScreen(
                        vm,
                        onBack = { nav.popBackStack() },
                        onOpenLog = { name -> nav.navigate(Routes.serverLog(key, name)) },
                        blockedTargets = blockedTargets,
                        onToggleBlock = toggleBlock,
                    )
                }
                composable(Routes.COUNTRY_DETAIL, arguments = listOf(navArgument("cc") { type = NavType.StringType })) { e ->
                    val cc = e.arguments?.getString("cc").orEmpty()
                    val vm = viewModel(key = "country:$cc") { CountryDetailViewModel(env.events, env.filters, cc) }
                    CountryDetailScreen(
                        vm,
                        onBack = { nav.popBackStack() },
                        onOpenLog = { nav.navigate(Routes.countryLog(cc)) },
                        blockedTargets = blockedTargets,
                        onToggleBlock = toggleBlock,
                    )
                }
                composable(Routes.EVENT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                    val id = e.arguments?.getLong("id") ?: 0L
                    val vm = viewModel(key = "event:$id") { EventDetailViewModel(env.events, id) }
                    EventDetailScreen(
                        vm,
                        onBack = { nav.popBackStack() },
                        onOpenApp = { pkg, label -> nav.navigate(Routes.appLog(pkg, label)) },
                        onOpenCountry = { cc -> nav.navigate(Routes.countryLog(cc)) },
                        blockedTargets = blockedTargets,
                        onToggleBlock = toggleBlock,
                    )
                }
                composable(Routes.SETTINGS) { SettingsScreen(env, onBack = { nav.popBackStack() }) }
                composable(Routes.ABOUT) { AboutScreen(env, onBack = { nav.popBackStack() }) }
            }
        }
    }

    if (onboarding) {
        OnboardingDialog(env, onDone = {
            env.settings.update { it.copy(onboardingDone = true) }
            onboarding = false
        })
    }
}

@Composable
private fun statusText(state: CaptureState): String = when (state) {
    is CaptureState.Running -> stringResource(
        if (state.mode == CaptureMode.DNS) R.string.status_running_dns else R.string.status_running_full,
    )
    CaptureState.Starting -> stringResource(R.string.status_starting)
    is CaptureState.Failed -> stringResource(R.string.status_failed)
    CaptureState.Revoked -> stringResource(R.string.status_revoked)
    CaptureState.Stopped -> stringResource(R.string.status_stopped)
}

@Composable
private fun CaptureButton(state: CaptureState, onStart: () -> Unit, onStop: () -> Unit) {
    when (state) {
        is CaptureState.Running -> Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Filled.Stop, null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_stop))
        }
        CaptureState.Starting -> CircularProgressIndicator(Modifier.padding(8.dp))
        else -> Button(onClick = onStart) {
            Icon(Icons.Filled.PlayArrow, null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.action_start))
        }
    }
}

@Composable
private fun OverflowMenu(nav: NavHostController) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.settings)) },
            leadingIcon = { Icon(Icons.Filled.Settings, null) },
            onClick = {
                open = false
                nav.navigate(Routes.SETTINGS)
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.about)) },
            leadingIcon = { Icon(Icons.Filled.Info, null) },
            onClick = {
                open = false
                nav.navigate(Routes.ABOUT)
            },
        )
    }
}
