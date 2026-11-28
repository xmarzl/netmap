package org.netmap.feature.map

import org.netmap.core.model.Place
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Räumlicher Index und Clustering der Orte – reine Logik ohne Android-Abhängigkeit (JVM-testbar).
 *
 * Beim [build] werden alle Orte einmalig in Web-Mercator-Pixelkoordinaten (ganzzahlige Zoomstufe)
 * in ein Zellraster ([cellPx]) einsortiert; jede Zelle ist direkt ein fertiges Cluster-Aggregat.
 * [visible] liefert danach nur die Cluster des sichtbaren Ausschnitts (+ Rand), indem es den
 * Zellbereich der Bounding Box nachschlägt – kein Frame läuft mehr über alle Orte.
 *
 * Eine Instanz wird von genau einem Thread genutzt; [build] erzeugt ein unveränderliches Objekt,
 * das threadsicher publiziert werden kann.
 */
class PlaceClusterEngine private constructor(
    val places: List<Place>,
    val zoom: Int,
    val cellPx: Double,
    private val sizeByBytes: Boolean,
    private val cells: HashMap<Long, Cluster>,
) {

    /** Ein Cluster = eine Rasterzelle: „lead“ (Ort mit den meisten Bytes/Einträgen) bestimmt Farbe und Lage. */
    class Cluster(
        val lead: Place,
        val members: List<Place>,
        val count: Int,
        val bytes: Long,
        val lat: Double,
        val lon: Double,
        /** Beschriftung (10 → „10“, 1234 → „1,2k“) – beim Build gebacken, kein String pro Frame. */
        val label: String,
        /** Grundradius ohne Dichte (Overlay multipliziert die Pixeldichte); 6–30. */
        val radiusPx: Float,
        /** Startzeit des Pulses in ms, 0 wenn kein Mitglied pulst. */
        val pulseStart: Long,
    )

    /**
     * Füllt [out] (wird geleert, wiederverwendbar) mit den Clustern im Kasten
     * (minLat/minLon unten links, maxLat/maxLon oben rechts) plus [marginPx] Rand.
     * Läuft nur über die betroffenen Zellen, nicht über alle Orte.
     */
    fun visible(
        minLat: Double, minLon: Double, maxLat: Double, maxLon: Double,
        marginPx: Double,
        out: MutableList<Cluster>,
    ) {
        out.clear()
        if (cells.isEmpty()) return
        val scale = worldSize(zoom)
        val maxCell = floor(scale / cellPx).toInt() - 1
        if (maxCell < 0) return
        val x0 = floor((mercX(minLon, scale) - marginPx) / cellPx).toInt().coerceIn(0, maxCell)
        val x1 = floor((mercX(maxLon, scale) + marginPx) / cellPx).toInt().coerceIn(0, maxCell)
        val y0 = floor((mercY(maxLat, scale) - marginPx) / cellPx).toInt().coerceIn(0, maxCell)
        val y1 = floor((mercY(minLat, scale) + marginPx) / cellPx).toInt().coerceIn(0, maxCell)
        for (cy in y0..y1) {
            for (cx in x0..x1) {
                cells[cellKey(cx, cy)]?.let(out::add)
            }
        }
    }

    companion object {
        /** Grundzelle in Mercator-Pixeln (Desktop-Pixel bei ganzzahliger Zoomstufe). */
        const val CELL = 44.0

        /** Gröbste Zellgröße, auf die „stärker clustern“ hochskalieren darf. */
        const val MAX_CELL = 44.0 * 16

        /** Obergrenze sichtbarer Punkte; darüber verdoppelt das Overlay die Zellgröße. */
        const val MAX_VISIBLE = 400

        /** Ab hier gilt die Liste als „groß“ und wird außerhalb des UI-Threads indiziert. */
        const val SYNC_LIMIT = 1000

        /** Leere Startinstanz (Zoom -1, damit der erste draw sofort baut). */
        val EMPTY = PlaceClusterEngine(emptyList(), -1, CELL, false, HashMap(0))

        internal fun worldSize(zoom: Int): Double = 256.0 * (1L shl zoom.coerceIn(0, 22))

        internal fun mercX(lon: Double, scale: Double): Double = (lon + 180.0) / 360.0 * scale

        internal fun mercY(lat: Double, scale: Double): Double {
            val s = sin(lat * PI / 180.0).coerceIn(-0.9999, 0.9999)
            return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * scale
        }

        internal fun cellKey(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)

        /** Identität eines Ortes für Pulses und „zuletzt gesehen“. */
        fun keyOf(p: Place): Long = (p.lat.toBits() * 31) xor p.lon.toBits()

        /**
         * Indiziert [places] bei Zoomstufe [zoom] mit Zellgröße [cellPx].
         * [pulses] bildet Ort-Keys (siehe [keyOf]) auf Pulse-Startzeiten; die früheste landet im Cluster.
         */
        fun build(
            places: List<Place>,
            zoom: Int,
            cellPx: Double,
            sizeByBytes: Boolean,
            pulses: Map<Long, Long>,
        ): PlaceClusterEngine {
            val scale = worldSize(zoom)
            val cells = HashMap<Long, Cluster>(places.size * 2)
            if (places.isEmpty()) return PlaceClusterEngine(places, zoom, cellPx, sizeByBytes, cells)
            val groups = HashMap<Long, MutableList<Place>>(places.size * 2)
            for (p in places) {
                val cx = floor(mercX(p.lon, scale) / cellPx).toInt()
                val cy = floor(mercY(p.lat, scale) / cellPx).toInt()
                groups.getOrPut(cellKey(cx, cy)) { ArrayList(2) }.add(p)
            }
            for ((k, members) in groups) {
                var lead = members[0]
                var best = if (sizeByBytes) lead.bytes else lead.count.toLong()
                var count = 0
                var bytes = 0L
                var pulse = Long.MAX_VALUE
                for (m in members) {
                    val v = if (sizeByBytes) m.bytes else m.count.toLong()
                    if (v > best) {
                        best = v
                        lead = m
                    }
                    count += m.count
                    bytes += m.bytes
                    pulses[keyOf(m)]?.let { if (it < pulse) pulse = it }
                }
                val v = if (sizeByBytes) log10(bytes.toDouble() + 1) * 2.4 else sqrt(count.toDouble()) * 1.6
                cells[k] = Cluster(
                    lead = lead,
                    members = members,
                    count = count,
                    bytes = bytes,
                    lat = lead.lat,
                    lon = lead.lon,
                    label = shortCount(count),
                    radiusPx = (6.0 + v).coerceIn(6.0, 30.0).toFloat(),
                    pulseStart = if (pulse == Long.MAX_VALUE) 0L else pulse,
                )
            }
            return PlaceClusterEngine(places, zoom, cellPx, sizeByBytes, cells)
        }

        /** 10 → „10“, 1234 → „1,2k“ (Locale wie Gerät), 2 000 000 → „2M“. */
        internal fun shortCount(n: Int): String = when {
            n < 1000 -> n.toString()
            n < 10_000 -> "%.1fk".format(n / 1000.0)
            n < 1_000_000 -> "${n / 1000}k"
            else -> "${n / 1_000_000}M"
        }
    }
}
