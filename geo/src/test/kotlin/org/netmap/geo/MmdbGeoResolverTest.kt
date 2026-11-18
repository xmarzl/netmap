package org.netmap.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress

class MmdbGeoResolverTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun record(cc: String, en: String, de: String, city: String, lat: Double, lon: Double) = mapOf(
        "country" to mapOf("iso_code" to cc, "names" to mapOf("en" to en, "de" to de)),
        "city" to mapOf("names" to mapOf("en" to city)),
        "location" to mapOf("latitude" to lat, "longitude" to lon),
    )

    private fun db() = tmp.newFile("test.mmdb").also { f ->
        MmdbWriter().apply {
            insert("1.2.3.0/24", record("AU", "Australia", "Australien", "Brisbane", -27.47, 153.02))
            insert("9.9.9.0/24", record("CH", "Switzerland", "Schweiz", "Zurich", 47.37, 8.54))
            insert("2001:db8::/32", record("DE", "Germany", "Deutschland", "Berlin", 52.52, 13.40))
        }.write(f)
    }

    @Test
    fun resolvesIpv4AndIpv6() {
        MmdbGeoResolver(db(), language = "en").use { r ->
            val au = r.resolve(InetAddress.getByName("1.2.3.4"))!!
            assertEquals("AU", au.countryCode)
            assertEquals("Australia", au.countryName)
            assertEquals("Brisbane", au.city)
            assertEquals(-27.47, au.lat!!, 1e-9)
            assertEquals(153.02, au.lon!!, 1e-9)
            assertEquals("CH", r.resolve(InetAddress.getByName("9.9.9.9"))!!.countryCode)
            assertEquals("DE", r.resolve(InetAddress.getByName("2001:db8::abcd"))!!.countryCode)
            assertEquals("DBIP-City-Lite-Test", r.databaseType)
        }
    }

    @Test
    fun prefersDeviceLanguage() {
        MmdbGeoResolver(db(), language = "de").use { r ->
            assertEquals("Australien", r.resolve(InetAddress.getByName("1.2.3.4"))!!.countryName)
            // Stadt nur auf Englisch vorhanden → Rückfall
            assertEquals("Brisbane", r.resolve(InetAddress.getByName("1.2.3.4"))!!.city)
        }
    }

    @Test
    fun unknownAddressGivesNull() {
        MmdbGeoResolver(db()).use { r ->
            assertNull(r.resolve(InetAddress.getByName("8.8.8.8")))
            assertNull(r.resolve(InetAddress.getByName("10.0.0.1")))
        }
    }

    @Test(expected = Exception::class)
    fun corruptFileThrowsOnOpen() {
        val f = tmp.newFile("bad.mmdb")
        f.writeBytes(ByteArray(100) { 7 })
        MmdbGeoResolver(f)
    }

    @Test
    fun opensAfterRoundTripOfManyLookups() {
        MmdbGeoResolver(db()).use { r ->
            var hits = 0
            for (i in 0 until 256) if (r.resolve(InetAddress.getByName("1.2.3.$i")) != null) hits++
            assertEquals(256, hits)
            assertTrue(r.resolve(InetAddress.getByName("1.2.4.0")) == null)
        }
    }
}
