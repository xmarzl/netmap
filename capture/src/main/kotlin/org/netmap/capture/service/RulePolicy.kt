package org.netmap.capture.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import org.netmap.capture.engine.Flow
import org.netmap.capture.engine.FlowPolicy
import org.netmap.capture.record.DnsCache
import org.netmap.capture.record.UidResolver
import org.netmap.core.data.AppDirectory
import org.netmap.core.model.AppInfo
import org.netmap.core.model.GeoResolver
import org.netmap.core.model.ListMode
import org.netmap.core.model.NetType
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleEngine
import org.netmap.core.model.FlowContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.TimeZone

/**
 * Wendet Sperr-Regeln auf neue Verbindungen an ([FlowPolicy], gerufen einmal pro Fluss im Engine-Thread).
 * Regeln und Listenmodus liegen als volatile Momentaufnahme vor; Netzart und Vordergrund-Status
 * werden zwischengesichert, damit kein blockierender Aufruf pro Paket nötig ist.
 * Virtuelle DNS-Flüsse und NetMap selbst werden nie gesperrt.
 */
class RulePolicy(
    private val context: Context,
    private val rulesSource: kotlinx.coroutines.flow.Flow<List<Rule>>,
    private val listModeSource: kotlinx.coroutines.flow.Flow<ListMode>,
    private val uids: UidResolver,
    private val apps: AppDirectory,
    private val geo: GeoResolver,
    /** IP → Domain aus den DNS-Antworten des Recorders (wird bei Sitzungsstart gesetzt). */
    @Volatile var dnsCache: DnsCache,
    /** Vordergrund-Erkennung, geteilt mit dem EventRecorder. */
    private val foreground: ForegroundDetector,
) : FlowPolicy {

    @Volatile private var rules: List<Rule> = emptyList()
    @Volatile private var listMode: ListMode = ListMode.BLOCKLIST
    @Volatile private var netType: NetType = NetType.ANY

    /** „Bei neuen Verbindungen fragen“ eingeschaltet? (vom Dienst gesetzt) */
    @Volatile var askNew: () -> Boolean = { false }

    /** Neue Verbindung gemeldet: (App, Ziel-IP, Domain oder null, gesperrt). */
    @Volatile var onNewConnection: (AppInfo, String, String?, Boolean) -> Unit = { _, _, _, _ -> }

    private val uidCache = object : LinkedHashMap<String, Int>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > UID_CACHE_MAX
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        scope.launch { rulesSource.collect { rules = it } }
        scope.launch { listModeSource.collect { listMode = it } }
        registerNetworkCallback()
    }

    override fun allow(flow: Flow): Boolean {
        if (flow.isVirtualDns) return true
        val uid = uidOf(flow)
        val packageName = apps.resolve(uid).packageName
        if (packageName == context.packageName) return true
        val now = System.currentTimeMillis()
        val domain = dnsCache.get(flow.remoteAddress)
        val verdict = RuleEngine(listMode).evaluate(
            rules,
            FlowContext(
                packageName = packageName,
                ip = flow.remoteAddress.hostAddress ?: "",
                countryCode = runCatching { geo.resolve(flow.remoteAddress)?.countryCode }.getOrNull(),
                domain = domain,
                netType = netType,
                foreground = foreground.foregroundOf(packageName, now),
                nowMillis = now,
                zoneOffsetMillis = TimeZone.getDefault().getOffset(now).toLong(),
            ),
        )
        if (askNew()) {
            onNewConnection(apps.resolve(uid), flow.remoteAddress.hostAddress ?: "", domain, verdict.action == RuleAction.BLOCK)
        }
        return verdict.action != RuleAction.BLOCK
    }

    private fun uidOf(flow: Flow): Int {
        val key = "${flow.ipVersion}|${flow.localAddress.hostAddress}:${flow.localPort}" +
            "|${flow.remoteAddress.hostAddress}:${flow.remotePort}"
        synchronized(uidCache) { uidCache[key]?.let { return it } }
        val uid = runCatching { uids.uidOf(flow) }.getOrDefault(Flow.UID_UNKNOWN)
        if (uid != Flow.UID_UNKNOWN) synchronized(uidCache) { uidCache[key] = uid }
        return uid
    }

    private fun registerNetworkCallback() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) {
                    netType = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetType.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetType.MOBILE
                        else -> NetType.ANY
                    }
                }
            })
        }
    }

    private companion object {
        const val UID_CACHE_MAX = 1024
    }
}
