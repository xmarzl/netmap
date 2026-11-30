package org.netmap.feature.map

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import org.netmap.core.model.Place
import org.netmap.core.model.Purpose
import org.netmap.core.ui.appColor
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Zeichnet die Orte als Punkte (Farbe = häufigste App, Größe = Anzahl oder Datenmenge).
 * Die Cluster- und Index-Logik steckt in [PlaceClusterEngine] (rein, JVM-testbar):
 *
 *  – Pro Frame werden nur die Cluster des sichtbaren Ausschnitts + Rand gezeichnet
 *    (Raster-Lookup), nie alle Orte.
 *  – Bei großen Ortslisten baut ein Hintergrund-Thread den Index; das Ergebnis wird
 *    atomar (volatile) übernommen. Kleine Listen bauen synchron.
 *  – Neue Daten werden höchstens alle [REBUILD_MS] ms eingebaut (Drossel).
 *  – Mehr als [PlaceClusterEngine.MAX_VISIBLE] sichtbare Punkte: die Zellgröße
 *    („stärker clustern“) wird verdoppelt – ebenfalls gedrosselt.
 *  – Linien und Pulse nur für sichtbare Punkte; höchstens [MAX_PULSES] Pulse gleichzeitig.
 *  – Keine Objekt-Allokation pro Frame: Paints, Path, Points, GeoPoint und die
 *    sichtbare Liste werden wiederverwendet, Labels sind im Cluster gebacken.
 */
