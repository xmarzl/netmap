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
)

data class AppStat(
    val packageName: String,
    val appLabel: String,
    val count: Int,
    val bytes: Long,
)

data class CountryStat(
    val countryCode: String,
    val countryName: String?,
    val count: Int,
    val bytes: Long,
)

data class TodaySummary(
    val count: Int,
    val topCountries: List<CountryStat>,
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
        )
    }

fun List<AppStat>.sortedBy(order: SortOrder): List<AppStat> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { it.appLabel.lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.count }
    SortOrder.BYTES -> sortedByDescending { it.bytes }
}

fun List<CountryStat>.sortedBy(order: SortOrder, nameOf: (CountryStat) -> String): List<CountryStat> = when (order) {
    SortOrder.ALPHABETICAL -> sortedBy { nameOf(it).lowercase() }
    SortOrder.COUNT -> sortedByDescending { it.count }
    SortOrder.BYTES -> sortedByDescending { it.bytes }
}
