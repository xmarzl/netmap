package org.netmap.feature.logs

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import org.netmap.core.data.repo.EventExport
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Schreibt den gefilterten Log in den Cache und teilt ihn über das Android-Teilen-Menü. */
object Exporter {
    /** Muss zur Provider-Deklaration im Manifest von :app passen. */
    fun authority(context: Context) = "${context.packageName}.exports"

    suspend fun write(
        context: Context,
        events: EventRepository,
        filter: EventFilter,
        scope: LogScope,
        format: ExportFormat,
    ): Uri {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        // Alte Exporte entfernen: sie enthalten private Verbindungsdaten
        dir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val file = File(dir, "netmap-$stamp.${format.extension}")
        val now = System.currentTimeMillis()
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            when (format) {
                ExportFormat.CSV -> {
                    w.write("﻿") // BOM, damit Tabellenprogramme UTF-8 erkennen
                    EventExport.csvHeader(w)
                    events.export(filter, scope, now) { EventExport.csvRows(w, it) }
                }
                ExportFormat.JSON -> {
                    EventExport.jsonStart(w)
                    var first = true
                    events.export(filter, scope, now) { first = EventExport.jsonRows(w, it, first) }
                    EventExport.jsonEnd(w)
                }
            }
        }
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    fun share(context: Context, uri: Uri, format: ExportFormat, title: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(format.mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
