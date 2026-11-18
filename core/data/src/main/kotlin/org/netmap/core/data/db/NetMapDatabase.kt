package org.netmap.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Room
import androidx.room.RoomDatabase
import org.netmap.core.model.ConnectionEvent

/** Welche Länder eine App schon kontaktiert hat (für die Warnung „neues Land“). */
@Entity(tableName = "app_countries", primaryKeys = ["packageName", "countryCode"])
data class AppCountry(
    val packageName: String,
    val countryCode: String,
    val firstSeen: Long,
)

@Database(entities = [ConnectionEvent::class, AppCountry::class], version = 1, exportSchema = true)
abstract class NetMapDatabase : RoomDatabase() {
    abstract fun events(): EventDao

    companion object {
        fun create(context: Context): NetMapDatabase =
            Room.databaseBuilder(context.applicationContext, NetMapDatabase::class.java, "netmap.db")
                .build()

        fun inMemory(context: Context): NetMapDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, NetMapDatabase::class.java).build()
    }
}
