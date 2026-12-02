package org.netmap.core.model

/** Ein Ort auf der Karte, aufgeteilt nach App. */
data class PlaceAppStat(
    val lat: Double,
    val lon: Double,
    val city: String?,
    val countryCode: String?,
    val countryName: String?,
    val packageName: String,
    val appLabel: String,
    val count: Int,
    val bytes: Long,
    val lastSeen: Long,
    /** Häufigster Zweck an diesem Ort (alle Apps), siehe [Place.topPurpose]. */
    val topPurpose: Purpose? = null,
)

/** Ein Ort mit allen Apps zusammengefasst. */
data class Place(
    val lat: Double,
    val lon: Double,
    val city: String?,
    val countryCode: String?,
    val countryName: String?,
    val count: Int,
    val bytes: Long,
    val lastSeen: Long,
    /** App mit den meisten Einträgen an diesem Ort (bestimmt die Farbe). */
    val topPackage: String,
    val apps: Int,
    /** Häufigster Zweck an diesem Ort (nach Anzahl der Einträge), null = unbekannt. */
    val topPurpose: Purpose? = null,
)

data class AppStat(
    val packageName: String,
    val appLabel: String,
    val count: Int,
    val bytes: Long,
    /** Bytes von der App zum Server (hoch). */
    val bytesOut: Long = 0,
    /** Bytes vom Server zur App (runter). */
    val bytesIn: Long = 0,
    /** Zeitstempel des letzten Ereignisses. */
    val lastSeen: Long = 0,
)

data class CountryStat(
    val countryCode: String,
    val countryName: String?,
    val count: Int,
    val bytes: Long,
    val bytesOut: Long = 0,
    val bytesIn: Long = 0,
    val lastSeen: Long = 0,
)

/**
 * Ein Ziel-Server über alle Ereignisse hinweg. serverKey = Zielname (TLS-SNI, sonst DNS-Name), sonst Ziel-IP.
 * `name` ist null, wenn nur die IP bekannt ist; `ips` ist eine kommagetrennte Liste (GROUP_CONCAT).
 */
data class ServerStat(
    val serverKey: String,
    val name: String?,
    val ips: String?,
    val countryCode: String?,
    val countryName: String?,
    val city: String?,
    val count: Int,
    val bytesOut: Long,
    val bytesIn: Long,
    val firstSeen: Long,
    val lastSeen: Long,
    val purpose: Purpose?,
) {
    /** Anzeigename: Zielname, sonst Ziel-IP. */
    val displayName: String get() = name ?: serverKey
    val totalBytes: Long get() = bytesOut + bytesIn
    val ipList: List<String> get() = ips?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
}

/** Verbindungsarten eines Servers mit Zähler (Server-Detailseite). */
data class ServerKindStat(val kind: ConnectionKind?, val count: Int)

/** Apps, die mit einem Server sprechen, mit Zähler (Server-Detailseite). */
data class ServerAppStat(val packageName: String, val appLabel: String, val count: Int, val bytes: Long)

/** Zweck-Zeilen je App, Grundlage der Tracker-Bewertung. */
data class AppPurposeStat(val packageName: String, val purpose: Purpose?, val count: Int, val bytes: Long)

/** Zweck-Zeilen einer einzelnen App. */
data class PurposeStat(val purpose: Purpose?, val count: Int, val bytes: Long)

/** App-Eintrag in der Legende mit automatischer Tracker-Bewertung (0…100). */
data class ScoredApp(val app: AppStat, val trackerScore: Int)

data class TodaySummary(
    val count: Int,
    val topCountries: List<CountryStat>,
)

/** Ein Zeitabschnitt der Zeitleiste. Bucket-Größe wählt der Aufrufer (5 Min, 1 Stunde, 1 Tag). */
data class TimelineBucket(
    /** Beginn des Abschnitts in ms seit 1970. */
    val start: Long,
    val count: Int,
    val bytes: Long,
    /** Einträge bei gesperrtem Handy (screenOn = false). */
    val screenOffCount: Int,
    /** Einträge im Hintergrund (appForeground = false). */
    val backgroundCount: Int,
)

/** Art einer Zeile im Wochenvergleich. */
enum class CompareKind { APP, SERVER, COUNTRY }

/** Eine Zeile des Wochenvergleichs: „letzte 7 Tage“ gegen „die 7 Tage davor“. */
data class CompareRow(
    val kind: CompareKind,
    /** packageName, Server-Schlüssel (siehe ServerStat.serverKey) oder Ländercode. */
    val key: String,
    val label: String,
    val countThis: Int,
    val countPrev: Int,
    val bytesThis: Long,
    val bytesPrev: Long,
)

