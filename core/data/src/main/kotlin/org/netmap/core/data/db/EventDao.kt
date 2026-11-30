package org.netmap.core.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.netmap.core.model.AppStat
import org.netmap.core.model.AppPurposeStat
import org.netmap.core.model.BackgroundStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.MobileUsage
import org.netmap.core.model.PlaceAppStat
import org.netmap.core.model.PurposeStat
import org.netmap.core.model.ServerAppStat
import org.netmap.core.model.ServerKindStat
import org.netmap.core.model.ServerStat
import org.netmap.core.model.TimelineBucket

/**
 * Alle Lese-Abfragen teilen dieselbe Filterbedingung (siehe [FILTER]).
 * Leere Listen sind in SQLite gültig (`IN ()` ist immer falsch), deshalb die Schalter `all…`.
 * Die Reihenfolge der Parameter ist bei allen gefilterten Abfragen gleich; [QueryArgs] in :core:data
 * (repo-Paket) übersetzt Filter und Log-Bereich.
 */
@Dao
interface EventDao {

    @Insert
    suspend fun insertAll(events: List<ConnectionEvent>): List<Long>

    @Query(
        """UPDATE events SET bytesOut = :bytesOut, bytesIn = :bytesIn, durationMs = :durationMs,
           status = :status, sni = COALESCE(:sni, sni), domain = COALESCE(domain, :domain),
           alpn = COALESCE(:alpn, alpn), httpRequestLine = COALESCE(:httpRequestLine, httpRequestLine),
           purpose = COALESCE(:purpose, purpose)
           WHERE id = :id""",
    )
    suspend fun updateFlow(
        id: Long,
        bytesOut: Long,
        bytesIn: Long,
        durationMs: Long,
        status: FlowStatus,
        sni: String?,
        domain: String?,
        alpn: String?,
        httpRequestLine: String?,
        purpose: String?,
    )

    @Query("UPDATE events SET status = 'CLOSED' WHERE status = 'ACTIVE'")
    suspend fun closeDanglingFlows(): Int

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun byId(id: Long): ConnectionEvent?

    @Query("SELECT * FROM events WHERE $FILTER ORDER BY timestamp DESC, id DESC")
    fun pagingSource(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        screenOff: Boolean, backgroundOnly: Boolean,
    ): PagingSource<Int, ConnectionEvent>

    @Query("SELECT * FROM events WHERE $FILTER ORDER BY timestamp DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun page(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        screenOff: Boolean, backgroundOnly: Boolean,
        limit: Int, offset: Int,
    ): List<ConnectionEvent>

