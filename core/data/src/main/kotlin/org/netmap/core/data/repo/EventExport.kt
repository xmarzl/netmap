package org.netmap.core.data.repo

import org.netmap.core.model.ConnectionEvent
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** CSV- und JSON-Export ohne Fremdbibliotheken. Zeiten in UTC (ISO 8601). */
object EventExport {
    private val COLUMNS = listOf(
        "id", "time_utc", "timestamp_ms", "uid", "package", "app", "protocol", "direction", "status",
        "domain", "sni", "ip", "port", "local_port", "bytes_out", "bytes_in", "duration_ms",
        "country_code", "country", "city", "lat", "lon",
    )

    private fun iso(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(ts))

    private fun values(e: ConnectionEvent): List<Any?> = listOf(
        e.id, iso(e.timestamp), e.timestamp, e.uid, e.packageName, e.appLabel, e.protocol.name, e.direction.name,
        e.status.name, e.domain, e.sni, e.ip, e.port, e.localPort, e.bytesOut, e.bytesIn, e.durationMs,
        e.countryCode, e.countryName, e.city, e.lat, e.lon,
    )

    fun csvHeader(out: Writer) {
        out.write(COLUMNS.joinToString(","))
        out.write("\r\n")
    }

    fun csvRows(out: Writer, events: List<ConnectionEvent>) {
        for (e in events) {
            out.write(values(e).joinToString(",") { csvField(it) })
            out.write("\r\n")
        }
    }

    fun csvField(v: Any?): String {
        if (v == null) return ""
        val s = v.toString()
        // Schutz vor Formel-Injektion in Tabellenprogrammen
        val safe = if (s.isNotEmpty() && s[0] in "=+-@" && v !is Number) "'$s" else s
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else safe
    }

    fun jsonStart(out: Writer) = out.write("[\n")

    /** [first] = ob vor dem ersten Element kein Komma steht. */
    fun jsonRows(out: Writer, events: List<ConnectionEvent>, first: Boolean): Boolean {
        var isFirst = first
        for (e in events) {
            if (!isFirst) out.write(",\n")
            isFirst = false
            out.write("  {")
            COLUMNS.zip(values(e)).forEachIndexed { i, (k, v) ->
                if (i > 0) out.write(", ")
                out.write(jsonString(k))
                out.write(": ")
                out.write(jsonValue(v))
            }
            out.write("}")
        }
        return isFirst
    }

    fun jsonEnd(out: Writer) = out.write("\n]\n")

    fun jsonValue(v: Any?): String = when (v) {
        null -> "null"
        is Double -> if (v.isFinite()) v.toString() else "null"
        is Number -> v.toString()
        is Boolean -> v.toString()
        else -> jsonString(v.toString())
    }

    fun jsonString(s: String): String = buildString(s.length + 2) {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format(Locale.ROOT, "\\u%04x", c.code)) else append(c)
            }
        }
        append('"')
    }
}
