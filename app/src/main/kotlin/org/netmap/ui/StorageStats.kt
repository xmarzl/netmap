package org.netmap.ui

import android.content.Context
import kotlinx.coroutines.flow.first
import org.netmap.core.data.repo.EventRepository
import org.netmap.geo.GeoDbManager
import org.osmdroid.config.Configuration
import java.io.File

/** Speicherbelegung der App-Daten in Bytes. Nur Lesen – nichts löschen. */
data class StorageStats(
    /** Room-Datenbank inkl. -wal und -shm. */
    val dbBytes: Long,
    /** GeoIP-Datenbank (dbip-city-lite.mmdb). */
    val geoDbBytes: Long,
    /** Kachel-Cache von osmdroid. */
    val tilesBytes: Long,
    /** Anzahl gespeicherter Ereignisse. */
    val eventCount: Int,
) {
    val totalBytes: Long get() = dbBytes + geoDbBytes + tilesBytes
}

/**
 * Ermittelt die Größen über getDatabasePath, filesDir und cacheDir.
 * Dateizugriffe und die Zähl-Abfrage: außerhalb des UI-Threads aufrufen
 * (withContext(Dispatchers.IO)).
 */
suspend fun storageStats(context: Context, events: EventRepository): StorageStats {
    val ctx = context.applicationContext
    val dbBytes =
        fileBytes(ctx.getDatabasePath("netmap.db")) +
            fileBytes(ctx.getDatabasePath("netmap.db-wal")) +
            fileBytes(ctx.getDatabasePath("netmap.db-shm"))
    val geoBytes = fileBytes(File(ctx.filesDir, GeoDbManager.FILE_NAME))
    val tileDir = Configuration.getInstance().osmdroidTileCache
        ?: File(ctx.cacheDir, "osmdroid-tiles")
    val count = events.observeCountSince(0).first()
    return StorageStats(dbBytes, geoBytes, dirBytes(tileDir), count)
}

private fun fileBytes(f: File): Long = if (f.isFile) f.length() else 0L

/** Verzeichnisgröße, folgt keinen Symlinks. */
private fun dirBytes(dir: File): Long {
    var total = 0L
    val pending = ArrayDeque<File>()
    pending.addLast(dir)
    while (pending.isNotEmpty()) {
        val entries = pending.removeLast().listFiles() ?: continue
        for (e in entries) {
            if (e.isDirectory) pending.addLast(e) else total += e.length()
        }
    }
    return total
}
