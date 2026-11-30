package org.netmap.capture.service

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.model.AppInfo
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import org.netmap.core.model.RuleKind

/**
 * „Bei neuen Verbindungen fragen“: Ein Paar (App-Paket, Ziel) ist neu, wenn es in den
 * bestehenden Ereignissen der letzten 90 Tage nicht vorkommt. Die bekannten Paare werden
 * beim ersten Aufruf aus der Datenbank geladen und danach nur im Speicher gehalten.
 * Höchstens eine Einzel-Benachrichtigung alle 5 s, der Rest läuft in eine Sammelmeldung.
 */
class NewConnectionNotifier(
    private val context: Context,
    private val repo: EventRepository,
) {
    private val seen = HashSet<String>()
    @Volatile private var seeded = false
    private var lastNotifyAt = 0L
    private var batched = 0

    /** Meldet die Verbindung, wenn App + Ziel noch nie gesehen wurden. */
    fun onNewConnection(app: AppInfo, ip: String, domain: String?, blocked: Boolean) {
        ensureSeeded()
        val target = domain?.takeIf { it.isNotBlank() } ?: ip
        if (target.isBlank()) return
        synchronized(seen) { if (!seen.add(app.packageName + "|" + target)) return }
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (lastNotifyAt > 0 && now - lastNotifyAt < THROTTLE_MS) {
                batched++
                CaptureNotifications.newConnectionSummary(context, batched)
            } else {
                lastNotifyAt = now
                batched = 0
                val kind = if (domain != null) RuleKind.DOMAIN else RuleKind.IP
                CaptureNotifications.newConnection(context, app, target, kind, blocked)
            }
        }
    }

    /** Lädt einmalig die Paare aus den Ereignissen der letzten 90 Tage (blockiert kurz). */
    private fun ensureSeeded() {
        if (seeded) return
        synchronized(this) {
            if (seeded) return
            val pairs = HashSet<String>()
            runCatching {
                val now = System.currentTimeMillis()
                val since = now - WINDOW_MS
                runBlocking {
                    repo.export(EventFilter(), LogScope.All, now) { events ->
                        for (e in events) if (e.timestamp >= since) {
                            val t = e.domain?.takeIf { it.isNotBlank() } ?: e.ip
                            if (t.isNotBlank()) pairs += e.packageName + "|" + t
                        }
                    }
                }
            }
            synchronized(seen) { seen.addAll(pairs) }
            seeded = true
        }
    }

    private companion object {
        const val WINDOW_MS = 90L * 86_400_000L
        const val THROTTLE_MS = 5_000L
    }
}
