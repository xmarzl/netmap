package org.netmap.capture.service

import kotlinx.coroutines.flow.map
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.netmap.capture.R
import org.netmap.capture.dns.DotDnsUpstream
import org.netmap.capture.dns.DnsUpstream
import org.netmap.capture.dns.UdpDnsUpstream
import org.netmap.capture.engine.EngineConfig
import org.netmap.capture.engine.TunEngine
import org.netmap.capture.record.CountryAlert
import org.netmap.capture.record.DnsCache
import org.netmap.capture.record.EventRecorder
import org.netmap.capture.record.PcapWriter
import org.netmap.core.data.NetMapEnvironment
import org.netmap.core.data.netMapEnvironment
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.DnsMode
import org.netmap.core.model.CaptureState
import org.netmap.core.model.CaptureStats
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Calendar
import java.util.Locale

/**
 * Lokales VPN. Phase 1 (DNS): nur die virtuelle DNS-Adresse läuft durch den Tunnel.
 * Phase 2 (FULL): aller Verkehr läuft durch den Tunnel und wird im Userspace weitergeleitet.
 * NetMap selbst ist vom VPN ausgenommen; seine Sockets gehen direkt ins Netz.
 */
class CaptureVpnService : VpnService() {

    private class Session(
        val pfd: ParcelFileDescriptor,
        val engine: TunEngine,
        val recorder: EventRecorder,
        val mode: CaptureMode,
        val startedAt: Long,
        /** Nur wenn der PCAP-Schalter an ist; wird beim Abbau geschlossen. */
        val pcap: PcapWriter?,
        val dnsUpstream: DnsUpstream?,
    )

    private val env: NetMapEnvironment by lazy { netMapEnvironment }
    private val controller: CaptureControllerImpl by lazy { env.capture as CaptureControllerImpl }

    /** Vordergrund-Erkennung, geteilt von Regel-Prüfung und Aufzeichnung. */
    private val foregroundDetector: ForegroundDetector by lazy { ForegroundDetector(applicationContext) }

    /** Netzart-Erkennung (Mobilfunk/WLAN), geteilt von Regel-Prüfung und Aufzeichnung. */
    private val networkState: NetworkState by lazy { NetworkState(applicationContext) }

    private val rulePolicy: RulePolicy by lazy {
        RulePolicy(
            context = applicationContext,
            rulesSource = env.rules.rules,
            listModeSource = env.settings.settings.map { it.listMode },
            uids = ConnectivityUidResolver(getSystemService(ConnectivityManager::class.java)),
            apps = env.apps,
            geo = env.geo,
            dnsCache = DnsCache(),
            foreground = foregroundDetector,
            networkState = networkState,
        )
    }


    @Volatile
    private var session: Session? = null
    private var tickJob: Job? = null
    private var stopping: Job? = null

