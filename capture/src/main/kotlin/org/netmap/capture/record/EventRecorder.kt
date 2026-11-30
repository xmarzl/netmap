package org.netmap.capture.record

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.netmap.capture.engine.EngineListener
import org.netmap.capture.engine.Flow
import org.netmap.capture.packet.DnsParser
import org.netmap.capture.packet.PayloadInfo
import org.netmap.capture.packet.ServerName
import org.netmap.core.data.AppDirectory
import org.netmap.core.data.repo.CountryNovelty
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FlowUpdate
import org.netmap.core.model.AppInfo
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.ConnectionEvent
import org.netmap.core.model.ConnectionKind
import org.netmap.core.model.ConnectionKinds
import org.netmap.core.model.FlowStatus
import org.netmap.core.model.GeoResolver
import org.netmap.core.model.Protocol
import org.netmap.core.model.Purpose
import org.netmap.core.model.PurposeClassifier
import java.net.InetAddress

/** UID der App, die eine Verbindung geöffnet hat. Android: ConnectivityManager.getConnectionOwnerUid. */
fun interface UidResolver {
    fun uidOf(flow: Flow): Int
}

/** Meldung „App kontaktiert erstmals Land X“. */
fun interface CountryAlert {
    fun onNewCountry(app: AppInfo, countryCode: String, countryName: String?)
}

/**
 * Nimmt Engine-Ereignisse entgegen (nicht blockierend) und schreibt sie gebündelt in die Datenbank.
 * Hier passieren alle teuren Schritte: UID-Abfrage, App-Name, GeoIP, DNS-/SNI-Auswertung.
 */
