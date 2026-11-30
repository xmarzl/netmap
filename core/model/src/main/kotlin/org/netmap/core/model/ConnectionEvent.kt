package org.netmap.core.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Art des Protokolls eines Eintrags. DNS = aufgelöste Adresse (Phase 1), sonst echte Verbindung (Phase 2). */
enum class Protocol { DNS, TCP, UDP, ICMP }

/** Richtung aus Sicht des Handys. */
enum class Direction { OUTBOUND, INBOUND }

/** RESOLVED = nur DNS-Antwort; ACTIVE/CLOSED = Verbindungszustand; BLOCKED = von einer Regel gesperrt. */
enum class FlowStatus { RESOLVED, ACTIVE, CLOSED, BLOCKED }

/**
 * Ein Eintrag im Log: entweder eine DNS-Antwort (eine Zeile pro aufgelöster IP)
 * oder eine Verbindung (eine Zeile pro Fluss, wird bis zum Ende aktualisiert).
 */
@Entity(
    tableName = "events",
    indices = [
        Index("timestamp"),
        Index("packageName"),
        Index("countryCode"),
        Index(value = ["lat", "lon"]),
    ],
)
data class ConnectionEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Beginn (DNS: Zeit der Antwort) in ms seit 1970. */
    val timestamp: Long,
    val uid: Int,
    val packageName: String,
    val appLabel: String,
    val protocol: Protocol,
    val direction: Direction = Direction.OUTBOUND,
    val status: FlowStatus,
    /** Domain aus DNS-Antwort oder Verknüpfung IP → Domain. */
    val domain: String? = null,
    /** Servername aus TLS-ClientHello (SNI) oder HTTP-Host. */
    val sni: String? = null,
    /** Gegenstelle. */
    val ip: String,
    val port: Int = 0,
    val localPort: Int = 0,
    val bytesOut: Long = 0,
    val bytesIn: Long = 0,
    val durationMs: Long = 0,
    val countryCode: String? = null,
    val countryName: String? = null,
    val city: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    /** ALPN aus dem TLS-ClientHello (z. B. „h2,http/1.1“). */
    val alpn: String? = null,
    /** Erste Request-Zeile bei unverschlüsseltem HTTP (Methode, Pfad, Version), gekürzt auf 200 Zeichen. */
    val httpRequestLine: String? = null,
    /** Abgeleitete Verbindungsart, siehe [ConnectionKinds]. */
    val connectionKind: ConnectionKind? = null,
    /** Zweck laut Zielname, siehe [PurposeClassifier]. */
    val purpose: Purpose? = null,
    /** War das Display an (PowerManager.isInteractive beim Start)? null = unbekannt (alte Daten). */
    val screenOn: Boolean? = null,
    /** War die App sichtbar (Vordergrund)? null = unbekannt. */
    val appForeground: Boolean? = null,
    /** Lief die Verbindung über Mobilfunk? null = unbekannt (alte Daten). */
    val mobile: Boolean? = null,
) {
    /** Bester verfügbarer Name der Gegenstelle. */
    val displayHost: String get() = domain ?: sni ?: ip
    val totalBytes: Long get() = bytesOut + bytesIn
}
