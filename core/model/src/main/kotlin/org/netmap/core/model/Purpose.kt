package org.netmap.core.model

/**
 * Zweck einer Verbindung laut Zielname (Suffix-Regeln, siehe [PurposeClassifier] und purposes.tsv).
 */
enum class Purpose { ADVERTISING, TRACKER, ANALYTICS, UPDATE, CLOUD, OTHER }

/**
 * Ordnet Zielnamen (TLS-SNI oder DNS-Name) einen [Purpose] zu. Reines Kotlin, keine Android-Abhängigkeit.
 *
 * Regeln kommen aus einer TSV-Datei (app/src/main/assets/purposes.tsv) mit Zeilen `suffix<TAB>kategorie`.
 * Passend ist die längste Regel, deren Suffix den Namen ganz am Ende bildet (`name == suffix`
 * oder `name endet mit ".suffix"`). Unbekannte oder fehlende Namen ergeben [Purpose.OTHER].
 */
class PurposeClassifier private constructor(
    private val rules: List<Pair<String, Purpose>>,
) {
    /** Letzte Ergebnisse, dieselben Namen kommen sehr häufig vor. */
    private val cache = object : LinkedHashMap<String, Purpose>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Purpose>?) = size > 2048
    }

    fun classify(name: String?): Purpose {
        if (name.isNullOrBlank()) return Purpose.OTHER
        val n = name.trim().trimEnd('.').lowercase()
        if (n.isEmpty()) return Purpose.OTHER
        cache[n]?.let { return it }
        var result = Purpose.OTHER
        for ((suffix, purpose) in rules) {
            if (n == suffix || n.endsWith(".$suffix")) {
                result = purpose
                break
            }
        }
        cache[n] = result
        return result
    }

    companion object {
        val EMPTY = PurposeClassifier(emptyList())

        /** Kürzel in der TSV → Kategorie. Englisch und Deutsch erlaubt. */
        fun parseCategory(key: String): Purpose? = when (key.trim().lowercase()) {
            "advertising", "ads", "werbung" -> Purpose.ADVERTISING
            "tracker", "tracking" -> Purpose.TRACKER
            "analytics", "analyse" -> Purpose.ANALYTICS
            "update", "aktualisierung" -> Purpose.UPDATE
            "cloud" -> Purpose.CLOUD
            "other", "sonstiges" -> Purpose.OTHER
            else -> null
        }

        /**
         * Liest Regelzeilen `suffix<TAB>kategorie`. Leerzeilen und `#`-Kommentare entfallen,
         * unbekannte Kategorien übersprungen. Die längste Regel gewinnt, deshalb nach Länge sortiert.
         */
        fun fromTsv(content: String): PurposeClassifier {
            val rules = ArrayList<Pair<String, Purpose>>(600)
            for (line in content.lineSequence()) {
                val l = line.trim()
                if (l.isEmpty() || l.startsWith("#")) continue
                val tab = l.indexOf('\t')
                if (tab <= 0) continue
                val suffix = l.substring(0, tab).trim().trimEnd('.').lowercase()
                val purpose = parseCategory(l.substring(tab + 1)) ?: continue
                if (suffix.isNotEmpty()) rules += suffix to purpose
            }
            return PurposeClassifier(rules.sortedByDescending { it.first.length })
        }
    }
}
