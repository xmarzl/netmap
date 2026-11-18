package org.netmap.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.core.data.repo.QueryArgs
import org.netmap.core.model.EventFilter
import org.netmap.core.model.LogScope
import org.netmap.core.model.TimeRange

class QueryArgsTest {
    @Test
    fun escapesLikeWildcards() {
        assertEquals("", QueryArgs.likePattern("   "))
        assertEquals("%google%", QueryArgs.likePattern(" google "))
        assertEquals("%100\\%\\_a\\\\b%", QueryArgs.likePattern("100%_a\\b"))
    }

    @Test
    fun mapsFilterAndScope() {
        val now = 10_000_000L
        val f = EventFilter(apps = setOf("a", "b"), countries = emptySet(), range = TimeRange.HOUR, query = "x")
        val q = QueryArgs.of(f, LogScope.Area(1.5, 1.5, 2.5, 2.5), now)
        assertEquals(now - 3_600_000L, q.since)
        assertFalse(q.allApps)
        assertEquals(setOf("a", "b"), q.apps.toSet())
        assertTrue(q.allCountries)
        assertTrue(q.hasArea)
        assertEquals(1.5, q.minLat, 0.0)
        assertEquals(null, q.scopeApp)
        val all = QueryArgs.of(EventFilter(), LogScope.Country("DE"), now)
        assertEquals(0L, all.since)
        assertEquals("DE", all.scopeCountry)
        assertFalse(all.hasArea)
    }
}
