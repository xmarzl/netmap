package org.netmap.core.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.netmap.core.data.repo.CountryNovelty
import org.netmap.core.data.repo.RoomEventRepository
import org.netmap.core.model.PlaceAppStat
import org.netmap.core.model.toPlaces

class RepositoryTest {
    private val dao = FakeEventDao()
    private val repo = RoomEventRepository(db = null, dao = dao)

    @Test
    fun countryNovelty() = runTest {
        assertEquals(CountryNovelty.FIRST_OF_APP, repo.markAppCountry("a", "DE", 1))
        assertEquals(CountryNovelty.KNOWN, repo.markAppCountry("a", "DE", 2))
        assertEquals(CountryNovelty.NEW_FOR_APP, repo.markAppCountry("a", "US", 3))
        assertEquals(CountryNovelty.FIRST_OF_APP, repo.markAppCountry("b", "US", 4))
    }

    @Test
    fun clearRemovesEventsAndCountries() = runTest {
        repo.markAppCountry("a", "DE", 1)
        repo.clear()
        assertEquals(CountryNovelty.FIRST_OF_APP, repo.markAppCountry("a", "DE", 2))
    }

    @Test
    fun placesGroupAppsAndPickDominantColor() {
        val rows = listOf(
            PlaceAppStat(1.0, 2.0, "A", "DE", "Germany", "app.one", "One", 3, 100, 10),
            PlaceAppStat(1.0, 2.0, "A", "DE", "Germany", "app.two", "Two", 9, 50, 20),
            PlaceAppStat(5.0, 6.0, null, "US", null, "app.one", "One", 1, 1, 5),
        )
        val places = rows.toPlaces().sortedBy { it.lat }
        assertEquals(2, places.size)
        assertEquals(12, places[0].count)
        assertEquals(150L, places[0].bytes)
        assertEquals("app.two", places[0].topPackage)
        assertEquals(20L, places[0].lastSeen)
        assertEquals(2, places[0].apps)
    }
}
