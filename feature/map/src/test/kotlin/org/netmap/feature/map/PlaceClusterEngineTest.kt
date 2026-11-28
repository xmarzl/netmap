package org.netmap.feature.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.netmap.core.model.Place

/**
 * Tests für die reine Cluster-/Index-Logik (keine Android-Abhängigkeit).
 * Zentrale Abnahme: 10.000 erfundene Orte, Ausschnitt-Abfrage unter 5 ms auf der JVM.
 */
class PlaceClusterEngineTest {

    /** Deterministisch „erfundene“ Orte über die ganze Welt verteilt. */
    private fun place(i: Int): Place = Place(
        lat = -60.0 + 120.0 * ((i * 37) % 1000) / 999.0,
        lon = -170.0 + 340.0 * ((i * 61 + i / 1000) % 1000) / 999.0,
        city = "Stadt $i",
        countryCode = "T",
        countryName = "Testland",
        count = 1 + i % 7,
        bytes = (i % 100).toLong() * 1000,
        lastSeen = 1_000_000L + i,
        topPackage = "app" + i % 20,
        apps = 1 + i % 3,
    )

    private fun places(n: Int): List<Place> = (0 until n).map(::place)

    @Test
    fun `jeder Ort landet in genau einem Cluster und Summen stimmen`() {
        val list = places(1000)
        val engine = PlaceClusterEngine.build(list, zoom = 4, cellPx = PlaceClusterEngine.CELL, sizeByBytes = false, pulses = emptyMap())
        val out = ArrayList<PlaceClusterEngine.Cluster>()
        engine.visible(-90.0, -180.0, 90.0, 180.0, 0.0, out)
        assertEquals(list.size, out.sumOf { it.members.size })
        assertEquals(list.sumOf { it.count }, out.sumOf { it.count })
        assertEquals(list.sumOf { it.bytes }, out.sumOf { it.bytes })
        // Jeder Ort genau einmal
        val seen = HashSet<Long>(list.size)
        for (cl in out) for (m in cl.members) assertTrue(seen.add(PlaceClusterEngine.keyOf(m)))
    }

    @Test
    fun `Ausschnitt enthaelt Orte im Kasten und nichts weit ausserhalb`() {
        val list = places(4000)
        val engine = PlaceClusterEngine.build(list, zoom = 6, cellPx = PlaceClusterEngine.CELL, sizeByBytes = false, pulses = emptyMap())
        val out = ArrayList<PlaceClusterEngine.Cluster>()
        engine.visible(40.0, 0.0, 60.0, 30.0, 100.0, out)
        assertTrue(out.isNotEmpty())
        val margin = 100.0 + PlaceClusterEngine.CELL
        val scale = PlaceClusterEngine.worldSize(6)
        for (cl in out) {
            // Cluster-Mitte im erweiterten Kasten (Zellraster + Rand)
            val cx = PlaceClusterEngine.mercX(cl.lon, scale)
            val cy = PlaceClusterEngine.mercY(cl.lat, scale)
            val mx0 = PlaceClusterEngine.mercX(0.0, scale) - margin
            val mx1 = PlaceClusterEngine.mercX(30.0, scale) + margin
            val my0 = PlaceClusterEngine.mercY(60.0, scale) - margin
            val my1 = PlaceClusterEngine.mercY(40.0, scale) + margin
            assertTrue(cx in mx0..mx1)
            assertTrue(cy in my0..my1)
        }
        // Umgekehrt: jeder Ort weit genug im Kasten ist sichtbar.
        val inner = list.filter { it.lat in 45.0..55.0 && it.lon in 5.0..25.0 }
        val visibleKeys = out.flatMap { c -> c.members.map(PlaceClusterEngine::keyOf) }.toHashSet()
        for (p in inner) assertTrue("fehlte: ${p.lat}/${p.lon}", visibleKeys.contains(PlaceClusterEngine.keyOf(p)))
    }

