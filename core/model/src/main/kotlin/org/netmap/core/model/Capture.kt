package org.netmap.core.model

/** DNS = Phase 1 (nur DNS läuft durchs VPN), FULL = Phase 2 (aller Verkehr, Userspace-Stack). */
enum class CaptureMode { DNS, FULL }

/** Weg für DNS-Anfragen an den virtuellen DNS-Server: klassisch UDP oder verschlüsselt über TLS. */
enum class DnsMode { UDP, DOT }

sealed interface CaptureState {
    data object Stopped : CaptureState
    data object Starting : CaptureState
    data class Running(val mode: CaptureMode, val since: Long) : CaptureState
    data class Failed(val reason: String) : CaptureState
    /** Vom System oder einem anderen VPN entzogen. */
    data object Revoked : CaptureState

    val isRunning: Boolean get() = this is Running || this is Starting
}

/** Laufzeitwerte der Erfassung (für Einstellungen → Leistung und die Benachrichtigung). */
data class CaptureStats(
    val packetsFromApps: Long = 0,
    val packetsToApps: Long = 0,
    val bytesFromApps: Long = 0,
    val bytesToApps: Long = 0,
    val activeFlows: Int = 0,
    val totalFlows: Long = 0,
    val dnsAnswers: Long = 0,
    val eventsStored: Long = 0,
    val cpuTimeMs: Long = 0,
    val startedAt: Long = 0,
)