class EventRecorder(
    private val repo: EventRepository,
    private val geo: GeoResolver,
    private val apps: AppDirectory,
    private val uids: UidResolver,
    private val mode: CaptureMode,
    private val alert: CountryAlert? = null,
    private val alertsEnabled: () -> Boolean = { false },
    private val clock: () -> Long = System::currentTimeMillis,
    private val classifier: PurposeClassifier = PurposeClassifier.EMPTY,
    /** War das Display an? (PowerManager.isInteractive, vom Dienst gebaut) */
    private val screenOn: () -> Boolean = { false },
    /** War die App sichtbar? null = unbekannt (Vordergrund-Abfrage, vom Dienst gebaut). */
    private val isForeground: (packageName: String) -> Boolean? = { null },
    /** Lief die Verbindung über Mobilfunk? null = unbekannt, vom Dienst aus der Netzart gebaut. */
    private val isMobile: () -> Boolean? = { null },
) : EngineListener {

    private sealed interface Msg
    private class Started(val flow: Flow) : Msg
    private class Payload(val flow: Flow, val data: ByteArray) : Msg
    private class Dns(val flow: Flow, val data: ByteArray) : Msg
    private class Closed(val flow: Flow) : Msg

    private val channel = Channel<Msg>(CAPACITY)
    private var job: Job? = null

    val dnsCache = DnsCache()
    @Volatile var stored = 0L; private set
    @Volatile var dnsAnswers = 0L; private set
    @Volatile var droppedMessages = 0L; private set

    private val pending = ArrayList<ConnectionEvent>()
    private val pendingFlows = ArrayList<Flow?>()
    private val active = LinkedHashMap<Long, Flow>()
    private val knownAppCountries = HashSet<String>()
    private val recentDns = object : LinkedHashMap<String, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 4096
    }

    fun start(scope: CoroutineScope) {
        job = scope.launch(Dispatchers.IO) { run() }
    }

    /** Schließt die Warteschlange, schreibt alles Offene und markiert aktive Flüsse als beendet. */
    suspend fun stopAndFlush() {
        channel.close()
        job?.join()
    }

    // ---------------------------------------------------------------- EngineListener (Engine-Thread)

    override fun onFlowStarted(flow: Flow) = offer(Started(flow))
    override fun onFlowPayload(flow: Flow, data: ByteArray) = offer(Payload(flow, data))
    override fun onDnsResponse(flow: Flow, payload: ByteArray) = offer(Dns(flow, payload))
    override fun onFlowClosed(flow: Flow) = offer(Closed(flow))

    private fun offer(m: Msg) {
        if (channel.trySend(m).isFailure) droppedMessages++
    }

    // ---------------------------------------------------------------- Recorder-Coroutine

    private suspend fun run() {
        // Einträge einer abgebrochenen Sitzung (Absturz, Prozess beendet) als beendet markieren –
        // vor dem ersten eigenen Eintrag, damit keine neue Verbindung betroffen ist.
        if (mode == CaptureMode.FULL) runCatching { repo.closeDanglingFlows() }
        var lastInsert = clock()
        var lastUpdate = clock()
        while (true) {
            val r = withTimeoutOrNull(FLUSH_MS) { channel.receiveCatching() }
            if (r != null) {
                if (r.isClosed) break
                r.getOrNull()?.let { handle(it) }
            }
            val now = clock()
            if (pending.size >= MAX_BATCH || (pending.isNotEmpty() && now - lastInsert >= FLUSH_MS)) {
                flushInserts()
                lastInsert = now
            }
            if (now - lastUpdate >= UPDATE_MS) {
                flushUpdates(now)
                lastUpdate = now
            }
        }
        flushInserts()
        for (f in active.values) if (!f.closed) {
            f.closed = true
            if (f.endedAt == 0L) f.endedAt = clock()
        }
        flushUpdates(clock())
    }

    private fun handle(m: Msg) {
        when (m) {
            is Started -> onStarted(m.flow)
            is Payload -> onPayload(m.flow, m.data)
            is Dns -> onDns(m.flow, m.data)
            is Closed -> m.flow.dirty = true
        }
    }

    private fun onStarted(flow: Flow) {
        // Die Socket-Tabelle des Kernels kennt die Verbindung jetzt noch.
        flow.uid = runCatching { uids.uidOf(flow) }.getOrDefault(Flow.UID_UNKNOWN)
        if (mode != CaptureMode.FULL || flow.isVirtualDns) return
        flow.domain = dnsCache.get(flow.remoteAddress)
        val app = apps.resolve(flow.uid)
        val g = geo.resolve(flow.remoteAddress)
        pending += ConnectionEvent(
            timestamp = flow.startedAt,
            uid = flow.uid,
            packageName = app.packageName,
            appLabel = app.label,
            protocol = flow.protocol,
            status = when {
                flow.blocked -> FlowStatus.BLOCKED
                flow.closed -> FlowStatus.CLOSED
                else -> FlowStatus.ACTIVE
            },
            domain = flow.domain,
            ip = flow.remoteAddress.hostAddress ?: "",
            port = flow.remotePort,
            localPort = flow.localPort,
            countryCode = g?.countryCode,
            countryName = g?.countryName,
            city = g?.city,
            lat = g?.lat,
            lon = g?.lon,
            connectionKind = ConnectionKinds.of(flow.protocol, flow.remotePort),
            purpose = purposeOf(flow.domain),
            screenOn = screenOn(),
            appForeground = isForeground(app.packageName),
            mobile = isMobile(),
        )
        pendingFlows += flow
        active[flow.id] = flow
    }

    private fun onPayload(flow: Flow, data: ByteArray) {
        val r = ServerName.parse(data, 0, data.size)
        if (r is ServerName.Result.Found) {
            flow.sni = r.name
            flow.dirty = true
        }
        if (flow.alpn == null) flow.alpn = PayloadInfo.alpn(data, 0, data.size)?.also { flow.dirty = true }
        if (flow.httpLine == null) flow.httpLine = PayloadInfo.httpRequestLine(data, 0, data.size)?.also { flow.dirty = true }
    }

    private fun onDns(flow: Flow, data: ByteArray) {
        val msg = DnsParser.parse(data, 0, data.size) ?: return
        val name = msg.question ?: return
        if (!msg.isResponse || msg.addresses.isEmpty()) return
        dnsAnswers++
        for (a in msg.addresses) dnsCache.put(a, name)
        if (mode != CaptureMode.DNS) return

        val now = clock()
        val app = apps.resolve(flow.uid)
        for (a in msg.addresses) {
            val ipText = a.hostAddress ?: continue
            // Dieselbe Antwort für dieselbe App innerhalb kurzer Zeit nur einmal speichern
            val dedupKey = "${flow.uid}|$name|$ipText"
            val last = recentDns[dedupKey]
            if (last != null && now - last < DNS_DEDUP_MS) continue
            recentDns[dedupKey] = now
            pending += dnsEvent(app, flow, name, a, ipText, now)
            pendingFlows += null
        }
    }

    private fun dnsEvent(app: AppInfo, flow: Flow, name: String, a: InetAddress, ipText: String, now: Long): ConnectionEvent {
        val g = geo.resolve(a)
        return ConnectionEvent(
            timestamp = now,
            uid = flow.uid,
            packageName = app.packageName,
            appLabel = app.label,
            protocol = Protocol.DNS,
            status = FlowStatus.RESOLVED,
            domain = name,
            ip = ipText,
            port = 0,
            localPort = flow.localPort,
            countryCode = g?.countryCode,
            countryName = g?.countryName,
            city = g?.city,
            lat = g?.lat,
            lon = g?.lon,
            connectionKind = ConnectionKind.DNS,
            purpose = purposeOf(name),
            screenOn = screenOn(),
            appForeground = isForeground(app.packageName),
            mobile = isMobile(),
        )
    }

    private suspend fun flushInserts() {
        if (pending.isEmpty()) return
        val events = ArrayList(pending)
        val flows = ArrayList(pendingFlows)
        pending.clear()
        pendingFlows.clear()
        val ids = runCatching { repo.insert(events) }.getOrElse { return }
        stored += ids.size
        for (i in ids.indices) {
            val f = flows.getOrNull(i) ?: continue
            f.dbId = ids[i]
            f.writtenBytesOut = 0
            f.writtenBytesIn = 0
        }
        checkCountries(events)
    }

    private suspend fun checkCountries(events: List<ConnectionEvent>) {
        for (e in events) {
            val cc = e.countryCode ?: continue
            val key = e.packageName + "|" + cc
            if (!knownAppCountries.add(key)) continue
            val novelty = runCatching { repo.markAppCountry(e.packageName, cc, e.timestamp) }.getOrNull()
            if (novelty == CountryNovelty.NEW_FOR_APP && alertsEnabled()) {
                alert?.onNewCountry(AppInfo(e.uid, e.packageName, e.appLabel, false), cc, e.countryName)
            }
        }
    }

    private suspend fun flushUpdates(now: Long) {
        if (active.isEmpty()) return
        val updates = ArrayList<FlowUpdate>()
        val it = active.values.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (f.dbId == 0L) continue
            val out = f.bytesOut
            val inb = f.bytesIn
            val closed = f.closed
            if (!closed && !f.dirty && out == f.writtenBytesOut && inb == f.writtenBytesIn) continue
            updates += FlowUpdate(
                id = f.dbId,
                bytesOut = out,
                bytesIn = inb,
                durationMs = (if (f.endedAt > 0) f.endedAt else now) - f.startedAt,
                // BLOCKED bleibt unverändert bestehen
                status = if (f.blocked) FlowStatus.BLOCKED else if (closed) FlowStatus.CLOSED else FlowStatus.ACTIVE,
                sni = f.sni,
                domain = f.domain,
                alpn = f.alpn,
                httpRequestLine = f.httpLine,
                purpose = purposeOf(f.sni ?: f.domain),
            )
            f.writtenBytesOut = out
            f.writtenBytesIn = inb
            f.dirty = false
            if (closed) it.remove()
        }
        runCatching { repo.updateFlows(updates) }
    }

    private fun purposeOf(name: String?): Purpose? =
        if (name.isNullOrBlank()) null else classifier.classify(name)

    private companion object {
        const val CAPACITY = 20_000
        const val MAX_BATCH = 300
        const val FLUSH_MS = 1000L
        const val UPDATE_MS = 2000L
        const val DNS_DEDUP_MS = 30_000L
    }
}
