package org.netmap.core.model

/**
 * Lesbare Verbindungsart, abgeleitet aus Protokoll, Port und Erkennung (SNI/ALPN/HTTP).
 * Gespeichert als Spalte `connectionKind` (Name des Enum-Werts) und zusätzlich hier ableitbar,
 * damit alte Zeilen ohne gespeicherte Art dasselbe Etikett zeigen.
 */
enum class ConnectionKind { HTTPS, QUIC, HTTP, DNS, DNS_TLS, PUSH, NTP, MAIL, TCP, UDP, ICMP }

/**
 * Ableitung der Verbindungsart aus Protokoll und Port. Reines Kotlin, kein Android.
 *
 * Regeln (siehe Auftrag):
 * 443/TCP = HTTPS (TLS), 443/UDP = QUIC/HTTP3, 80/TCP = HTTP unverschlüsselt, 53 = DNS,
 * 853 = DNS über TLS, 5228 = Push (Google), 123/UDP = Zeit (NTP),
 * 993/587/465/143 = Mail, sonst „TCP <Port>“ bzw. „UDP <Port>“.
 */
object ConnectionKinds {

    private val MAIL_PORTS = setOf(993, 587, 465, 143)

    fun of(protocol: Protocol, port: Int): ConnectionKind = when (protocol) {
        Protocol.DNS -> ConnectionKind.DNS
        Protocol.ICMP -> ConnectionKind.ICMP
        Protocol.TCP -> when (port) {
            443 -> ConnectionKind.HTTPS
            80 -> ConnectionKind.HTTP
            53 -> ConnectionKind.DNS
            853 -> ConnectionKind.DNS_TLS
            5228 -> ConnectionKind.PUSH
            in MAIL_PORTS -> ConnectionKind.MAIL
            else -> ConnectionKind.TCP
        }
        Protocol.UDP -> when (port) {
            443 -> ConnectionKind.QUIC
            53 -> ConnectionKind.DNS
            853 -> ConnectionKind.DNS_TLS
            123 -> ConnectionKind.NTP
            in MAIL_PORTS -> ConnectionKind.MAIL
            else -> ConnectionKind.UDP
        }
    }

    /** Verschlüsselte Arten (für den Hinweis auf der Ereignis-Detailseite). */
    val ENCRYPTED: Set<ConnectionKind> = setOf(ConnectionKind.HTTPS, ConnectionKind.QUIC, ConnectionKind.DNS_TLS)
}