/** Hintergrundverkehr einer App: Anzahl und Bytes im Hintergrund und gesamt. */
data class BackgroundStat(
    val packageName: String,
    val appLabel: String,
    val count: Int,
    val bytes: Long,
    /** Einträge mit appForeground = false. */
    val backgroundCount: Int,
    /** Bytes der Einträge mit appForeground = false. */
    val backgroundBytes: Long,
)

/** Mobilfunk-Verbrauch einer App: Bytes und Anzahl der Verbindungen mit mobile = 1. */
data class MobileUsage(
    val packageName: String,
    val appLabel: String,
    val bytes: Long,
    val count: Int,
)

/** Fasst Orte (pro App) zu Orten (alle Apps) zusammen. */
fun List<PlaceAppStat>.toPlaces(): List<Place> =
    groupBy { it.lat to it.lon }.map { (_, rows) ->
        val top = rows.maxBy { it.count }
        Place(
            lat = top.lat,
            lon = top.lon,
            city = rows.firstNotNullOfOrNull { it.city },
            countryCode = rows.firstNotNullOfOrNull { it.countryCode },
            countryName = rows.firstNotNullOfOrNull { it.countryName },
            count = rows.sumOf { it.count },
            bytes = rows.sumOf { it.bytes },
            lastSeen = rows.maxOf { it.lastSeen },
            topPackage = top.packageName,
            apps = rows.size,
            topPurpose = rows.firstNotNullOfOrNull { it.topPurpose },
        )
    }

@JvmName("sortedAppsBy")
fun List<AppStat>.sortedBy(order: SortOrder): List<AppStat> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { it.appLabel.lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.count }
    SortOrder.BYTES -> sortedByDescending { it.bytes }
    SortOrder.LAST_SEEN -> sortedByDescending { it.lastSeen }
    SortOrder.SCORE -> sortedByDescending { it.count }
}

@JvmName("sortedCountriesBy")
fun List<CountryStat>.sortedBy(order: SortOrder, nameOf: (CountryStat) -> String): List<CountryStat> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { nameOf(it).lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.count }
    SortOrder.BYTES -> sortedByDescending { it.bytes }
    SortOrder.LAST_SEEN -> sortedByDescending { it.lastSeen }
    SortOrder.SCORE -> sortedByDescending { it.count }
}

@JvmName("sortedServersBy")
fun List<ServerStat>.sortedBy(order: SortOrder): List<ServerStat> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { it.displayName.lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.count }
    SortOrder.BYTES -> sortedByDescending { it.totalBytes }
    SortOrder.LAST_SEEN -> sortedByDescending { it.lastSeen }
    SortOrder.SCORE -> sortedByDescending { it.count }
}

@JvmName("sortedScoredAppsBy")
fun List<ScoredApp>.sortedBy(order: SortOrder): List<ScoredApp> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { it.app.appLabel.lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.app.count }
    SortOrder.BYTES -> sortedByDescending { it.app.bytes }
    SortOrder.LAST_SEEN -> sortedByDescending { it.app.lastSeen }
    SortOrder.SCORE -> sortedByDescending { it.trackerScore }
}

/**
 * Ergänzt leere Zeitabschnitte, damit die Zeitleiste die ganze Zeitspanne zeigt.
 * Die Datenbank liefert nur Abschnitte mit Einträgen; ohne Ergänzung füllt ein einzelner Abschnitt die ganze Breite.
 * Abschnitte sind an der Epoche ausgerichtet (wie die Abfrage: `(timestamp / bucket) * bucket`).
 */
fun List<TimelineBucket>.filledTo(bucketMillis: Long, spanMillis: Long, now: Long): List<TimelineBucket> {
    if (bucketMillis <= 0 || spanMillis <= 0) return this
    val first = Math.floorDiv(now - spanMillis, bucketMillis) * bucketMillis
    val last = Math.floorDiv(now, bucketMillis) * bucketMillis
    val byStart = associateBy { it.start }
    val out = ArrayList<TimelineBucket>(((last - first) / bucketMillis + 1).toInt())
    var t = first
    while (t <= last) {
        out += byStart[t] ?: TimelineBucket(start = t, count = 0, bytes = 0, screenOffCount = 0, backgroundCount = 0)
        t += bucketMillis
    }
    return out
}
