package org.netmap.capture.service

import android.content.Context
import kotlinx.coroutines.flow.first
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.SettingsRepository
import org.netmap.core.data.repo.EventRepository
import java.util.Calendar
import java.util.TimeZone

/**
 * Mobilfunk-Limit-Warnung (80 % und 100 % des Monatslimits, je Monat und Schwelle nur einmal)
 * und Wochenbericht (Montag ab 9 Uhr, einmal pro Woche). Ohne WorkManager:
 * der Dienst prüft bei Aufzeichnung, die App beim Öffnen.
 */
object UsageReports {

    private const val MB = 1024L * 1024L

    /** Monat als fortlaufende Zahl (Monate seit 1970, lokale Zeitzone). */
    private fun monthIndex(now: Long): Int {
        val c = Calendar.getInstance(TimeZone.getDefault())
        c.timeInMillis = now
        return (c.get(Calendar.YEAR) - 1970) * 12 + c.get(Calendar.MONTH)
    }

    /** Monatserster 0 Uhr, lokale Zeitzone. */
    fun monthStart(now: Long): Long {
        val c = Calendar.getInstance(TimeZone.getDefault())
        c.timeInMillis = now
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /**
     * Letzter Meldetermin: Montag dieser Woche, 9 Uhr. War der schon vorbei und seitdem
     * noch kein Bericht dieser Woche, ist er fällig (beim ersten Dienstlauf oder App-Start danach).
     */
    fun dueSinceForWeeklyReport(now: Long): Long {
        val c = Calendar.getInstance(TimeZone.getDefault())
        c.timeInMillis = now
        c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        c.set(Calendar.HOUR_OF_DAY, 9)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis > now) c.add(Calendar.WEEK_OF_YEAR, -1)
        return c.timeInMillis
    }

    /** Prüft das Mobilfunk-Limit und meldet 80 % / 100 % einmal je Monat und Schwelle. */
    suspend fun checkMobileLimit(ctx: Context, events: EventRepository, settings: SettingsRepository) {
        val s = settings.current
        if (!s.mobileLimitWarning || s.mobileLimitMb <= 0) return
        val now = System.currentTimeMillis()
        val usedMb = ((events.mobileBytesSince(monthStart(now)) + MB - 1) / MB).toInt()
        val limit = s.mobileLimitMb
        val month = monthIndex(now)
        if (usedMb * 100 >= limit * 80 && s.mobileLimit80Month != month) {
            settings.update { it.copy(mobileLimit80Month = month) }
            CaptureNotifications.mobileLimit(ctx, CaptureNotifications.ID_MOBILE_LIMIT_80, 80, usedMb, limit)
        }
        if (usedMb >= limit && s.mobileLimit100Month != month) {
            settings.update { it.copy(mobileLimit100Month = month) }
            CaptureNotifications.mobileLimit(ctx, CaptureNotifications.ID_MOBILE_LIMIT_100, 100, usedMb, limit)
        }
    }

    /**
     * Wochenbericht, falls eingeschaltet und fällig (Montag 9 Uhr vorbei, diesen Monat
     * diese Woche noch keiner). Berichtszeitraum: Montag 9 Uhr des letzten Berichts bzw. der Woche.
     */
    suspend fun maybeWeeklyReport(ctx: Context, events: EventRepository, settings: SettingsRepository) {
        val s = settings.current
        if (!s.weeklyReport) return
        val now = System.currentTimeMillis()
        val due = dueSinceForWeeklyReport(now)
        if (s.lastWeeklyReportAt >= due) return
        val since = if (s.lastWeeklyReportAt > 0) s.lastWeeklyReportAt else due
        val connections = runCatching { events.observeCountSince(since).first() }.getOrDefault(0)
        val count = runCatching { events.trackerCountSince(since) }.getOrNull() ?: 0
        val newServers = runCatching { events.newServerCountSince(since) }.getOrNull() ?: 0
        val mobileBytes = runCatching { events.mobileBytesSince(since) }.getOrNull() ?: 0L
        val mobileMb = ((mobileBytes + MB - 1) / MB).toInt()
        CaptureNotifications.weeklyReport(ctx, connections ?: 0, newServers, count, mobileMb)
        settings.update { it.copy(lastWeeklyReportAt = now) }
    }
}
