package org.netmap.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.netmap.core.model.ConnectionEvent

/** Welche Länder eine App schon kontaktiert hat (für die Warnung „neues Land“). */
@Entity(tableName = "app_countries", primaryKeys = ["packageName", "countryCode"])
data class AppCountry(
    val packageName: String,
    val countryCode: String,
    val firstSeen: Long,
)

@Database(entities = [ConnectionEvent::class, AppCountry::class], version = 2, exportSchema = true)
abstract class NetMapDatabase : RoomDatabase() {
    abstract fun events(): EventDao

    companion object {
        /**
         * Version 1 → 2: neue Spalten alpn, httpRequestLine, connectionKind, purpose (alle nullable).
         * Nutzerdaten bleiben erhalten, kein fallbackToDestructiveMigration.
         * connectionKind wird direkt aus Protokoll und Port abgeleitet (spiegelt ConnectionKinds.of).
         * purpose bleibt bei alten Zeilen leer; das Nachtragen übernimmt
         * EventRepository.backfillPurposes beim ersten Start im Hintergrund.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE events ADD COLUMN alpn TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN httpRequestLine TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN connectionKind TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN purpose TEXT")
                db.execSQL(
                    """UPDATE events SET connectionKind = CASE
                       WHEN protocol = 'DNS' THEN 'DNS'
                       WHEN protocol = 'ICMP' THEN 'ICMP'
                       WHEN protocol = 'TCP' THEN CASE port
                            WHEN 443 THEN 'HTTPS' WHEN 80 THEN 'HTTP' WHEN 53 THEN 'DNS'
                            WHEN 853 THEN 'DNS_TLS' WHEN 5228 THEN 'PUSH'
                            WHEN 993 THEN 'MAIL' WHEN 587 THEN 'MAIL' WHEN 465 THEN 'MAIL' WHEN 143 THEN 'MAIL'
                            ELSE 'TCP' END
                       WHEN protocol = 'UDP' THEN CASE port
                            WHEN 443 THEN 'QUIC' WHEN 53 THEN 'DNS' WHEN 853 THEN 'DNS_TLS' WHEN 123 THEN 'NTP'
                            WHEN 993 THEN 'MAIL' WHEN 587 THEN 'MAIL' WHEN 465 THEN 'MAIL' WHEN 143 THEN 'MAIL'
                            ELSE 'UDP' END
                       ELSE NULL END""",
                )
            }
        }

        fun create(context: Context): NetMapDatabase =
            Room.databaseBuilder(context.applicationContext, NetMapDatabase::class.java, "netmap.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        fun inMemory(context: Context): NetMapDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, NetMapDatabase::class.java).build()
    }
}