    @Query(
        """SELECT lat, lon, MAX(city) AS city, MAX(countryCode) AS countryCode, MAX(countryName) AS countryName,
           packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           MAX(timestamp) AS lastSeen,
           (SELECT purpose FROM events e2 WHERE e2.lat = events.lat AND e2.lon = events.lon
              AND e2.purpose IS NOT NULL GROUP BY e2.purpose ORDER BY COUNT(*) DESC LIMIT 1) AS topPurpose
           FROM events WHERE lat IS NOT NULL AND lon IS NOT NULL AND $FILTER
           GROUP BY lat, lon, packageName""",
    )
    fun placeStats(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        screenOff: Boolean, backgroundOnly: Boolean,
    ): Flow<List<PlaceAppStat>>

    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           SUM(bytesOut) AS bytesOut, SUM(bytesIn) AS bytesIn, MAX(timestamp) AS lastSeen
           FROM events WHERE timestamp >= :since GROUP BY packageName""",
    )
    fun appStats(since: Long): Flow<List<AppStat>>

    @Query(
        """SELECT IFNULL(countryCode, '??') AS countryCode, MAX(countryName) AS countryName,
           COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           SUM(bytesOut) AS bytesOut, SUM(bytesIn) AS bytesIn, MAX(timestamp) AS lastSeen
           FROM events WHERE timestamp >= :since GROUP BY IFNULL(countryCode, '??')""",
    )
    fun countryStats(since: Long): Flow<List<CountryStat>>

    @Query(
        """SELECT IFNULL(countryCode, '??') AS countryCode, MAX(countryName) AS countryName,
           COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           SUM(bytesOut) AS bytesOut, SUM(bytesIn) AS bytesIn, MAX(timestamp) AS lastSeen
           FROM events WHERE timestamp >= :since AND countryCode IS NOT NULL
           GROUP BY countryCode ORDER BY count DESC LIMIT :limit""",
    )
    suspend fun topCountries(since: Long, limit: Int): List<CountryStat>

    /** Zweck-Zeilen je App (Grundlage der Tracker-Bewertung). */
    @Query(
        """SELECT packageName, purpose, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE timestamp >= :since GROUP BY packageName, purpose""",
    )
    fun appPurposeStats(since: Long): Flow<List<AppPurposeStat>>

    /** Server-Liste (Name oder IP, GeoIP, Zugriffe, Datenmenge hoch/runter, zuletzt gesehen, Zweck). */
    @Query("$SERVER_SELECT_FROM WHERE $FILTER GROUP BY serverKey")
    fun serverStats(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        screenOff: Boolean, backgroundOnly: Boolean,
    ): Flow<List<ServerStat>>

    /** Apps, die Verbindungen in dieses Land haben (kurze Liste auf der Länder-Seite). */
    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           SUM(bytesOut) AS bytesOut, SUM(bytesIn) AS bytesIn, MAX(timestamp) AS lastSeen
           FROM events WHERE timestamp >= :since AND IFNULL(countryCode, '??') = :countryCode
           GROUP BY packageName ORDER BY count DESC LIMIT :limit""",
    )
    fun appsOfCountry(countryCode: String, since: Long, limit: Int): Flow<List<AppStat>>

    /** Server in diesem Land (kurze Liste auf der Länder-Seite). */
    @Query(
        """$SERVER_SELECT_FROM WHERE timestamp >= :since AND IFNULL(countryCode, '??') = :countryCode
           GROUP BY serverKey ORDER BY count DESC LIMIT :limit""",
    )
    fun serversOfCountry(countryCode: String, since: Long, limit: Int): Flow<List<ServerStat>>

    /** Server-Detail ohne globalen Filter (alle Daten dieses Ziels, ungefilterter Zeitraum). */
    @Query("$SERVER_SELECT_FROM WHERE COALESCE(sni, domain, ip) = :serverKey GROUP BY serverKey")
    suspend fun serverDetail(serverKey: String): ServerStat?

    /** Verbindungsarten eines Servers mit Zähler. */
    @Query(
        """SELECT connectionKind AS kind, COUNT(*) AS count
           FROM events WHERE COALESCE(sni, domain, ip) = :serverKey AND connectionKind IS NOT NULL
           GROUP BY connectionKind ORDER BY count DESC""",
    )
    suspend fun serverKinds(serverKey: String): List<ServerKindStat>

    /** Apps, die mit diesem Server sprechen. */
    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE COALESCE(sni, domain, ip) = :serverKey
           GROUP BY packageName ORDER BY count DESC""",
    )
    suspend fun serverApps(serverKey: String): List<ServerAppStat>

    /** Zweck-Zeilen einer App (Grundlage der Prozentzeile in der App-Ansicht). */
    @Query(
        """SELECT purpose, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE packageName = :packageName AND timestamp >= :since GROUP BY purpose""",
    )
    suspend fun purposesOfApp(packageName: String, since: Long): List<PurposeStat>

    // ---------------------------------------------------------------- Auswertung (Zeitleiste, Vergleich, Hintergrund)

    /**
     * Zeitleiste: Einträge in Abschnitte der Länge [bucketMillis] (wahlweise 5 Minuten, 1 Stunde, 1 Tag).
     * start = (timestamp / bucket) * bucket in ms seit 1970.
     */
    @Query(
        """SELECT (timestamp / :bucketMillis) * :bucketMillis AS start,
           COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           SUM(CASE WHEN screenOn = 0 THEN 1 ELSE 0 END) AS screenOffCount,
           SUM(CASE WHEN appForeground = 0 THEN 1 ELSE 0 END) AS backgroundCount
           FROM events WHERE $FILTER GROUP BY start ORDER BY start""",
    )
    fun timeline(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        allPurposes: Boolean, purposes: List<String>, allServers: Boolean, servers: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?, scopeServer: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        screenOff: Boolean, backgroundOnly: Boolean,
        bucketMillis: Long,
    ): Flow<List<TimelineBucket>>

    /** Rohzeile für den Wochenvergleich (Art setzt das Repository). */
    data class CompareRowData(
        val key: String,
        val label: String?,
        val countThis: Int,
        val countPrev: Int,
        val bytesThis: Long,
        val bytesPrev: Long,
    )

    /** Wochenvergleich je App: letzte 7 Tage gegen die 7 Tage davor, die 50 größten. */
    @Query(
        """SELECT packageName AS `key`, MAX(appLabel) AS label,
           SUM(CASE WHEN timestamp >= :since THEN 1 ELSE 0 END) AS countThis,
           SUM(CASE WHEN timestamp < :since THEN 1 ELSE 0 END) AS countPrev,
           SUM(CASE WHEN timestamp >= :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesThis,
           SUM(CASE WHEN timestamp < :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesPrev
           FROM events WHERE timestamp >= :prevSince GROUP BY packageName
           ORDER BY countThis DESC LIMIT :limit""",
    )
    suspend fun compareApps(since: Long, prevSince: Long, limit: Int): List<CompareRowData>

    /** Wochenvergleich je Server (Zielname, sonst IP). */
    @Query(
        """SELECT $SERVER_KEY AS `key`, MAX(COALESCE(sni, domain)) AS label,
           SUM(CASE WHEN timestamp >= :since THEN 1 ELSE 0 END) AS countThis,
           SUM(CASE WHEN timestamp < :since THEN 1 ELSE 0 END) AS countPrev,
           SUM(CASE WHEN timestamp >= :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesThis,
           SUM(CASE WHEN timestamp < :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesPrev
           FROM events WHERE timestamp >= :prevSince GROUP BY $SERVER_KEY
           ORDER BY countThis DESC LIMIT :limit""",
    )
    suspend fun compareServers(since: Long, prevSince: Long, limit: Int): List<CompareRowData>

    /** Wochenvergleich je Land (ohne Land = ??). */
    @Query(
        """SELECT IFNULL(countryCode, '??') AS `key`, MAX(countryName) AS label,
           SUM(CASE WHEN timestamp >= :since THEN 1 ELSE 0 END) AS countThis,
           SUM(CASE WHEN timestamp < :since THEN 1 ELSE 0 END) AS countPrev,
           SUM(CASE WHEN timestamp >= :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesThis,
           SUM(CASE WHEN timestamp < :since THEN bytesOut + bytesIn ELSE 0 END) AS bytesPrev
           FROM events WHERE timestamp >= :prevSince GROUP BY IFNULL(countryCode, '??')
           ORDER BY countThis DESC LIMIT :limit""",
    )
    suspend fun compareCountries(since: Long, prevSince: Long, limit: Int): List<CompareRowData>

    /** Hintergrundverkehr je App: Anzahl und Bytes mit appForeground = false und gesamt. */
    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count,
           SUM(bytesOut + bytesIn) AS bytes,
           SUM(CASE WHEN appForeground = 0 THEN 1 ELSE 0 END) AS backgroundCount,
           SUM(CASE WHEN appForeground = 0 THEN bytesOut + bytesIn ELSE 0 END) AS backgroundBytes
           FROM events WHERE timestamp >= :since GROUP BY packageName ORDER BY backgroundCount DESC""",
    )
    fun backgroundStats(since: Long): Flow<List<BackgroundStat>>

    /** Mobilfunk-Verbrauch je App: Bytes und Anzahl der Einträge mit mobile = 1, absteigend nach Bytes. */
    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, SUM(bytesOut + bytesIn) AS bytes, COUNT(*) AS count
           FROM events WHERE mobile = 1 AND timestamp >= :since
           GROUP BY packageName ORDER BY bytes DESC""",
    )
    fun mobileUsage(since: Long): Flow<List<MobileUsage>>

    /** Summe der Mobilfunk-Bytes (mobile = 1) seit [since], null wenn keine Einträge. */
    @Query("SELECT SUM(bytesOut + bytesIn) FROM events WHERE mobile = 1 AND timestamp >= :since")
    suspend fun mobileBytesSince(since: Long): Long?

    /** Anzahl Tracker-Verbindungen (purpose = TRACKER) seit [since]. */
    @Query("SELECT COUNT(*) FROM events WHERE timestamp >= :since AND purpose = 'TRACKER'")
    suspend fun trackerCountSince(since: Long): Int

    /** Anzahl Server, die seit [since] zum ersten Mal kontaktiert wurden. */
    @Query(
        """SELECT COUNT(*) FROM (
             SELECT $SERVER_KEY AS k, MIN(timestamp) AS firstSeen
             FROM events WHERE protocol != 'DNS' GROUP BY $SERVER_KEY
           ) WHERE firstSeen >= :since""",
    )
    suspend fun newServerCountSince(since: Long): Int

    // ---------------------------------------------------------------- Nachtragen des Zwecks (Backfill)

    /** Zielnamen (SNI, sonst DNS-Name) der Zeilen ohne Zweck. */
    @Query(
        """SELECT DISTINCT COALESCE(sni, domain) AS name FROM events
           WHERE purpose IS NULL AND COALESCE(sni, domain) IS NOT NULL""",
    )
    suspend fun namesWithoutPurpose(): List<String>

    /** Zweck für alle Zeilen mit genau diesem Zielnamen nachtragen (nur wo noch NULL). */
    @Query("UPDATE events SET purpose = :purpose WHERE purpose IS NULL AND COALESCE(sni, domain) = :name")
    suspend fun updatePurpose(name: String, purpose: String): Int

    /** Zeilen ganz ohne Zielnamen bekommen den Standard-Zweck. */
    @Query("UPDATE events SET purpose = :purpose WHERE purpose IS NULL AND COALESCE(sni, domain) IS NULL")
    suspend fun updatePurposeOfNameless(purpose: String): Int

    // ---------------------------------------------------------------- Verwaltung

    @Query("SELECT COUNT(*) FROM events WHERE timestamp >= :since")
    suspend fun countSince(since: Long): Int

    @Query("SELECT COUNT(*) FROM events WHERE timestamp >= :since")
    fun observeCountSince(since: Long): Flow<Int>

    @Query("DELETE FROM events WHERE timestamp < :timestamp")
    suspend fun deleteOlderThan(timestamp: Long): Int

    @Query("DELETE FROM events")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAppCountry(entry: AppCountry): Long

    @Query("SELECT COUNT(*) FROM app_countries WHERE packageName = :packageName")
    suspend fun countriesOfApp(packageName: String): Int

    @Query("DELETE FROM app_countries")
    suspend fun clearAppCountries()

    companion object {
        /** Zielname (TLS-SNI, sonst DNS-Name), sonst Ziel-IP – Identität eines Servers. */
        const val SERVER_KEY = "COALESCE(sni, domain, ip)"

        const val SERVER_SELECT_FROM =
            """SELECT $SERVER_KEY AS serverKey, MAX(COALESCE(sni, domain)) AS name,
               GROUP_CONCAT(DISTINCT ip) AS ips, MAX(countryCode) AS countryCode,
               MAX(countryName) AS countryName, MAX(city) AS city, COUNT(*) AS count,
               SUM(bytesOut) AS bytesOut, SUM(bytesIn) AS bytesIn,
               MIN(timestamp) AS firstSeen, MAX(timestamp) AS lastSeen, MAX(purpose) AS purpose
               FROM events"""

        const val FILTER = """timestamp >= :since
            AND (:allApps OR packageName IN (:apps))
            AND (:allCountries OR IFNULL(countryCode, '??') IN (:countries))
            AND (:allPurposes OR purpose IN (:purposes))
            AND (:allServers OR $SERVER_KEY IN (:servers))
            AND (:like = '' OR domain LIKE :like ESCAPE '\' OR sni LIKE :like ESCAPE '\'
                 OR ip LIKE :like ESCAPE '\' OR appLabel LIKE :like ESCAPE '\' OR packageName LIKE :like ESCAPE '\')
            AND (:scopeApp IS NULL OR packageName = :scopeApp)
            AND (:scopeCountry IS NULL OR IFNULL(countryCode, '??') = :scopeCountry)
            AND (:scopeServer IS NULL OR $SERVER_KEY = :scopeServer)
            AND (NOT :hasArea OR (lat BETWEEN :minLat AND :maxLat AND lon BETWEEN :minLon AND :maxLon))
            AND (:screenOff = 0 OR screenOn = 0)
            AND (:backgroundOnly = 0 OR appForeground = 0)"""
    }
}
