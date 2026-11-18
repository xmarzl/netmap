package org.netmap.geo

import com.maxmind.db.Reader
import org.netmap.core.model.GeoInfo
import org.netmap.core.model.GeoResolver
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.util.Locale

/**
 * Liest eine GeoIP2-kompatible MMDB (DB-IP „IP to City Lite“).
 * Thread-sicher: der maxmind-Reader arbeitet auf einem memory-mapped Puffer.
 */
class MmdbGeoResolver(file: File, private val language: String = Locale.getDefault().language) : GeoResolver, Closeable {
    private val reader = Reader(file)

    val databaseType: String get() = reader.metadata.databaseType

    @Suppress("UNCHECKED_CAST")
    override fun resolve(ip: InetAddress): GeoInfo? = try {
        val rec = reader.get(ip, Map::class.java) as? Map<String, Any?>
        rec?.let { toGeoInfo(it) }
    } catch (e: Exception) {
        null
    }

    @Suppress("UNCHECKED_CAST")
    internal fun toGeoInfo(rec: Map<String, Any?>): GeoInfo? {
        val country = (rec["country"] ?: rec["registered_country"]) as? Map<String, Any?>
        val city = rec["city"] as? Map<String, Any?>
        val loc = rec["location"] as? Map<String, Any?>
        val info = GeoInfo(
            countryCode = country?.get("iso_code") as? String,
            countryName = name(country),
            city = name(city),
            lat = (loc?.get("latitude") as? Number)?.toDouble(),
            lon = (loc?.get("longitude") as? Number)?.toDouble(),
        )
        return if (info.countryCode == null && info.lat == null) null else info
    }

    @Suppress("UNCHECKED_CAST")
    private fun name(node: Map<String, Any?>?): String? {
        val names = node?.get("names") as? Map<String, Any?> ?: return null
        return (names[language] ?: names["en"]) as? String
    }

    override fun close() = reader.close()
}
