package org.netmap.core.data.repo

import org.junit.Assert.assertEquals
import org.junit.Test
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind

class BlocklistParserTest {
    @Test fun formats() {
        val txt = "# Kommentar\n! AdBlock\n0.0.0.0 ads.example.com\n127.0.0.1 localhost\nplain.example.net\n||tracker.example.org^\nads.example.com\n"
        val rules = BlocklistParser.parse(txt)
        assertEquals(setOf("ads.example.com", "plain.example.net", "tracker.example.org"), rules.map { it.target }.toSet())
        assertEquals(true, rules.all { it.kind == RuleKind.DOMAIN && it.action == RuleAction.BLOCK })
    }
}
