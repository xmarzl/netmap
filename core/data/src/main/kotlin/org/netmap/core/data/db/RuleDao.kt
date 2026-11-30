package org.netmap.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import org.netmap.core.model.Rule

@Dao
interface RuleDao {

    @Query("SELECT * FROM rules ORDER BY id")
    fun all(): Flow<List<Rule>>

    @Query("SELECT * FROM rules WHERE id = :id")
    suspend fun byId(id: Long): Rule?

    @Query("UPDATE rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Insert
    suspend fun insert(rule: Rule): Long

    @Insert
    suspend fun insertAll(rules: List<Rule>)

    /** Alle importierten Sperr-Regeln (DOMAIN + BLOCK + Notiz „Import“) entfernen. */
    @Query("DELETE FROM rules WHERE kind = 'DOMAIN' AND action = 'BLOCK' AND note = 'Import'")
    suspend fun deleteImported(): Int

    @Update
    suspend fun update(rule: Rule)

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun delete(id: Long)

    /** Abgelaufene Regeln entfernen (expiresAt gesetzt und kleiner/gleich jetzt). */
    @Query("DELETE FROM rules WHERE expiresAt IS NOT NULL AND expiresAt <= :now")
    suspend fun deleteExpired(now: Long): Int
}
