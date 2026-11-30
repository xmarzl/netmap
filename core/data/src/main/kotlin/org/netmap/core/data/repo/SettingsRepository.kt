package org.netmap.core.data.repo

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.DnsMode
import org.netmap.core.model.ListMode

data class Settings(
    val captureMode: CaptureMode = CaptureMode.DNS,
    /** Upstream-DNS (IPv4 oder IPv6). Standard: Quad9, gemeinnützig, ohne Logging. */
    val upstreamDns: String = DEFAULT_UPSTREAM_DNS,
    /** Lokale Netze (LAN, Multicast) nicht durchs VPN leiten (nur Modus FULL). */
    val excludeLan: Boolean = true,
    /** Aufbewahrung in Tagen, 0 = unbegrenzt (Standard für neue Installationen). */
    val retentionDays: Int = 0,
    val newCountryAlerts: Boolean = false,
    /** Bei der ersten Verbindung einer App zu einem Ziel eine Benachrichtigung zeigen. */
    val askNewConnections: Boolean = false,
    val showLines: Boolean = false,
    val ownLocationFromIp: Boolean = false,
    val dotSizeByBytes: Boolean = false,
    val startOnBoot: Boolean = false,
    /** Grundmodus des Regelwerks: BLOCKLIST = Standard erlauben, ALLOWLIST = Standard sperren. */
    val listMode: ListMode = ListMode.BLOCKLIST,
    val geoAutoUpdate: Boolean = false,
    val onboardingDone: Boolean = false,
    /** Nutzer will, dass die Erfassung läuft (für Neustart nach Speicherbereinigung/Boot). */
    val captureWanted: Boolean = false,
    val ownLat: Double? = null,
    val ownLon: Double? = null,
    /** Mobilfunk-Limit in MB pro Monat, 0 = kein Limit. */
    val mobileLimitMb: Int = 0,
    /** Warnung bei Erreichen von 80 % und 100 % des Mobilfunk-Limits. */
    val mobileLimitWarning: Boolean = false,
    /** Wöchentlicher Bericht als Benachrichtigung (Montag ab 9 Uhr). */
    val weeklyReport: Boolean = false,
    /** Zeitpunkt der letzten Wochenbericht-Meldung in ms seit 1970. */
    val lastWeeklyReportAt: Long = 0,
    /** Monat (Monate seit 1970), in dem zuletzt die 80-%-Warnung kam. */
    val mobileLimit80Month: Int = -1,
    /** Monat (Monate seit 1970), in dem zuletzt die 100-%-Warnung kam. */
    val mobileLimit100Month: Int = -1,
    /** Optionale Paketmitschnitte (PCAP) aufzeichnen. */
    val pcapCapture: Boolean = false,
    /** DNS-Weiterleitung: klassisch UDP oder verschlüsselt über TLS (DoT). */
    val dnsMode: DnsMode = DnsMode.UDP,
    /** Hostname des DoT-Servers (braucht den Namen für das Zertifikat). */
    val dotHost: String = DEFAULT_DOT_HOST,
) {
    companion object {
        const val DEFAULT_UPSTREAM_DNS = "9.9.9.9"
        const val DEFAULT_DOT_HOST = "dns.quad9.net"
        val RETENTION_CHOICES = listOf(1, 7, 30, 90, 365, 0)
    }
}

interface SettingsRepository {
    val settings: StateFlow<Settings>
    val current: Settings get() = settings.value
    fun update(transform: (Settings) -> Settings)
}

class PrefsSettingsRepository(context: Context) : SettingsRepository {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("netmap_settings", Context.MODE_PRIVATE)

    private val state = MutableStateFlow(read())
    override val settings: StateFlow<Settings> = state.asStateFlow()

