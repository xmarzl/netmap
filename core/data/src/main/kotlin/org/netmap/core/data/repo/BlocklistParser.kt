package org.netmap.core.data.repo

import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind

/**
 * Reiner Parser für Listen-Import (kein Android).
 * Erkennt Hosts-Format („0.0.0.0 domain“), reine Domain-Zeilen und AdBlock-Zeilen (`||domain^`).
 * Kommentare (#, !) und Leerzeilen werden übersprungen. Ergebnis: DOMAIN-Regeln mit BLOCK,
 * doppelte Ziele entfernt, höchstens [MAX_RULES].
 */
object BlocklistParser {

    const val MAX_RULES = 200_000

    fun parse(text: String): List<Rule> {
        val createdAt = System.currentTimeMillis()
        val targets = LinkedHashSet<String>()
        for (raw in text.lineSequence()) {
            if (targets.size >= MAX_RULES) break
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
            val domain = extractDomain(line) ?: continue
            val normalized = domain.trimEnd('.').lowercase()
            if (normalized.isEmpty() || !normalized.contains('.')) continue
            targets.add(normalized)
        }
        return targets.take(MAX_RULES).map { domain ->
            Rule(
                kind = RuleKind.DOMAIN,
                target = domain,
                action = RuleAction.BLOCK,
                createdAt = createdAt,
            )
        }
    }

    private fun extractDomain(line: String): String? {
        val s = line
        // AdBlock: ||domain^
        if (s.startsWith("||")) {
            return s.removePrefix("||").substringBefore('^').substringBefore('$')
                .substringBefore('/').trim().takeIf { it.isNotBlank() }
        }
        // Hosts-Format: „0.0.0.0 domain“ (auch mehrere Hostnamen hintereinander, nimm alle).
        val parts = s.split(Regex("\\s+"))
        if (parts.size >= 2 && isIp(parts[0])) {
            return parts[1].takeIf { it.isNotBlank() }
        }
        // Reine Domain-Zeile.
        val only = parts[0]
        return only.takeIf { !isIp(it) || parts.size == 1 }
    }

    private fun isIp(s: String): Boolean = s.all { it.isDigit() || it == '.' || it == ':' }
}
