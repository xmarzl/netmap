package org.netmap.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.netmap.NetMapApplication
import org.netmap.R
import java.util.Calendar

/**
 * Schnellkachel (Quick Settings): Start/Stopp der Erfassung wie im Widget.
 * Untertitel: „N Verbindungen heute“ (Android 10+).
 */
class NetMapTileService : TileService() {
    private val env get() = (application as NetMapApplication).env
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch { refresh() }
        s.launch {
            env.capture.state.collect { refresh() }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (env.capture.state.value.isRunning) {
            env.capture.stop()
            return
        }
        // Ohne VPN-Zustimmung kann die Kachel den Dialog nicht zeigen: App öffnen
        val consent = env.capture.consentIntent()
        if (consent == null) {
            env.capture.start()
        } else {
            // Ohne Zustimmung: App öffnen, der Nutzer bestätigt dort
            applicationContext.packageManager.getLaunchIntentForPackage(packageName)?.let {
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                val pi = android.app.PendingIntent.getActivity(
                    this, 0, it,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(it)
                }
            }
        }
    }

    private suspend fun refresh() {
        val tile = qsTile ?: return
        val running = env.capture.state.value.isRunning
        val count = runCatching { env.events.todaySummary(dayStart()).count }.getOrDefault(0)
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = resources.getQuantityString(R.plurals.widget_today, count, count)
        }
        tile.updateTile()
    }

    private fun dayStart(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
