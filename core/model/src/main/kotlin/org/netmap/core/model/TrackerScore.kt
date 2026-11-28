package org.netmap.core.model

import kotlin.math.roundToInt

/**
 * Tracker-Bewertung einer App, 0 bis 100. Reines Kotlin, kein Android, damit die Formel direkt testbar ist.
 *
 * Formel (dokumentiert, in Tests abzusichern):
 * `score = 100 × (0,5 × Anteil der Verbindungen + 0,5 × Anteil der Bytes)`
 * wobei „Anteil“ = Menge der Verbindungen bzw. Bytes mit Zweck [TRACKING_PURPOSES]
 * (Werbung, Tracker, Analyse) geteilt durch die Gesamtmenge. Gerundet, begrenzt auf 0…100.
 * Fehlt eine der beiden Grundmengen (0), zählt nur die vorhandene.
 *
 * Ampel: 0–24 grün, 25–49 gelb, ab 50 rot.
 */
object TrackerScore {

    val TRACKING_PURPOSES: Set<Purpose> = setOf(Purpose.ADVERTISING, Purpose.TRACKER, Purpose.ANALYTICS)

    fun isTracking(purpose: Purpose?): Boolean = purpose != null && purpose in TRACKING_PURPOSES

    fun score(count: Int, bytes: Long, trackingCount: Int, trackingBytes: Long): Int {
        val safeTrackingCount = trackingCount.coerceAtMost(count)
        val safeTrackingBytes = trackingBytes.coerceAtMost(bytes)
        val hasCount = count > 0
        val hasBytes = bytes > 0
        if (!hasCount && !hasBytes) return 0
        val byCount = if (hasCount) safeTrackingCount.toDouble() / count else 0.0
        val byBytes = if (hasBytes) safeTrackingBytes.toDouble() / bytes else 0.0
        val share = when {
            hasCount && hasBytes -> 0.5 * byCount + 0.5 * byBytes
            hasBytes -> byBytes
            else -> byCount
        }
        return (100 * share).roundToInt().coerceIn(0, 100)
    }

    /** Bewertung aus den Zweck-Zeilen einer App (Gruppierung nach Zweck übernimmt die Datenbank). */
    fun of(purposeStats: List<PurposeStat>): Int {
        val count = purposeStats.sumOf { it.count }
        val bytes = purposeStats.sumOf { it.bytes }
        val tracking = purposeStats.filter { isTracking(it.purpose) }
        return score(count, bytes, tracking.sumOf { it.count }, tracking.sumOf { it.bytes })
    }

    enum class Level { GREEN, YELLOW, RED }

    fun level(score: Int): Level = when {
        score >= 50 -> Level.RED
        score >= 25 -> Level.YELLOW
        else -> Level.GREEN
    }
}
