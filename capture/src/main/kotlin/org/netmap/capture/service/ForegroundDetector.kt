package org.netmap.capture.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.app.AppOpsManager
import android.os.Process

/**
 * Fragt, welche App gerade im Vordergrund ist (UsageStatsManager).
 * Das Ergebnis der letzten Abfrage wird mindestens eine Sekunde zwischengespeichert,
 * damit Regel-Prüfung und Aufzeichnung sich die Abfrage teilen.
 * Liefert null, wenn die Berechtigung PACKAGE_USAGE_STATS fehlt (unbekannt).
 */
class ForegroundDetector(private val context: Context) {

    private val lock = Any()
    private var map: Map<String, Boolean> = emptyMap()
    private var queriedAt = 0L

    /** App im Vordergrund? null = unbekannt. */
    fun foregroundOf(packageName: String, now: Long): Boolean? {
        val usm = usageStats() ?: return null
        synchronized(lock) {
            if (now - queriedAt >= QUERY_MS) {
                map = queryForeground(usm, now)
                queriedAt = now
            }
            return map[packageName]
        }
    }

    private fun queryForeground(usm: UsageStatsManager, now: Long): Map<String, Boolean> {
        val result = HashMap<String, Boolean>()
        val events = runCatching { usm.queryEvents(now - WINDOW_MS, now) }.getOrNull() ?: return result
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> result[e.packageName] = true
                UsageEvents.Event.ACTIVITY_PAUSED -> result[e.packageName] = false
            }
        }
        return result
    }

    private fun usageStats(): UsageStatsManager? {
        if (!hasUsageAccess()) return null
        return context.getSystemService(UsageStatsManager::class.java)
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private companion object {
        const val QUERY_MS = 1000L
        const val WINDOW_MS = 15_000L
    }
}
