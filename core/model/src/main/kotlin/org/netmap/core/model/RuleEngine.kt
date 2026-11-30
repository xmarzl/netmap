package org.netmap.core.model

import java.util.concurrent.TimeUnit

/**
 * Reine Entscheidungslogik für Sperr-Regeln (kein Android).
 *
 * Vorrang: spezifischste Regel gewinnt in der Reihenfolge DOMAIN > IP > APP > COUNTRY.
 * Bei Gleichstand gewinnt BLOCK. Ohne passende Regel gilt der Listenmodus
 * (BLOCKLIST = erlauben, ALLOWLIST = sperren).
 */
class RuleEngine(private val mode: ListMode) {

    fun evaluate(rules: List<Rule>, ctx: FlowContext): Verdict {
        var best: Rule? = null
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.expiresAt != null && rule.expiresAt <= ctx.nowMillis) continue
            if (!appliesTo(rule, ctx)) continue
            val current = best
            if (current == null || beats(rule, current)) best = rule
        }
        val winner = best
            ?: return Verdict(if (mode == ListMode.BLOCKLIST) RuleAction.ALLOW else RuleAction.BLOCK, null)
        return Verdict(winner.action, winner.id)
    }

    /** Spezifischer gewinnt; bei gleicher Spezifität schlägt BLOCK ALLOW. */
    private fun beats(candidate: Rule, current: Rule): Boolean {
        val p = precedence(candidate.kind)
        val pc = precedence(current.kind)
        return when {
            p > pc -> true
            p < pc -> false
            else -> candidate.action == RuleAction.BLOCK && current.action != RuleAction.BLOCK
        }
    }

    /** Spezifität: DOMAIN > IP > APP > COUNTRY. */
    private fun precedence(kind: RuleKind): Int = when (kind) {
        RuleKind.DOMAIN -> 3
        RuleKind.IP -> 2
        RuleKind.APP -> 1
        RuleKind.COUNTRY -> 0
    }

    private fun appliesTo(rule: Rule, ctx: FlowContext): Boolean {
        // Netzart: ANY passt immer.
        if (rule.netType != NetType.ANY && rule.netType != ctx.netType) return false
        // Sichtbarkeit: foregroundOnly gilt nur, wenn die App sichtbar ist; unbekannt → Regel gilt nicht.
        if (rule.foregroundOnly && ctx.foreground != true) return false
        if (rule.backgroundOnly && ctx.foreground != false) return false
        // Ziel je Art.
        val matched = when (rule.kind) {
            RuleKind.APP -> rule.target == ctx.packageName
            RuleKind.IP -> rule.target == ctx.ip
            RuleKind.COUNTRY -> ctx.countryCode != null && rule.target == ctx.countryCode
            RuleKind.DOMAIN -> ctx.domain != null && domainMatches(ctx.domain, rule.target)
        }
        if (!matched) return false
        return scheduleActive(rule, ctx.nowMillis, ctx.zoneOffsetMillis)
    }

    /** Domain passt wie bei PurposeClassifier: Suffix bildet den Namen ganz am Ende (`name == suffix` oder `name.endsWith(".suffix")`). */
    private fun domainMatches(name: String, suffix: String): Boolean {
        val n = name.trimEnd('.').lowercase()
        val s = suffix.trimEnd('.').lowercase()
        return n == s || n.endsWith(".$s")
    }

    /** Zeitplan: null-Zeiten = immer; sonst Minute des Tages und Wochentag prüfen. Fenster darf über Mitternacht gehen. */
    private fun scheduleActive(rule: Rule, nowMillis: Long, zoneOffsetMillis: Long): Boolean {
        val start = rule.scheduleStartMin ?: return true
        val end = rule.scheduleEndMin ?: return true
        val local = nowMillis + zoneOffsetMillis
        val days = Math.floorDiv(local, TimeUnit.DAYS.toMillis(1))
        val minutesOfDay = Math.floorMod(local, TimeUnit.DAYS.toMillis(1)) / 60_000L
        val nowMin = minutesOfDay.toInt()
        val dayBit = 1 shl (((days + 3) % 7).toInt()) // 1970-01-01 war Donnerstag → Mo=Bit 0 … So=Bit 6
        if (rule.daysMask and dayBit == 0) return false
        return if (start <= end) nowMin in start until end else nowMin >= start || nowMin < end
    }

    /** Komplettsperre einer App: APP-Regel, BLOCK, netType ANY, ohne Zeitplan. */
    fun isFullAppBlock(rule: Rule): Boolean =
        rule.kind == RuleKind.APP && rule.action == RuleAction.BLOCK &&
            rule.netType == NetType.ANY && rule.scheduleStartMin == null && rule.scheduleEndMin == null
}