    override fun update(transform: (Settings) -> Settings) {
        state.update { old ->
            val new = transform(old)
            if (new != old) write(new)
            new
        }
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            captureMode = runCatching { CaptureMode.valueOf(prefs.getString(K_MODE, null) ?: "") }.getOrDefault(d.captureMode),
            upstreamDns = prefs.getString(K_DNS, null) ?: d.upstreamDns,
            excludeLan = prefs.getBoolean(K_EXCLUDE_LAN, d.excludeLan),
            retentionDays = prefs.getInt(K_RETENTION, d.retentionDays),
            newCountryAlerts = prefs.getBoolean(K_ALERTS, d.newCountryAlerts),
            askNewConnections = prefs.getBoolean(K_ASK_NEW, d.askNewConnections),
            showLines = prefs.getBoolean(K_LINES, d.showLines),
            ownLocationFromIp = prefs.getBoolean(K_OWN_LOC, d.ownLocationFromIp),
            dotSizeByBytes = prefs.getBoolean(K_DOT_BYTES, d.dotSizeByBytes),
            startOnBoot = prefs.getBoolean(K_BOOT, d.startOnBoot),
            listMode = runCatching { ListMode.valueOf(prefs.getString(K_LIST_MODE, null) ?: "") }.getOrDefault(d.listMode),
            geoAutoUpdate = prefs.getBoolean(K_GEO_UPDATE, d.geoAutoUpdate),
            onboardingDone = prefs.getBoolean(K_ONBOARDING, d.onboardingDone),
            captureWanted = prefs.getBoolean(K_WANTED, d.captureWanted),
            ownLat = if (prefs.contains(K_OWN_LAT)) prefs.getFloat(K_OWN_LAT, 0f).toDouble() else null,
            ownLon = if (prefs.contains(K_OWN_LON)) prefs.getFloat(K_OWN_LON, 0f).toDouble() else null,
            mobileLimitMb = prefs.getInt(K_MOBILE_LIMIT_MB, d.mobileLimitMb),
            mobileLimitWarning = prefs.getBoolean(K_MOBILE_LIMIT_WARNING, d.mobileLimitWarning),
            weeklyReport = prefs.getBoolean(K_WEEKLY_REPORT, d.weeklyReport),
            lastWeeklyReportAt = prefs.getLong(K_LAST_WEEKLY_REPORT, d.lastWeeklyReportAt),
            mobileLimit80Month = prefs.getInt(K_MOBILE_LIMIT_80_MONTH, d.mobileLimit80Month),
            mobileLimit100Month = prefs.getInt(K_MOBILE_LIMIT_100_MONTH, d.mobileLimit100Month),
            pcapCapture = prefs.getBoolean(K_PCAP, d.pcapCapture),
            dnsMode = runCatching { DnsMode.valueOf(prefs.getString(K_DNS_MODE, null) ?: "") }.getOrDefault(d.dnsMode),
            dotHost = prefs.getString(K_DOT_HOST, null) ?: d.dotHost,
        )
    }

    private fun write(s: Settings) {
        prefs.edit().apply {
            putString(K_MODE, s.captureMode.name)
            putString(K_DNS, s.upstreamDns)
            putBoolean(K_EXCLUDE_LAN, s.excludeLan)
            putInt(K_RETENTION, s.retentionDays)
            putBoolean(K_ALERTS, s.newCountryAlerts)
            putBoolean(K_ASK_NEW, s.askNewConnections)
            putBoolean(K_LINES, s.showLines)
            putBoolean(K_OWN_LOC, s.ownLocationFromIp)
            putBoolean(K_DOT_BYTES, s.dotSizeByBytes)
            putBoolean(K_BOOT, s.startOnBoot)
            putString(K_LIST_MODE, s.listMode.name)
            putBoolean(K_GEO_UPDATE, s.geoAutoUpdate)
            putBoolean(K_ONBOARDING, s.onboardingDone)
            putBoolean(K_WANTED, s.captureWanted)
            putInt(K_MOBILE_LIMIT_MB, s.mobileLimitMb)
            putBoolean(K_MOBILE_LIMIT_WARNING, s.mobileLimitWarning)
            putBoolean(K_WEEKLY_REPORT, s.weeklyReport)
            putLong(K_LAST_WEEKLY_REPORT, s.lastWeeklyReportAt)
            putInt(K_MOBILE_LIMIT_80_MONTH, s.mobileLimit80Month)
            putInt(K_MOBILE_LIMIT_100_MONTH, s.mobileLimit100Month)
            putBoolean(K_PCAP, s.pcapCapture)
            putString(K_DNS_MODE, s.dnsMode.name)
            putString(K_DOT_HOST, s.dotHost)
            if (s.ownLat != null && s.ownLon != null) {
                putFloat(K_OWN_LAT, s.ownLat.toFloat())
                putFloat(K_OWN_LON, s.ownLon.toFloat())
            } else {
                remove(K_OWN_LAT)
                remove(K_OWN_LON)
            }
        }.apply()
    }

    private companion object {
        const val K_MODE = "capture_mode"
        const val K_DNS = "upstream_dns"
        const val K_EXCLUDE_LAN = "exclude_lan"
        const val K_RETENTION = "retention_days"
        const val K_ALERTS = "new_country_alerts"
        const val K_ASK_NEW = "ask_new_connections"
        const val K_LINES = "show_lines"
        const val K_OWN_LOC = "own_location_ip"
        const val K_DOT_BYTES = "dot_size_bytes"
        const val K_BOOT = "start_on_boot"
        const val K_LIST_MODE = "list_mode"
        const val K_GEO_UPDATE = "geo_auto_update"
        const val K_ONBOARDING = "onboarding_done"
        const val K_WANTED = "capture_wanted"
        const val K_OWN_LAT = "own_lat"
        const val K_OWN_LON = "own_lon"
        const val K_MOBILE_LIMIT_MB = "mobile_limit_mb"
        const val K_MOBILE_LIMIT_WARNING = "mobile_limit_warning"
        const val K_WEEKLY_REPORT = "weekly_report"
        const val K_LAST_WEEKLY_REPORT = "last_weekly_report_at"
        const val K_MOBILE_LIMIT_80_MONTH = "mobile_limit_80_month"
        const val K_MOBILE_LIMIT_100_MONTH = "mobile_limit_100_month"
        const val K_PCAP = "pcap_capture"
        const val K_DNS_MODE = "dns_mode"
        const val K_DOT_HOST = "dot_host"
    }
}