    override fun onCreate() {
        super.onCreate()
        CaptureNotifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                env.settings.update { it.copy(captureWanted = false) }
                shutdown(CaptureState.Stopped)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> restart()
            null -> {
                // Neustart durch das System nach Speicherbereinigung (START_STICKY)
                if (!env.settings.current.captureWanted) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                start()
            }
            // ACTION_START, SERVICE_INTERFACE (Always-on-VPN durch das System)
            else -> start()
        }
        return START_STICKY
    }

    private fun goForeground(mode: CaptureMode) {
        val n = CaptureNotifications.running(this, mode, null, 0)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(CaptureNotifications.ID_RUNNING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(CaptureNotifications.ID_RUNNING, n)
            }
        } catch (e: Exception) {
            // Start aus dem Hintergrund nicht erlaubt: Das System bindet den VPN-Dienst trotzdem.
        }
    }

    private fun start() {
        val settings = env.settings.current
        val notifier = NewConnectionNotifier(applicationContext, env.events)
        rulePolicy.askNew = { env.settings.current.askNewConnections }
        rulePolicy.onNewConnection = notifier::onNewConnection
        goForeground(settings.captureMode)
        if (session != null) return
        if (stopping?.isActive == true) {
            controller.scope.launch {
                stopping?.join()
                withContext(Dispatchers.Main) { start() }
            }
            return
        }
        if (prepare(this) != null) {
            fail(getString(R.string.error_no_consent))
            return
        }
        controller.mutableState.value = CaptureState.Starting
        try {
            val mode = settings.captureMode
            val upstream = InetSocketAddress(InetAddresses.parseNumericAddress(settings.upstreamDns.trim()), 53)
            // IPv6 nur, wenn es wirklich funktioniert: Adresse und Route allein reichen nicht
            val ipv6 = underlyingHasIpv6() && ipv6Works()
            val builder = Builder()
                .setSession(getString(R.string.vpn_session_name))
                .setMtu(EngineConfig.DEFAULT_MTU)
                .setBlocking(true)
                .setMetered(false)
                .addAddress(VPN_ADDRESS4, 32)
                .addDnsServer(VPN_DNS4)
                .addRoute(VPN_DNS4, 32)
            if (ipv6) {
                builder.addAddress(VPN_ADDRESS6, 128)
                    .addDnsServer(VPN_DNS6)
                    .addRoute(VPN_DNS6, 128)
            }
            if (mode == CaptureMode.FULL) {
                if (settings.excludeLan) {
                    for (r in Routes.complement(Routes.LOCAL_V4)) builder.addRoute(r.addressText, r.length)
                    if (ipv6) builder.addRoute(Routes.GLOBAL_V6, Routes.GLOBAL_V6_LENGTH)
                } else {
                    builder.addRoute("0.0.0.0", 0)
                    if (ipv6) builder.addRoute("::", 0)
                }
            }
            builder.addDisallowedApplication(packageName)
            CaptureNotifications.openAppIntent(this)?.let { builder.setConfigureIntent(it) }

            val pfd = builder.establish() ?: throw IllegalStateException(getString(R.string.error_no_consent))
            val config = EngineConfig(
                mode = mode,
                virtualDns4 = InetAddresses.parseNumericAddress(VPN_DNS4).address,
                virtualDns6 = if (ipv6) InetAddresses.parseNumericAddress(VPN_DNS6).address else null,
                upstreamDns = upstream,
            )
            val recorder = EventRecorder(
                repo = env.events,
                geo = env.geo,
                apps = env.apps,
                uids = ConnectivityUidResolver(getSystemService(ConnectivityManager::class.java)),
                mode = mode,
                alert = CountryAlert { app, cc, name ->
                    val display = runCatching { Locale.Builder().setRegion(cc).build().displayCountry }.getOrNull()
                    CaptureNotifications.newCountry(this, app, display?.takeIf { it.isNotBlank() } ?: name ?: cc)
                },
                alertsEnabled = { env.settings.current.newCountryAlerts },
                classifier = env.purposes,
                screenOn = {
                    val pm = getSystemService(PowerManager::class.java)
                    runCatching { pm?.isInteractive == true }.getOrDefault(false)
                },
                isForeground = { pkg -> foregroundDetector.foregroundOf(pkg, System.currentTimeMillis()) },
                isMobile = { networkState.isMobile() },
            )
            recorder.start(controller.scope)
            rulePolicy.dnsCache = recorder.dnsCache
            // PCAP-Mitschnitt: eigener Schreiber mit Warteschlange, nie im Engine-Thread
            val pcap = if (settings.pcapCapture) PcapWriter(java.io.File(filesDir, "pcap")) else null
            // DNS-Weiterleitung: klassisch UDP oder verschlüsselt (DoT)
            val dnsUp: DnsUpstream = when (settings.dnsMode) {
                DnsMode.UDP -> UdpDnsUpstream(upstream, VpnSocketProtector(this))
                DnsMode.DOT -> DotDnsUpstream(settings.dotHost.trim(), VpnSocketProtector(this)).also {
                    // Hostnamen beim Start des Dienstes einmal auflösen (der Socket läuft durch den Schutz)
                    it.resolveHost()
                }
            }
            val engine = TunEngine(
                io = TunPacketIo(pfd),
                protector = VpnSocketProtector(this),
                listener = recorder,
                config = config,
                icmp = if (mode == CaptureMode.FULL) PingForwarder() else null,
                policy = rulePolicy,
                dnsUpstream = dnsUp,
                packetTap = pcap,
            )
            engine.start()
            val s = Session(pfd, engine, recorder, mode, System.currentTimeMillis(), pcap, dnsUp)
            session = s
            controller.mutableState.value = CaptureState.Running(mode, s.startedAt)
            env.settings.update { it.copy(captureWanted = true) }
            CaptureNotifications.cancelStopped(this)
            startTicker(s)
            controller.scope.launch {
                runCatching { UsageReports.maybeWeeklyReport(applicationContext, env.events, env.settings) }
            }
        } catch (e: Exception) {
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun restart() {
        if (session == null) {
            start()
            return
        }
        shutdown(CaptureState.Starting)
        controller.scope.launch {
            stopping?.join()
            withContext(Dispatchers.Main) { start() }
        }
    }

    /** Baut die laufende Sitzung ab. Die blockierenden Schritte laufen im Hintergrund. */
    private fun shutdown(finalState: CaptureState) {
        tickJob?.cancel()
        tickJob = null
        val s = session
        session = null
        controller.mutableState.value = finalState
        if (finalState !is CaptureState.Starting) {
            controller.mutableStats.value = CaptureStats()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        if (s != null) {
            stopping = controller.scope.launch(Dispatchers.IO) {
                s.engine.stop()
                s.recorder.stopAndFlush()
                runCatching { s.pcap?.stop() }
                runCatching { s.dnsUpstream?.close() }
                runCatching { s.pfd.close() }
            }
        }
    }

    private fun fail(reason: String) {
        shutdown(CaptureState.Failed(reason))
        CaptureNotifications.stopped(this, revoked = false)
        stopSelf()
    }

    override fun onRevoke() {
        // Anderes VPN aktiv oder vom Nutzer in den Systemeinstellungen getrennt
        env.settings.update { it.copy(captureWanted = false) }
        shutdown(CaptureState.Revoked)
        CaptureNotifications.stopped(this, revoked = true)
        stopSelf()
    }

    override fun onDestroy() {
        if (session != null) shutdown(CaptureState.Stopped)
        super.onDestroy()
    }

    private fun startTicker(s: Session) {
        tickJob = controller.scope.launch {
            var tick = 0L
            cleanup()
            while (isActive) {
                val st = s.engine.stats
                controller.mutableStats.value = CaptureStats(
                    packetsFromApps = st.packetsFromApps,
                    packetsToApps = st.packetsToApps,
                    bytesFromApps = st.bytesFromApps,
                    bytesToApps = st.bytesToApps,
                    activeFlows = st.activeFlows,
                    totalFlows = st.totalFlows,
                    dnsAnswers = s.recorder.dnsAnswers,
                    eventsStored = s.recorder.stored,
                    cpuTimeMs = Process.getElapsedCpuTime(),
                    startedAt = s.startedAt,
                )
                if (!s.engine.isRunning) {
                    withContext(Dispatchers.Main) {
                        if (session === s) fail(s.engine.failure?.message ?: getString(R.string.error_engine_stopped))
                    }
                    break
                }
                if (tick % NOTIFY_EVERY == 0L) {
                    val today = runCatching { env.events.todaySummary(dayStart()).count }.getOrNull()
                    try {
                        NotificationManagerCompat.from(this@CaptureVpnService).notify(
                            CaptureNotifications.ID_RUNNING,
                            CaptureNotifications.running(this@CaptureVpnService, s.mode, today, st.activeFlows),
                        )
                    } catch (e: SecurityException) {
                        // keine Benachrichtigungs-Erlaubnis
                    }
                }
                if (tick > 0 && tick % CLEANUP_EVERY == 0L) cleanup()
                // Limit-Warnung alle 5 Minuten (TICK_MS = 2 s → alle 150 Ticks)
                if (tick % LIMIT_CHECK_EVERY == 0L) {
                    runCatching { UsageReports.checkMobileLimit(applicationContext, env.events, env.settings) }
                }
                tick++
                delay(TICK_MS)
            }
        }
    }

    private suspend fun cleanup() {
        val days = env.settings.current.retentionDays
        if (days > 0) runCatching { env.events.deleteOlderThan(System.currentTimeMillis() - days * 86_400_000L) }
    }

    /**
     * Echter IPv6-Test vor dem Aufbau des VPN: kurze TCP-Verbindung zu einem öffentlichen IPv6-Ziel.
     * Läuft in eigenem Thread (der Start läuft im Hauptthread) und wartet höchstens 2 Sekunden.
     * Fehlt IPv6 in Wirklichkeit, bleibt es im VPN aus; Apps nehmen dann gleich IPv4 und warten nicht ins Leere.
     */
    private fun ipv6Works(): Boolean {
        val ok = java.util.concurrent.atomic.AtomicBoolean(false)
        val t = Thread {
            try {
                java.net.Socket().use { s ->
                    s.connect(InetSocketAddress(InetAddress.getByName("2606:4700:4700::1111"), 443), 1500)
                    ok.set(true)
                }
            } catch (e: Exception) {
                // kein IPv6
            }
        }
        t.isDaemon = true
        t.start()
        t.join(2000)
        return ok.get()
    }

    private fun underlyingHasIpv6(): Boolean = try {
        val cm = getSystemService(ConnectivityManager::class.java)
        val lp = cm.activeNetwork?.let { cm.getLinkProperties(it) }
        lp != null &&
            lp.routes.any { it.isDefaultRoute && it.destination.address is Inet6Address } &&
            lp.linkAddresses.any { la ->
                val a = la.address
                a is Inet6Address && !a.isLinkLocalAddress && !a.isSiteLocalAddress && !a.isLoopbackAddress &&
                    (a.address[0].toInt() and 0xFE) != 0xFC
            }
    } catch (e: Exception) {
        false
    }

    private fun dayStart(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    companion object {
        const val ACTION_START = "org.netmap.action.START"
        const val ACTION_STOP = "org.netmap.action.STOP"
        const val ACTION_RESTART = "org.netmap.action.RESTART"

        const val VPN_ADDRESS4 = "10.111.222.1"
        const val VPN_DNS4 = "10.111.222.53"
        const val VPN_ADDRESS6 = "fd6e:6574:6d61:7000::1"
        const val VPN_DNS6 = "fd6e:6574:6d61:7000::53"

        private const val TICK_MS = 2000L
        private const val NOTIFY_EVERY = 15L // alle 30 s
        private const val CLEANUP_EVERY = 10_800L // alle 6 h
        private const val LIMIT_CHECK_EVERY = 150L // alle 5 Minuten
    }
}
