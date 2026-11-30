package org.netmap.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RuleEngineTest {
    private val monday10 = 4L * 86_400_000L + 10 * 3_600_000L // 1970-01-05, Montag 10:00 UTC

    private fun ctx(pkg: String = "a.b", ip: String = "1.2.3.4", cc: String? = "DE", dom: String? = null,
                    net: NetType = NetType.WIFI, fg: Boolean? = true, now: Long = monday10) =
        FlowContext(pkg, ip, cc, dom, net, fg, now, 0L)

    private fun rule(kind: RuleKind, target: String, action: RuleAction, id: Long = 1, build: (Rule) -> Rule = { it }) =
        build(Rule(id = id, kind = kind, target = target, action = action, createdAt = 0))

    @Test fun defaultsByMode() {
        assertEquals(RuleAction.ALLOW, RuleEngine(ListMode.BLOCKLIST).evaluate(emptyList(), ctx()).action)
        assertEquals(RuleAction.BLOCK, RuleEngine(ListMode.ALLOWLIST).evaluate(emptyList(), ctx()).action)
    }

    @Test fun fullAppBlock() {
        val r = rule(RuleKind.APP, "a.b", RuleAction.BLOCK)
        assertEquals(RuleAction.BLOCK, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(r), ctx()).action)
        assertEquals(RuleAction.ALLOW, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(r), ctx(pkg = "x.y")).action)
    }

    @Test fun specificityDomainBeatsAppAndBlockWinsTies() {
        val app = rule(RuleKind.APP, "a.b", RuleAction.BLOCK, 1)
        val dom = rule(RuleKind.DOMAIN, "example.org", RuleAction.ALLOW, 2)
        assertEquals(2L, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(app, dom), ctx(dom = "www.example.org")).ruleId)
        val a1 = rule(RuleKind.APP, "a.b", RuleAction.ALLOW, 3)
        assertEquals(RuleAction.BLOCK, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(a1, app), ctx()).action)
    }

    @Test fun netTypeAndDisabledAndExpired() {
        val mobile = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(netType = NetType.MOBILE) }
        assertEquals(RuleAction.ALLOW, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(mobile), ctx(net = NetType.WIFI)).action)
        assertEquals(RuleAction.BLOCK, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(mobile), ctx(net = NetType.MOBILE)).action)
        val off = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(enabled = false) }
        assertEquals(RuleAction.ALLOW, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(off), ctx()).action)
        val exp = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(expiresAt = monday10 - 1) }
        assertEquals(RuleAction.ALLOW, RuleEngine(ListMode.BLOCKLIST).evaluate(listOf(exp), ctx()).action)
    }

    @Test fun foregroundAndBackground() {
        val bgBlock = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(backgroundOnly = true) }
        val e = RuleEngine(ListMode.BLOCKLIST)
        assertEquals(RuleAction.BLOCK, e.evaluate(listOf(bgBlock), ctx(fg = false)).action)
        assertEquals(RuleAction.ALLOW, e.evaluate(listOf(bgBlock), ctx(fg = true)).action)
        assertEquals(RuleAction.ALLOW, e.evaluate(listOf(bgBlock), ctx(fg = null)).action)
        val fgBlock = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(foregroundOnly = true) }
        assertEquals(RuleAction.BLOCK, e.evaluate(listOf(fgBlock), ctx(fg = true)).action)
        assertEquals(RuleAction.ALLOW, e.evaluate(listOf(fgBlock), ctx(fg = null)).action)
    }

    @Test fun scheduleOverMidnightAndWeekday() {
        val night = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(scheduleStartMin = 22 * 60, scheduleEndMin = 6 * 60) }
        val e = RuleEngine(ListMode.BLOCKLIST)
        assertEquals(RuleAction.ALLOW, e.evaluate(listOf(night), ctx(now = monday10)).action)
        assertEquals(RuleAction.BLOCK, e.evaluate(listOf(night), ctx(now = monday10 + 13 * 3_600_000L)).action) // 23:00
        assertEquals(RuleAction.BLOCK, e.evaluate(listOf(night), ctx(now = monday10 - 7 * 3_600_000L)).action) // 03:00
        val tue = rule(RuleKind.APP, "a.b", RuleAction.BLOCK) { it.copy(scheduleStartMin = 0, scheduleEndMin = 1439, daysMask = 2) }
        assertEquals(RuleAction.ALLOW, e.evaluate(listOf(tue), ctx(now = monday10)).action) // Montag
        assertEquals(RuleAction.BLOCK, e.evaluate(listOf(tue), ctx(now = monday10 + 86_400_000L)).action) // Dienstag
    }
}
