package org.netmap.core.model

/** Zeitraum-Filter. LIVE = gleitende letzte 5 Minuten. */
enum class TimeRange(val millis: Long?) {
    LIVE(5 * 60_000L),
    HOUR(60 * 60_000L),
    DAY(24 * 60 * 60_000L),
    WEEK(7 * 24 * 60 * 60_000L),
    ALL(null);

    fun since(now: Long): Long = millis?.let { now - it } ?: 0L
}

enum class SortOrder { ALPHABETICAL, COUNT, BYTES, LAST_SEEN, SCORE }

data class LatLon(val lat: Double, val lon: Double)

/** Gemeinsamer Filter für Karte, Logs und Legende. Leere Mengen = alles. */
data class EventFilter(
    val apps: Set<String> = emptySet(),
    val countries: Set<String> = emptySet(),
    val purposes: Set<Purpose> = emptySet(),
    /** Zielnamen (TLS-SNI, sonst DNS-Name), sonst Ziel-IP – siehe ServerStat.serverKey. */
    val servers: Set<String> = emptySet(),
    val range: TimeRange = TimeRange.ALL,
    val query: String = "",
    /** Nur Verkehr bei gesperrtem Handy (screenOn = false). */
    val screenOff: Boolean = false,
    /** Nur Hintergrundverkehr (appForeground = false). */
    val backgroundOnly: Boolean = false,
) {
    val isActive: Boolean
        get() = apps.isNotEmpty() || countries.isNotEmpty() || purposes.isNotEmpty() ||
            servers.isNotEmpty() || range != TimeRange.ALL || query.isNotBlank() ||
            screenOff || backgroundOnly

    val activeCount: Int
        get() = apps.size + countries.size + purposes.size + servers.size +
            (if (range != TimeRange.ALL) 1 else 0) + (if (query.isNotBlank()) 1 else 0) +
            (if (screenOff) 1 else 0) + (if (backgroundOnly) 1 else 0)
}

/** Einschränkung eines Logs auf eine App, ein Land, einen Server oder einen Ort (zusätzlich zum globalen Filter). */
sealed interface LogScope {
    data object All : LogScope
    data class App(val packageName: String) : LogScope
    data class Country(val countryCode: String) : LogScope
    /** Zielname/Ziel-IP eines Servers (siehe ServerStat.serverKey). */
    data class Server(val key: String) : LogScope
    /** Rechteck aus Koordinaten: ein Ort (min = max) oder ein Cluster mehrerer Orte. */
    data class Area(val minLat: Double, val maxLat: Double, val minLon: Double, val maxLon: Double) : LogScope {
        companion object {
            fun of(points: List<Place>): Area = Area(
                points.minOf { it.lat }, points.maxOf { it.lat }, points.minOf { it.lon }, points.maxOf { it.lon },
            )
        }
    }
}

const val UNKNOWN_COUNTRY = "??"
