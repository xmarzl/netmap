package org.netmap.feature.map

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Typeface
import android.view.MotionEvent
import org.netmap.core.model.Place
import org.netmap.core.ui.appColor
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zeichnet alle Orte als Punkte (Farbe = häufigste App, Größe = Anzahl oder Datenmenge).
 * Beim Herauszoomen werden nahe Punkte pro ganzzahliger Zoomstufe zu Clustern zusammengefasst –
 * einmal pro Stufe und Datenstand, nicht pro Frame. Neue Verbindungen pulsieren kurz auf.
 */
class PlacesOverlay(
    private val density: Float,
    private val onPlacesTap: (List<Place>) -> Unit,
) : Overlay() {

    private class Cluster(val lead: Place, val members: List<Place>, val geo: GeoPoint, val count: Int, val bytes: Long)

    private var places: List<Place> = emptyList()
    private var clusters: List<Cluster> = emptyList()
    private var clusterZoom = -1
    private var initialized = false

    var sizeByBytes = false
        set(v) {
            field = v
            clusterZoom = -1
        }
    var showLines = false
    var origin: GeoPoint? = null

    private val lastSeen = HashMap<Long, Long>()
    private val pulseStart = HashMap<Long, Long>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0xFFFFFFFF.toInt()
    }
    private val pulse = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * density }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(2f * density, 0f, 0f, 0xAA000000.toInt())
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val originPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E88E5.toInt() }
    private val path = Path()
    private val pt = Point()
    private val pt2 = Point()
    private var dashPhase = 0f

    fun setPlaces(list: List<Place>, now: Long = System.currentTimeMillis()) {
        for (p in list) {
            val k = key(p)
            val prev = lastSeen[k]
            val isNew = if (prev == null) initialized && now - p.lastSeen < PULSE_WINDOW_MS else p.lastSeen > prev
            if (isNew) pulseStart[k] = now
            lastSeen[k] = p.lastSeen
        }
        initialized = true
        places = list
        clusterZoom = -1
    }

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = map.projection
        val z = floor(proj.zoomLevel).toInt()
        if (z != clusterZoom) {
            clusters = cluster(places, z)
            clusterZoom = z
        }
        val now = System.currentTimeMillis()
        var animate = false

        val o = origin
        if (showLines && o != null && clusters.isNotEmpty()) {
            proj.toPixels(o, pt)
            dashPhase = (dashPhase - 1.2f * density) % (24f * density)
            line.pathEffect = DashPathEffect(floatArrayOf(6f * density, 6f * density), dashPhase)
            for (cl in clusters) {
                proj.toPixels(cl.geo, pt2)
                val dx = (pt2.x - pt.x).toFloat()
                val dy = (pt2.y - pt.y).toFloat()
                val d = hypot(dx, dy)
                if (d < 4 * density) continue
                // Bogen: Kontrollpunkt senkrecht zur Verbindungslinie versetzt
                val mx = pt.x + dx / 2 - dy * 0.2f
                val my = pt.y + dy / 2 + dx * 0.2f
                path.reset()
                path.moveTo(pt.x.toFloat(), pt.y.toFloat())
                path.quadTo(mx, my, pt2.x.toFloat(), pt2.y.toFloat())
                line.color = (appColor(cl.lead.topPackage) and 0x00FFFFFF) or 0x99000000.toInt()
                c.drawPath(path, line)
            }
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 5f * density, originPaint)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 5f * density, ring)
            animate = true
        }

        for (cl in clusters) {
            proj.toPixels(cl.geo, pt)
            val r = radius(cl)
            val color = appColor(cl.lead.topPackage)
            for (m in cl.members) {
                val start = pulseStart[key(m)] ?: continue
                val t = (now - start) / PULSE_MS.toFloat()
                if (t >= 1f) {
                    pulseStart.remove(key(m))
                    continue
                }
                pulse.color = color
                pulse.alpha = ((1f - t) * 255).toInt()
                c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r + t * 22f * density, pulse)
                animate = true
                break
            }
            fill.color = (color and 0x00FFFFFF) or 0xE6000000.toInt()
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, fill)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, ring)
            if (r >= 9f * density) {
                c.drawText(shortCount(cl.count), pt.x.toFloat(), pt.y + label.textSize / 3, label)
            }
        }
        if (animate) map.postInvalidateOnAnimation()
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        val proj = map.projection
        var best: Cluster? = null
        var bestDist = Float.MAX_VALUE
        for (cl in clusters) {
            proj.toPixels(cl.geo, pt)
            val d = hypot(e.x - pt.x, e.y - pt.y)
            if (d <= radius(cl) + 10 * density && d < bestDist) {
                best = cl
                bestDist = d
            }
        }
        val hit = best ?: return false
        // Weit herausgezoomt: hineinzoomen. Sonst (z. B. mehrere Orte einer Stadt) direkt das Sheet.
        if (hit.members.size > 1 && proj.zoomLevel < ZOOM_IN_BELOW) {
            map.controller.animateTo(hit.geo, min(proj.zoomLevel + 2.5, map.maxZoomLevel), 400L)
        } else {
            onPlacesTap(hit.members)
        }
        return true
    }

    private fun radius(cl: Cluster): Float {
        val v = if (sizeByBytes) log10(cl.bytes.toDouble() + 1) * 2.4 else sqrt(cl.count.toDouble()) * 1.6
        return (6.0 + v).coerceIn(6.0, 30.0).toFloat() * density
    }

    private fun cluster(list: List<Place>, zoom: Int): List<Cluster> {
        if (list.isEmpty()) return emptyList()
        val scale = 256.0 * (1 shl zoom.coerceIn(0, 22))
        val cells = HashMap<Long, MutableList<Place>>()
        for (p in list) {
            val x = (p.lon + 180.0) / 360.0 * scale
            val s = sin(p.lat * PI / 180.0).coerceIn(-0.9999, 0.9999)
            val y = (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * scale
            val k = (floor(x / CELL).toLong() shl 32) or (floor(y / CELL).toLong() and 0xFFFFFFFFL)
            cells.getOrPut(k) { ArrayList(2) } += p
        }
        return cells.values.map { members ->
            val lead = members.maxBy { if (sizeByBytes) it.bytes else it.count.toLong() }
            Cluster(lead, members, GeoPoint(lead.lat, lead.lon), members.sumOf { it.count }, members.sumOf { it.bytes })
        }.sortedBy { it.count } // große zuletzt, also oben
    }

    private fun key(p: Place): Long = (p.lat.toBits() * 31) xor p.lon.toBits()

    private fun shortCount(n: Int): String = when {
        n < 1000 -> n.toString()
        n < 10_000 -> "%.1fk".format(n / 1000.0)
        n < 1_000_000 -> "${n / 1000}k"
        else -> "${n / 1_000_000}M"
    }

    private companion object {
        const val CELL = 44.0
        const val ZOOM_IN_BELOW = 6.0
        const val PULSE_MS = 1500L
        const val PULSE_WINDOW_MS = 10_000L
    }
}
