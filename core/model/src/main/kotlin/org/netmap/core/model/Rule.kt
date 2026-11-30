package org.netmap.core.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Worauf sich eine Sperr-Regel bezieht. */
enum class RuleKind { APP, IP, COUNTRY, DOMAIN }

/** Was eine passende Regel tut. */
enum class RuleAction { ALLOW, BLOCK }

/** Netzart, auf die eine Regel beschränkt ist. */
enum class NetType { ANY, WIFI, MOBILE }

/** Grundmodus des Regelwerks: Standard erlauben oder Standard sperren. */
enum class ListMode { BLOCKLIST, ALLOWLIST }

/** Wochentage, an denen eine Regel mit Zeitplan gilt (Bits: Mo=1 … So=64). */
object DaysMask {
    const val MONDAY = 1
    const val TUESDAY = 2
    const val WEDNESDAY = 4
    const val THURSDAY = 8
    const val FRIDAY = 16
    const val SATURDAY = 32
    const val SUNDAY = 64
    const val ALL_DAYS = 127
}

/**
 * Eine Sperr-Regel. Tabelle `rules`, Version 3.
 * target ist je nach kind: Paketname, IP, Ländercode oder Domain-Suffix.
 */
@Entity(tableName = "rules")
data class Rule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: RuleKind,
    val target: String,
    val action: RuleAction,
    val netType: NetType = NetType.ANY,
    /** Nur sperren/erlauben, wenn die App sichtbar ist. */
    val foregroundOnly: Boolean = false,
    /** Nur wenn die App NICHT sichtbar ist (z. B. „im Hintergrund sperren“). Sichtbarkeit unbekannt → Regel gilt nicht. */
    val backgroundOnly: Boolean = false,
    /** Minuten ab 0 Uhr; beide null = immer. Fenster darf über Mitternacht gehen. */
    val scheduleStartMin: Int? = null,
    val scheduleEndMin: Int? = null,
    /** Bits Mo=1 … So=64, Standard alle Tage. */
    val daysMask: Int = DaysMask.ALL_DAYS,
    val enabled: Boolean = true,
    /** Ablauf in ms seit 1970, null = nie. */
    val expiresAt: Long? = null,
    val createdAt: Long,
    val note: String? = null,
)

/** Umgebungsdaten eines Flows, die die Regelentscheidung braucht. */
data class FlowContext(
    val packageName: String,
    val ip: String,
    val countryCode: String?,
    val domain: String?,
    val netType: NetType,
    /** Ist die App gerade sichtbar? null = unbekannt. */
    val foreground: Boolean?,
    val nowMillis: Long,
    /** Versatz der lokalen Zeitzone in ms (für Zeitplan und Wochentag). */
    val zoneOffsetMillis: Long,
)

/** Ergebnis der Regelprüfung. */
data class Verdict(
    val action: RuleAction,
    val ruleId: Long? = null,
)
