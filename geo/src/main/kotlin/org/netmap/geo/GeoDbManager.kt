package org.netmap.geo

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netmap.core.model.GeoInfo
import org.netmap.core.model.GeoResolver
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

sealed interface GeoDbState {
    data object Missing : GeoDbState
    data class Downloading(val bytes: Long, val total: Long) : GeoDbState {
        val progress: Float? get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else null
    }
    data class Ready(val month: String?, val fileSize: Long, val updatedAt: Long) : GeoDbState
    data class Failed(val message: String) : GeoDbState
}

/**
 * Verwaltet die GeoIP-Datenbank in filesDir: laden, herunterladen (mit Fortschritt), monatlich erneuern.
 * Ist selbst ein [GeoResolver]; ohne Datenbank liefert er null.
 */
class GeoDbManager(
    context: Context,
    private val scope: CoroutineScope,
    private val userAgent: String,
) : GeoResolver {
    private val dir = context.filesDir
    private val file = File(dir, FILE_NAME)
    private val monthFile = File(dir, "$FILE_NAME.month")

    @Volatile
    private var resolver: MmdbGeoResolver? = null
    private var job: Job? = null

    private val mutableState = MutableStateFlow<GeoDbState>(GeoDbState.Missing)
    val state: StateFlow<GeoDbState> = mutableState.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { openExisting() }
    }

    override fun resolve(ip: InetAddress): GeoInfo? = resolver?.resolve(ip)

    val isReady: Boolean get() = resolver != null

    private fun openExisting() {
        if (!file.exists()) {
            mutableState.value = GeoDbState.Missing
            return
        }
        try {
            swap(MmdbGeoResolver(file))
            mutableState.value = readyState()
        } catch (e: Exception) {
            file.delete()
            mutableState.value = GeoDbState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun readyState() = GeoDbState.Ready(
        month = runCatching { monthFile.readText().trim() }.getOrNull(),
        fileSize = file.length(),
        updatedAt = file.lastModified(),
    )

    /** Startet den Download, falls nicht schon einer läuft. */
    fun download() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                downloadNow()
            } catch (e: kotlinx.coroutines.CancellationException) {
                mutableState.value = if (resolver != null) readyState() else GeoDbState.Missing
                throw e
            } catch (e: Exception) {
                mutableState.value = GeoDbState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cancelDownload() {
        job?.cancel()
    }

    /** Erneuert die Datenbank, wenn sie älter als 32 Tage ist. */
    fun updateIfDue(now: Long = System.currentTimeMillis()) {
        val s = state.value
        if (s is GeoDbState.Ready && now - s.updatedAt > 32L * 24 * 3600 * 1000) download()
    }

    fun delete() {
        job?.cancel()
        swap(null)
        file.delete()
        monthFile.delete()
        File(dir, "$FILE_NAME.gz.part").delete()
        mutableState.value = GeoDbState.Missing
    }

    private suspend fun downloadNow() = withContext(Dispatchers.IO) {
        val now = YearMonth.now(ZoneOffset.UTC)
        var lastError: Exception? = null
        // Die Datei des laufenden Monats erscheint am 1. – sonst die des Vormonats nehmen.
        for (ym in listOf(now, now.minusMonths(1))) {
            val month = "%04d-%02d".format(ym.year, ym.monthValue)
            try {
                fetch(month)
                return@withContext
            } catch (e: NotFound) {
                lastError = e
            }
        }
        throw lastError ?: IOException("download failed")
    }

    /**
     * Lädt die komprimierte Datei (mit Fortsetzung per HTTP-Range nach Abbrüchen),
     * entpackt sie danach, prüft sie und ersetzt erst dann die alte Datenbank.
     */
    private suspend fun fetch(month: String) {
        val url = URL("$BASE_URL/dbip-city-lite-$month.mmdb.gz")
        val gz = File(dir, "$FILE_NAME.gz.part")
        val gzMonth = File(dir, "$FILE_NAME.gz.month")
        // Teil-Download eines anderen Monats nicht fortsetzen
        if (gzMonth.exists() && gzMonth.readText() != month) gz.delete()
        gzMonth.writeText(month)

        var total = -1L
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            val have = if (gz.exists()) gz.length() else 0L
            if (total > 0 && have >= total) break
            try {
                total = downloadPart(url, gz, have, month)
                if (total > 0 && gz.length() >= total) break
                if (total <= 0) break // Server ohne Längenangabe: vollständig gelesen
            } catch (e: NotFound) {
                gz.delete()
                gzMonth.delete()
                throw e
            } catch (e: IOException) {
                if (++attempt >= MAX_ATTEMPTS) throw e
                kotlinx.coroutines.delay(2000L * attempt)
            }
        }

        val tmp = File(dir, "$FILE_NAME.part")
        GZIPInputStream(gz.inputStream().buffered(256 * 1024), 64 * 1024).use { input ->
            tmp.outputStream().buffered(256 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        // Prüfen, bevor die alte Datei ersetzt wird
        val candidate = MmdbGeoResolver(tmp)
        candidate.resolve(InetAddress.getByName("9.9.9.9"))
        candidate.close()
        if (!tmp.renameTo(file)) throw IOException("rename failed")
        gz.delete()
        gzMonth.delete()
        monthFile.writeText(month)
        swap(MmdbGeoResolver(file))
        mutableState.value = readyState()
    }

    /** Lädt ab Byte [from] weiter. Gibt die Gesamtgröße zurück (oder -1, falls unbekannt). */
    private suspend fun downloadPart(url: URL, target: File, from: Long, month: String): Long {
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", userAgent)
        // Keine transparente Dekompression: wir wollen die .gz-Bytes 1:1
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (from > 0) conn.setRequestProperty("Range", "bytes=$from-")
        try {
            val code = conn.responseCode
            if (code == 404) throw NotFound(month)
            val append = code == 206
            if (code != 200 && !append) throw IOException("HTTP $code")
            val total = if (append) {
                conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
            } else {
                conn.contentLengthLong
            }
            var done = if (append) from else 0L
            mutableState.value = GeoDbState.Downloading(done, total)
            java.io.FileOutputStream(target, append).buffered(256 * 1024).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    var lastReport = done
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 256 * 1024) {
                            lastReport = done
                            mutableState.value = GeoDbState.Downloading(done, total)
                        }
                    }
                }
            }
            return total
        } finally {
            conn.disconnect()
        }
    }

    private fun swap(new: MmdbGeoResolver?) {
        val old = resolver
        resolver = new
        // Laufende Abfragen auf dem alten Reader scheitern höchstens mit null.
        runCatching { old?.close() }
    }

    private class NotFound(month: String) : IOException("not found: $month")

    companion object {
        const val FILE_NAME = "dbip-city-lite.mmdb"
        const val BASE_URL = "https://download.db-ip.com/free"
        private const val MAX_ATTEMPTS = 6
        const val ATTRIBUTION = "IP Geolocation by DB-IP (db-ip.com), CC BY 4.0"
    }
}
