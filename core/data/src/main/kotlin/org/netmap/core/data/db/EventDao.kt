package org.netmap.core.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.netmap.core.model.AppStat
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.CountryStat
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.PlaceAppStat

/**
 * Alle Lese-Abfragen teilen dieselbe Filterbedingung (siehe [FILTER]).
 * Leere Listen sind in SQLite gültig (`IN ()` ist immer falsch), deshalb die Schalter `all…`.
 */
@Dao
interface EventDao {

    @Insert
    suspend fun insertAll(events: List<ConnectionEvent>): List<Long>

    @Query(
        """UPDATE events SET bytesOut = :bytesOut, bytesIn = :bytesIn, durationMs = :durationMs,
           status = :status, sni = COALESCE(:sni, sni), domain = COALESCE(domain, :domain)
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
    )

    @Query("UPDATE events SET status = 'CLOSED' WHERE status = 'ACTIVE'")
    suspend fun closeDanglingFlows(): Int

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun byId(id: Long): ConnectionEvent?

    @Query("SELECT * FROM events WHERE $FILTER ORDER BY timestamp DESC, id DESC")
    fun pagingSource(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
    ): PagingSource<Int, ConnectionEvent>

    @Query("SELECT * FROM events WHERE $FILTER ORDER BY timestamp DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun page(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
        limit: Int, offset: Int,
    ): List<ConnectionEvent>

    @Query(
        """SELECT lat, lon, MAX(city) AS city, MAX(countryCode) AS countryCode, MAX(countryName) AS countryName,
           packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes,
           MAX(timestamp) AS lastSeen
           FROM events WHERE lat IS NOT NULL AND lon IS NOT NULL AND $FILTER
           GROUP BY lat, lon, packageName""",
    )
    fun placeStats(
        since: Long, allApps: Boolean, apps: List<String>, allCountries: Boolean, countries: List<String>,
        like: String, scopeApp: String?, scopeCountry: String?,
        hasArea: Boolean, minLat: Double, maxLat: Double, minLon: Double, maxLon: Double,
    ): Flow<List<PlaceAppStat>>

    @Query(
        """SELECT packageName, MAX(appLabel) AS appLabel, COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE timestamp >= :since GROUP BY packageName""",
    )
    fun appStats(since: Long): Flow<List<AppStat>>

    @Query(
        """SELECT IFNULL(countryCode, '??') AS countryCode, MAX(countryName) AS countryName,
           COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE timestamp >= :since GROUP BY IFNULL(countryCode, '??')""",
    )
    fun countryStats(since: Long): Flow<List<CountryStat>>

    @Query(
        """SELECT IFNULL(countryCode, '??') AS countryCode, MAX(countryName) AS countryName,
           COUNT(*) AS count, SUM(bytesOut + bytesIn) AS bytes
           FROM events WHERE timestamp >= :since AND countryCode IS NOT NULL
           GROUP BY countryCode ORDER BY count DESC LIMIT :limit""",
    )
    suspend fun topCountries(since: Long, limit: Int): List<CountryStat>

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
        const val FILTER = """timestamp >= :since
            AND (:allApps OR packageName IN (:apps))
            AND (:allCountries OR IFNULL(countryCode, '??') IN (:countries))
            AND (:like = '' OR domain LIKE :like ESCAPE '\' OR sni LIKE :like ESCAPE '\'
                 OR ip LIKE :like ESCAPE '\' OR appLabel LIKE :like ESCAPE '\' OR packageName LIKE :like ESCAPE '\')
            AND (:scopeApp IS NULL OR packageName = :scopeApp)
            AND (:scopeCountry IS NULL OR IFNULL(countryCode, '??') = :scopeCountry)
            AND (NOT :hasArea OR (lat BETWEEN :minLat AND :maxLat AND lon BETWEEN :minLon AND :maxLon))"""
    }
}
