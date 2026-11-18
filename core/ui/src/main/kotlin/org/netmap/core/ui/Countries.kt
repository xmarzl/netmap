package org.netmap.core.ui

import org.netmap.core.model.UNKNOWN_COUNTRY
import java.util.Locale

/** Flaggen-Emoji aus ISO-3166-Code (Regional Indicator Symbols). Unbekannt → Globus. */
fun countryFlag(code: String?): String {
    if (code == null || code.length != 2 || code == UNKNOWN_COUNTRY) return "🌐"
    val c = code.uppercase(Locale.ROOT)
    if (!c[0].isLetter() || !c[1].isLetter()) return "🌐"
    val first = Character.codePointAt(c, 0) - 'A'.code + 0x1F1E6
    val second = Character.codePointAt(c, 1) - 'A'.code + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

/** Ländername in der Sprache des Geräts, sonst der Name aus der GeoIP-Datenbank. */
fun countryDisplayName(code: String?, fallback: String?, unknown: String): String {
    if (code == null || code == UNKNOWN_COUNTRY) return fallback ?: unknown
    val name = runCatching { Locale.Builder().setRegion(code).build().displayCountry }.getOrNull()
    return name?.takeIf { it.isNotBlank() && it != code } ?: fallback ?: code
}