    @Test
    fun `Abfrage mit 10_000 Orten unter 5 ms`() {
        val list = places(10_000)
        val engine = PlaceClusterEngine.build(list, zoom = 5, cellPx = PlaceClusterEngine.CELL, sizeByBytes = true, pulses = emptyMap())
        val out = ArrayList<PlaceClusterEngine.Cluster>()
        // typischer Kartenausschnitt (Westeuropa) + Rand
        var worst = 0L
        // Warmup (JIT)
        for (i in 0 until 3) engine.visible(41.0, -6.0, 55.0, 16.0, 100.0, out)
        for (i in 0 until 10) {
            val t0 = System.nanoTime()
            engine.visible(41.0, -6.0, 55.0, 16.0, 100.0, out)
            val dt = System.nanoTime() - t0
            if (dt > worst) worst = dt
        }
        assertTrue("Ausschnitt-Abfrage zu langsam: ${worst / 1_000_000.0} ms", worst < 5_000_000L)
        // Sinnprobe: der Ausschnitt enthält Cluster
        assertTrue(out.isNotEmpty())
    }

    @Test
    fun `grobere Zellen fassen zusammen, Summen bleiben gleich`() {
        val list = places(2000)
        val fine = PlaceClusterEngine.build(list, 5, PlaceClusterEngine.CELL, false, emptyMap())
        val coarse = PlaceClusterEngine.build(list, 5, PlaceClusterEngine.CELL * 8, false, emptyMap())
        val outFine = ArrayList<PlaceClusterEngine.Cluster>()
        val outCoarse = ArrayList<PlaceClusterEngine.Cluster>()
        fine.visible(-90.0, -180.0, 90.0, 180.0, 0.0, outFine)
        coarse.visible(-90.0, -180.0, 90.0, 180.0, 0.0, outCoarse)
        assertTrue(outFine.size > outCoarse.size)
        assertTrue(outCoarse.isNotEmpty())
        assertEquals(list.size, outCoarse.sumOf { it.members.size })
        assertEquals(list.sumOf { it.count }, outCoarse.sumOf { it.count })
    }

    @Test
    fun `Pulse fruehester Start ist im Cluster gebacken`() {
        // Zwei Orte fast an derselben Stelle (teilen sicher eine Rasterzelle) plus eins weit weg.
        val near1 = place(0).copy(lat = 20.0, lon = 10.0)
        val near2 = place(1).copy(lat = 20.001, lon = 10.0)
        val far = place(2).copy(lat = -40.0, lon = 120.0)
        val list = listOf(near1, near2, far)
        val pulses = HashMap<Long, Long>()
        pulses[PlaceClusterEngine.keyOf(near1)] = 5_000L
        pulses[PlaceClusterEngine.keyOf(near2)] = 9_000L
        pulses[PlaceClusterEngine.keyOf(far)] = 9_000L
        val engine = PlaceClusterEngine.build(list, 3, PlaceClusterEngine.CELL, false, pulses)
        val out = ArrayList<PlaceClusterEngine.Cluster>()
        engine.visible(-90.0, -180.0, 90.0, 180.0, 0.0, out)
        val withPulse = out.filter { it.pulseStart != 0L }
        assertEquals(2, withPulse.size)
        val nearCluster = out.first { it.members.size == 2 }
        assertEquals(5_000L, nearCluster.pulseStart) // frühester Start gewinnt
        assertTrue(nearCluster.members.contains(near1) && nearCluster.members.contains(near2))
        assertEquals(1, out.count { it.members.contains(near1) })
        // ohne Pulse: kein Cluster mit Startzeit
        val plain = PlaceClusterEngine.build(list, 3, PlaceClusterEngine.CELL, false, emptyMap())
        val out2 = ArrayList<PlaceClusterEngine.Cluster>()
        plain.visible(-90.0, -180.0, 90.0, 180.0, 0.0, out2)
        assertTrue(out2.all { it.pulseStart == 0L })
    }

    @Test
    fun `Label und Radius entsprechen den Werten des Clusters`() {
        val list = places(3000)
        val engine = PlaceClusterEngine.build(list, 4, PlaceClusterEngine.CELL, false, emptyMap())
        val out = ArrayList<PlaceClusterEngine.Cluster>()
        engine.visible(-90.0, -180.0, 90.0, 180.0, 0.0, out)
        for (cl in out) {
            assertTrue(cl.count > 0)
            assertTrue(cl.radiusPx >= 6f && cl.radiusPx <= 30f)
            if (cl.count < 1000) assertEquals(cl.count.toString(), cl.label)
            if (cl.count >= 1000 && cl.count < 1_000_000) assertTrue(cl.label.endsWith("k") || cl.label.contains(","))
        }
    }
}
