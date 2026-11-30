package org.netmap

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.netmap.capture.service.CaptureControllerImpl
import org.netmap.capture.service.PackageAppDirectory
import org.netmap.core.data.NetMapEnvironment
import org.netmap.core.data.NetMapEnvironmentHolder
import org.netmap.core.data.db.NetMapDatabase
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.data.repo.PrefsSettingsRepository
import org.netmap.core.data.repo.RoomEventRepository
import org.netmap.geo.GeoDbManager
import org.netmap.geo.GeoDbState
import org.netmap.geo.PublicIpLocator
import org.netmap.widget.WidgetUpdater
import org.osmdroid.config.Configuration
import java.io.File

/** Manuelle Dependency Injection: genau eine Instanz pro Prozess. */
class AppEnvironment(app: Application) : NetMapEnvironment {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val versionName: String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"

    private val db = NetMapDatabase.create(app)
    override val events = RoomEventRepository(db)
    override val rules = org.netmap.core.data.repo.RuleRepository(db.rules())
    override val settings = PrefsSettingsRepository(app)
    override val filters = FilterRepository()
    override val apps = PackageAppDirectory(app)
    val geoDb = GeoDbManager(app, appScope, userAgent = "NetMap/$versionName (Android; F-Droid)")
    override val geo = geoDb
    override val capture = CaptureControllerImpl(app)
    override val purposes: org.netmap.core.model.PurposeClassifier = runCatching {
        org.netmap.core.model.PurposeClassifier.fromTsv(
            app.assets.open("purposes.tsv").bufferedReader().use { it.readText() },
        )
    }.getOrDefault(org.netmap.core.model.PurposeClassifier.EMPTY)

    /** Ermittelt die eigene grobe Position über die öffentliche IP (nur wenn eingeschaltet). */
    fun refreshOwnLocation() {
        if (!settings.current.ownLocationFromIp) return
        appScope.launch {
            withTimeoutOrNull(120_000) { geoDb.state.first { it is GeoDbState.Ready } } ?: return@launch
            val ip = PublicIpLocator.lookup() ?: return@launch
            val g = geo.resolve(ip) ?: return@launch
            if (g.lat != null && g.lon != null) settings.update { it.copy(ownLat = g.lat, ownLon = g.lon) }
        }
    }
}

class NetMapApplication : Application(), NetMapEnvironmentHolder {
    lateinit var env: AppEnvironment
        private set

    override val environment: NetMapEnvironment get() = env

    override fun onCreate() {
        super.onCreate()
        env = AppEnvironment(this)
        configureMap()
        startBackgroundWork()
    }

    private fun configureMap() {
        Configuration.getInstance().apply {
            // OSM verlangt einen aussagekräftigen User-Agent
            userAgentValue = "NetMap/${env.versionName} ($packageName)"
            osmdroidBasePath = File(filesDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid-tiles")
            tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 250L * 1024 * 1024
            isDebugMode = false
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun startBackgroundWork() {
        val s = env.settings
        env.appScope.launch {
            val days = s.current.retentionDays
            if (days > 0) runCatching { env.events.deleteOlderThan(System.currentTimeMillis() - days * 86_400_000L) }
        }
        env.appScope.launch {
            delay(3_000)
            // Prozess wurde hart beendet (z. B. Zwangsstopp): offene Flüsse als beendet markieren.
            // Läuft die Aufzeichnung, erledigt das ihr Recorder vor dem ersten Eintrag.
            if (!env.capture.state.value.isRunning) runCatching { env.events.closeDanglingFlows() }
            delay(2_000)
            if (s.current.geoAutoUpdate) env.geoDb.updateIfDue()
        }
        env.appScope.launch {
            // Alte Zeilen ohne Zweck einmal im Hintergrund nachtragen.
            delay(5_000)
            runCatching { env.events.backfillPurposes(env.purposes) }
        }
        env.refreshOwnLocation()
        // Widget: bei jedem Zustandswechsel und jede Minute während der Aufzeichnung
        env.appScope.launch {
            env.capture.state.map { it.isRunning }.distinctUntilChanged().flatMapLatest { running ->
                if (!running) flow { emit(Unit) } else flow {
                    while (true) {
                        emit(Unit)
                        delay(60_000)
                    }
                }
            }.collect { WidgetUpdater.push(this@NetMapApplication) }
        }
    }
}