class PlacesOverlay(
    private val density: Float,
    private val onPlacesTap: (List<Place>) -> Unit,
) : Overlay() {

    /** Bauauftrag für den Hintergrund-Thread (unveränderlich). */
    private class BuildRequest(
        val places: List<Place>,
        val zoom: Int,
        val cellPx: Double,
        val sizeByBytes: Boolean,
        val pulses: Map<Long, Long>,
    )

    private var places: List<Place> = emptyList()
    private var uiEngine = PlaceClusterEngine.EMPTY
    private var pendingData: List<Place>? = null
    private var pendingSizeByBytes = false
    private var lastDataBuildAt = 0L
    private var lastAdaptAt = 0L

    var sizeByBytes = false
        set(v) {
            if (field == v) return
            field = v
            pendingSizeByBytes = true
        }
    var showLines = false
    var origin: GeoPoint? = null

    /** Heatmap statt Punkte: weiche Kreise, Punkte und Beschriftung ausgeblendet. */
    var heatmap = false

    /** Farbe nach Zweck ([Purpose]) statt nach App. */
    var colorByPurpose = false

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

    /** Heatmap-Kreis: halbtransparentes Rot/Gelb mit weichem RadialGradient (Shader je Radius wiederverwendet). */
    private val heat = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val heatShaders = HashMap<Int, RadialGradient>()
    private val heatMatrix = Matrix()
    private val hsv = FloatArray(3)
    private val path = Path()
    private val pt = Point()
    private val pt2 = Point()
    private val tmpGeo = GeoPoint(0.0, 0.0)
    private var dashPhase = 0f
    private val visibleClusters = ArrayList<PlaceClusterEngine.Cluster>(512)

    // Hintergrund-Bau: Ergebnis atomar übernehmen (volatile), nie geteilt.
    @Volatile
    private var builtEngine: PlaceClusterEngine? = null

    @Volatile
    private var buildRequest: BuildRequest? = null
    private var buildQueued = false
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "netmap-cluster").apply { isDaemon = true }
    }

    fun setPlaces(list: List<Place>, now: Long = System.currentTimeMillis()) {
        for (p in list) {
            val k = PlaceClusterEngine.keyOf(p)
            val prev = lastSeen[k]
            val isNew = if (prev == null) initialized && now - p.lastSeen < PULSE_WINDOW_MS else p.lastSeen > prev
            if (isNew) pulseStart[k] = now
            lastSeen[k] = p.lastSeen
        }
        initialized = true
        pendingData = list
    }

    private var initialized = false

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val now = System.currentTimeMillis()
        builtEngine?.let {
            uiEngine = it
            builtEngine = null
        }

        val proj = map.projection
        val z = floor(proj.zoomLevel).toInt()

        // 1) Neubau, wenn nötig: Zoomstufe, Größenmodus oder (gedrosselt) neue Daten.
        val data = pendingData
        if (data != null && data === uiEngine.places) pendingData = null // unveränderte Liste
        val hasNewData = data != null && data !== uiEngine.places
        if (z != uiEngine.zoom || pendingSizeByBytes || (hasNewData && (lastDataBuildAt == 0L || now - lastDataBuildAt >= REBUILD_MS))) {
            if (hasNewData) places = data!!
            pendingData = null
            pendingSizeByBytes = false
            lastDataBuildAt = now
            build(z, uiEngine.cellPx)
        }

        // 2) Sichtbare Cluster über den Raster-Lookup bestimmen (kein Lauf über alle Orte).
        val bb = map.boundingBox
        uiEngine.visible(
            bb.latSouth, bb.lonWest, bb.latNorth, bb.lonEast,
            MARGIN_PX + uiEngine.cellPx, visibleClusters,
        )

        // 3) Zu viele sichtbare Punkte → stärker clustern (gedrosselt); deutlich weniger → verfeinern.
        val n = visibleClusters.size
        if (n > PlaceClusterEngine.MAX_VISIBLE && uiEngine.cellPx < PlaceClusterEngine.MAX_CELL) {
            adapt(z, uiEngine.cellPx * 2, now)
        } else if (n < PlaceClusterEngine.MAX_VISIBLE / 4 && uiEngine.cellPx > PlaceClusterEngine.CELL) {
            adapt(z, uiEngine.cellPx / 2, now)
        }

        // 4) Zeichnen – nur über die sichtbaren Cluster, mit wiederverwendeten Objekten.
        var animate = false
        val o = origin
        if (showLines && o != null && visibleClusters.isNotEmpty()) {
            proj.toPixels(o, pt)
            dashPhase = (dashPhase - 1.2f * density) % (24f * density)
            line.pathEffect = DashPathEffect(floatArrayOf(6f * density, 6f * density), dashPhase)
            for (cl in visibleClusters) {
                tmpGeo.latitude = cl.lat
                tmpGeo.longitude = cl.lon
                proj.toPixels(tmpGeo, pt2)
                val dx = (pt2.x - pt.x).toFloat()
                val dy = (pt2.y - pt.y).toFloat()
                if (hypot(dx, dy) < 4 * density) continue
                // Bogen: Kontrollpunkt senkrecht zur Verbindungslinie versetzt
                val mx = pt.x + dx / 2 - dy * 0.2f
                val my = pt.y + dy / 2 + dx * 0.2f
                path.reset()
                path.moveTo(pt.x.toFloat(), pt.y.toFloat())
                path.quadTo(mx, my, pt2.x.toFloat(), pt2.y.toFloat())
                line.color = (colorOf(cl.lead) and 0x00FFFFFF) or 0x99000000.toInt()
                c.drawPath(path, line)
            }
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 5f * density, originPaint)
            c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), 5f * density, ring)
            animate = true
        }

        if (pulseStart.isNotEmpty()) {
            val it = pulseStart.entries.iterator()
            while (it.hasNext()) if (now - it.next().value >= PULSE_MS) it.remove()
        }

        // 5) Heatmap: weiche Kreise je Cluster (Radius nach Anzahl, Farbe Gelb→Rot), ohne Punkte und Labels.
        if (heatmap && visibleClusters.isNotEmpty()) {
            var maxC = 1
            for (cl in visibleClusters) if (cl.count > maxC) maxC = cl.count
            for (cl in visibleClusters) {
                tmpGeo.latitude = cl.lat
                tmpGeo.longitude = cl.lon
                proj.toPixels(tmpGeo, pt)
                val r = cl.radiusPx * 2.5f * density + 12f * density
                hsv[0] = 60f * (1f - cl.count.toFloat() / maxC)
                hsv[1] = 0.9f
                hsv[2] = 1f
                heat.color = android.graphics.Color.HSVToColor(90, hsv)
                setHeatShader(r, pt.x.toFloat(), pt.y.toFloat())
                c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, heat)
            }
            return
        }

        var pulses = 0
        val labelMin = 9f * density
        // Zwei Durchgänge: kleine zuerst, große (mit Label) zuletzt – große Punkte oben.
        for (pass in 0..1) {
            for (cl in visibleClusters) {
                tmpGeo.latitude = cl.lat
                tmpGeo.longitude = cl.lon
                proj.toPixels(tmpGeo, pt)
                val r = cl.radiusPx * density
                if ((pass == 0) != (r < labelMin)) continue
                val color = colorOf(cl.lead)
                val start = cl.pulseStart
                if (pulses < MAX_PULSES && start > 0) {
                    val t = (now - start) / PULSE_MS.toFloat()
                    if (t >= 0f && t <= 1f) {
                        pulse.color = color
                        pulse.alpha = ((1f - t) * 255).toInt()
                        c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r + t * 22f * density, pulse)
                        pulses++
                        animate = true
                    }
                }
                fill.color = (color and 0x00FFFFFF) or 0xE6000000.toInt()
                c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, fill)
                c.drawCircle(pt.x.toFloat(), pt.y.toFloat(), r, ring)
                if (r >= labelMin) c.drawText(cl.label, pt.x.toFloat(), pt.y + label.textSize / 3, label)
            }
        }
        if (animate) map.postInvalidateOnAnimation()
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        val proj = map.projection
        var best: PlaceClusterEngine.Cluster? = null
        var bestDist = Float.MAX_VALUE
        for (cl in visibleClusters) {
            tmpGeo.latitude = cl.lat
            tmpGeo.longitude = cl.lon
            proj.toPixels(tmpGeo, pt)
            val d = hypot(e.x - pt.x, e.y - pt.y)
            if (d <= cl.radiusPx * density + 10 * density && d < bestDist) {
                best = cl
                bestDist = d
            }
        }
        val hit = best ?: return false
        // Weit herausgezoomt: hineinzoomen. Sonst (z. B. mehrere Orte einer Stadt) direkt das Sheet.
        if (hit.members.size > 1 && proj.zoomLevel < ZOOM_IN_BELOW) {
            map.controller.animateTo(GeoPoint(hit.lat, hit.lon), kotlin.math.min(proj.zoomLevel + 2.5, map.maxZoomLevel), 400L)
        } else {
            onPlacesTap(hit.members)
        }
        return true
    }

    /** Punktfarbe: Zweck (fest) oder App (stabile Hash-Farbe). */
    private fun colorOf(lead: Place): Int =
        if (colorByPurpose && lead.topPurpose != null) purposeArgb(lead.topPurpose!!) else appColor(lead.topPackage)

    /** Setzt den weichen Gradient-Shader am Heat-Paint; Shader je Radius-Päckchen wiederverwendet. */
    private fun setHeatShader(r: Float, x: Float, y: Float) {
        val key = (r.toInt() / 4) * 4
        val g = heatShaders.getOrPut(key) {
            RadialGradient(0f, 0f, key.toFloat(), 0x5AF4511E.toInt(), 0x00F4511E.toInt(), Shader.TileMode.CLAMP)
        }
        heatMatrix.setTranslate(x, y)
        g.setLocalMatrix(heatMatrix)
        heat.shader = g
    }

    /** Stößt einen (gedrosselten) Neubau mit geänderter Zellgröße an. */
    private fun adapt(zoom: Int, cellPx: Double, now: Long) {
        if (now - lastAdaptAt < REBUILD_MS) return
        lastAdaptAt = now
        build(zoom, cellPx)
    }

    /** Baut die Engine – synchron bei kleinen Listen, sonst im Hintergrund (Ergebnis atomar). */
    private fun build(zoom: Int, cellPx: Double) {
        val req = BuildRequest(places, zoom, cellPx, sizeByBytes, HashMap(pulseStart))
        if (places.size <= PlaceClusterEngine.SYNC_LIMIT) {
            uiEngine = PlaceClusterEngine.build(req.places, req.zoom, req.cellPx, req.sizeByBytes, req.pulses)
            return
        }
        buildRequest = req
        if (buildQueued) return
        buildQueued = true
        executor.execute {
            try {
                val r = buildRequest
                if (r != null) {
                    builtEngine = PlaceClusterEngine.build(r.places, r.zoom, r.cellPx, r.sizeByBytes, r.pulses)
                    buildRequest = null
                }
            } catch (e: Exception) {
                android.util.Log.w("PlacesOverlay", "Index-Bau fehlgeschlagen", e)
            } finally {
                buildQueued = false
            }
        }
    }

    override fun onDetach(mapView: MapView) {
        executor.shutdown()
        super.onDetach(mapView)
    }

    private companion object {
        const val ZOOM_IN_BELOW = 6.0

        /** Zweck-Farben als ARGB (deckungsgleich mit purposeColor in core/ui). */
        fun purposeArgb(p: Purpose): Int = when (p) {
            Purpose.ADVERTISING -> 0xFFD32F2F.toInt()
            Purpose.TRACKER -> 0xFFC2185B.toInt()
            Purpose.ANALYTICS -> 0xFFF57C00.toInt()
            Purpose.UPDATE -> 0xFF388E3C.toInt()
            Purpose.CLOUD -> 0xFF1976D2.toInt()
            Purpose.OTHER -> 0xFF757575.toInt()
        }

        const val PULSE_MS = 1500L
        const val PULSE_WINDOW_MS = 10_000L
        const val MAX_PULSES = 30
        const val REBUILD_MS = 500L
        const val MARGIN_PX = 100.0
    }
}
