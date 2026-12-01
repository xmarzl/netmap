package org.netmap.capture.engine

import org.netmap.capture.dns.DnsUpstream
import org.netmap.capture.packet.Bytes
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.packet.PacketWriter
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.Protocol
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Userspace-Weiterleitung zwischen TUN und echten Sockets.
 *
 * Threads:
 * - Lese-Thread: liest Pakete aus dem TUN in Puffer aus einem festen Pool.
 * - Engine-Thread: verarbeitet Pakete und alle Sockets (ein Selector). Alle Sitzungen gehören nur
 *   diesem Thread, deshalb gibt es keine Sperren im heißen Pfad.
 *
 * Pro Paket wird nichts allokiert: Puffer kommen aus dem Pool, Schlüssel werden in einer
 * wiederverwendeten [FlowKey]-Instanz gebildet, Antworten im selben Puffer aufgebaut.
 * Allokiert wird nur pro neuem Fluss und pro DNS-Antwort (Kopie für den Recorder).
 */
class TunEngine(
    private val io: PacketIo,
    private val protector: SocketProtector,
    private val listener: EngineListener,
    private val config: EngineConfig,
    private val icmp: IcmpForwarder? = null,
    internal val policy: FlowPolicy = FlowPolicy { true },
    /** Nur für virtuelle DNS-Anfragen, statt des eingebauten UDP-Wegs (UdpDnsUpstream/DotDnsUpstream). */
    private val dnsUpstream: DnsUpstream? = null,
    /** Optionaler Paketmitschnitt (PCAP), nur aktiv, wenn ein Schreiber übergeben wird. */
    private val packetTap: PacketTap? = null,
) {
    val stats = EngineStats()

    internal val selector: Selector = Selector.open()
    private val bufferSize = if (config.mtu <= 1984) 2048 else config.mtu + 64
    private val pool = ArrayBlockingQueue<PacketBuffer>(POOL_SIZE)
    private val inbound = ArrayBlockingQueue<PacketBuffer>(POOL_SIZE)
    private val sleeping = AtomicBoolean(false)

    @Volatile
    private var running = false
    private var readerThread: Thread? = null
    private var loopThread: Thread? = null

    @Volatile
    var failure: Throwable? = null
        private set

    private val ip = IpPacket()
    private val scratch = FlowKey()
    private val rx = ByteArray(RX_SIZE)
    private val rxBuf: ByteBuffer = ByteBuffer.wrap(rx)
    private val udpSessions = HashMap<FlowKey, UdpSession>()
    /** Flüsse, deren DNS-Anfragen über [dnsUpstream] laufen (UDP oder DoT), nicht über einen Kanal. */
    private val dnsUpFlows = HashMap<FlowKey, DnsUpstreamFlow>()
    /** Ein eigener Thread, damit [dnsUpstream] den Engine-Thread nie blockiert. */
    private val dnsExecutor: java.util.concurrent.ExecutorService? =
        if (dnsUpstream != null) java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "netmap-dns-upstream").apply { isDaemon = true }
        } else null
    /** Kürzlich gesperrte UDP-Flüsse (Engine-Thread): keine Regelprüfung pro Paket. */
    private val deniedUdp = HashMap<FlowKey, Long>()
    internal val tcp = TcpRelay(this, protector, listener)

    private val finishedElsewhere = java.util.concurrent.ConcurrentLinkedQueue<Flow>()
    private var nextFlowId = 1L
    private var ipId = 0
    internal var now = 0L
    private var lastMaintenance = 0L

    init {
        repeat(POOL_SIZE) { pool.add(PacketBuffer(bufferSize)) }
    }

    val mode: CaptureMode get() = config.mode
    internal val mtu: Int get() = config.mtu

    fun start() {
        check(!running) { "already running" }
        running = true
        now = System.currentTimeMillis()
        loopThread = Thread(::runLoop, "netmap-engine").apply { start() }
        readerThread = Thread(::readLoop, "netmap-tun-reader").apply { start() }
    }

    /** Beendet beide Threads und schließt alle Sitzungen. Blockiert höchstens ~2 s. */
    fun stop() {
        running = false
        selector.wakeup()
        readerThread?.interrupt()
        readerThread?.join(2000)
        loopThread?.join(2000)
    }

    val isRunning: Boolean get() = running

    // ---------------------------------------------------------------- Lese-Thread

    private fun readLoop() {
        try {
            while (running) {
                val pb = pool.poll(500, TimeUnit.MILLISECONDS) ?: continue
                val n = try {
                    io.read(pb.data, 0, pb.data.size)
                } catch (e: IOException) {
                    -1
                }
                if (n < 0) {
                    pool.offer(pb)
                    break
                }
                if (n == 0) {
                    pool.offer(pb)
                    continue
                }
                pb.length = n
                packetTap?.onTunRead(pb.data, 0, n)
                inbound.put(pb)
                if (sleeping.get()) selector.wakeup()
            }
        } catch (e: InterruptedException) {
            // Stopp
        } finally {
            running = false
            selector.wakeup()
        }
    }

    // ---------------------------------------------------------------- Engine-Thread

    private fun runLoop() {
        try {
            while (running) {
                now = System.currentTimeMillis()
                val timeout = if (udpSessions.isEmpty() && tcp.isEmpty) IDLE_SELECT_MS else tcp.nextTimeout(TICK_MS)
                sleeping.set(true)
                val ready = if (inbound.isEmpty()) selector.select(timeout.coerceAtLeast(1)) else selector.selectNow()
                sleeping.set(false)
                now = System.currentTimeMillis()
                if (ready > 0) processKeys()
                drainInbound()
                while (true) flowEnded(finishedElsewhere.poll() ?: break)
                tcp.onTimer(now)
                if (now - lastMaintenance >= TICK_MS) {
                    lastMaintenance = now
                    expireUdp()
                    tcp.expire(now)
                }
            }
        } catch (e: Throwable) {
            failure = e
            running = false
        } finally {
            closeAll()
        }
    }

    private fun processKeys() {
        val keys = selector.selectedKeys()
        val it = keys.iterator()
        while (it.hasNext()) {
            val key = it.next()
            it.remove()
            if (!key.isValid) continue
            try {
                when (val a = key.attachment()) {
                    is UdpSession -> if (key.isReadable) readUdp(a)
                    is TcpSession -> tcp.onSelected(a, key)
                }
            } catch (e: Exception) {
                stats.droppedPackets++
            }
        }
    }

    private fun drainInbound() {
        var handled = 0
        while (handled < MAX_BATCH) {
            val pb = inbound.poll() ?: break
            try {
                handlePacket(pb)
            } catch (e: Exception) {
                // Ein kaputtes Paket darf die Engine nie beenden
                stats.droppedPackets++
            }
            pool.offer(pb)
            handled++
        }
    }

    internal fun handlePacket(pb: PacketBuffer) {
        val b = pb.data
        val len = pb.length
        stats.packetsFromApps++
        stats.bytesFromApps += len
        if (!ip.parse(b, len)) {
            stats.droppedPackets++
            return
        }
        when (ip.protocol) {
            IpPacket.PROTO_UDP -> handleUdp(pb)
            IpPacket.PROTO_TCP -> tcp.onPacket(b, ip, scratch)
            IpPacket.PROTO_ICMP, IpPacket.PROTO_ICMPV6 ->
                if (config.mode == CaptureMode.FULL && icmp != null) icmp.onPacket(b, ip, this) else stats.droppedPackets++
            else -> stats.droppedPackets++
        }
    }

    internal fun isVirtualDns(b: ByteArray, off: Int, addrLen: Int): Boolean = when (addrLen) {
        4 -> Bytes.equalRange(b, off, config.virtualDns4, 0, 4)
        16 -> config.virtualDns6 != null && Bytes.equalRange(b, off, config.virtualDns6, 0, 16)
        else -> false
    }

    internal fun upstreamDns(): InetSocketAddress = config.upstreamDns

    internal fun newFlow(
        protocol: Protocol,
        key: FlowKey,
        isVirtualDns: Boolean,
    ): Flow {
        val flow = Flow(
            id = nextFlowId++,
            protocol = protocol,
            ipVersion = key.version,
            localAddress = InetAddress.getByAddress(key.srcAddressBytes()),
            localPort = key.srcPort,
            remoteAddress = InetAddress.getByAddress(key.dstAddressBytes()),
            remotePort = key.dstPort,
            startedAt = now,
            isVirtualDns = isVirtualDns,
        )
        stats.totalFlows++
        stats.activeFlows++
        return flow
    }

    internal fun flowEnded(flow: Flow) {
        if (flow.closed) return
        if (flow.endedAt == 0L) flow.endedAt = now
        flow.closed = true
        stats.activeFlows--
        listener.onFlowClosed(flow)
    }

    /** ICMP-Fluss aus dem aktuellen Paket anlegen (Engine-Thread). Schlüssel: Adressen + Echo-ID. Gesperrt: null. */
    internal fun startIcmpFlow(b: ByteArray, ip: IpPacket, identifier: Int): Flow? {
        scratch.set(ip.version, ip.protocol, b, ip.srcOff, ip.dstOff, ip.addrLen, identifier, 0)
        val key = scratch.copy()
        val flow = newFlow(Protocol.ICMP, key, false)
        if (!policy.allow(flow)) {
            flow.blocked = true
            listener.onFlowStarted(flow)
            flowEnded(flow)
            return null
        }
        listener.onFlowStarted(flow)
        return flow
    }

    /** Für Worker-Threads (ICMP): Fluss beenden, ausgeführt im Engine-Thread. */
    internal fun finishFromWorker(flow: Flow) {
        flow.endedAt = System.currentTimeMillis()
        finishedElsewhere.add(flow)
        selector.wakeup()
    }

    internal fun nextIpId(): Int {
        ipId = (ipId + 1) and 0xFFFF
        return ipId
    }

    /** Schreibt ein fertiges Paket ins TUN. */
    internal fun writeToTun(b: ByteArray, off: Int, len: Int) {
        try {
            io.write(b, off, len)
            packetTap?.onTunWrite(b, off, len)
            stats.packetsToApps++
            stats.bytesToApps += len
        } catch (e: IOException) {
            stats.droppedPackets++
        }
    }

    // ---------------------------------------------------------------- UDP

    private fun handleUdp(pb: PacketBuffer) {
        val b = pb.data
        val l4 = ip.l4Off
        if (ip.end - l4 < 8) {
            stats.droppedPackets++
            return
        }
        val srcPort = Bytes.u16(b, l4)
        val dstPort = Bytes.u16(b, l4 + 2)
        val udpLen = Bytes.u16(b, l4 + 4)
        if (udpLen < 8) {
            stats.droppedPackets++
            return
        }
        val payloadOff = l4 + 8
        val payloadEnd = minOf(l4 + udpLen, ip.end)
        val payloadLen = payloadEnd - payloadOff

        // Schlüssel zuerst für DIESES Paket setzen (sonst gilt der des vorherigen Pakets)
        scratch.set(ip.version, IpPacket.PROTO_UDP, b, ip.srcOff, ip.dstOff, ip.addrLen, srcPort, dstPort)

        // Virtuelle DNS-Anfragen über DnsUpstream (UDP oder DoT), kein Kanal im Selector
        if (dnsUpstream != null && dstPort == 53 && isVirtualDns(b, ip.dstOff, ip.addrLen)) {
            handleUpstreamDns(scratch.copy(), b, payloadOff, payloadLen)
            return
        }

        scratch.set(ip.version, IpPacket.PROTO_UDP, b, ip.srcOff, ip.dstOff, ip.addrLen, srcPort, dstPort)
        var s = udpSessions[scratch]
        if (s == null) {
            val toVirtualDns = isVirtualDns(b, ip.dstOff, ip.addrLen)
            val vdns = toVirtualDns && dstPort == 53
            if ((config.mode == CaptureMode.DNS && !vdns) || (toVirtualDns && !vdns)) {
                stats.droppedPackets++
                return
            }
            s = openUdp(vdns, scratch.copy()) ?: return
        }
        s.lastActive = now
        if (payloadLen <= 0) return
        val view = pb.view
        view.clear()
        view.limit(payloadEnd)
        view.position(payloadOff)
        try {
            s.channel.write(view)
            s.flow.bytesOut += payloadLen
        } catch (e: IOException) {
            closeUdp(s)
        }
    }

    /**
     * DNS-Anfrage über [dnsUpstream] beantworten. Der Upstream-Thread blockiert; die Antwort
     * wird als fertiges IP/UDP-Paket zurück ins TUN geschrieben.
     */
    private fun handleUpstreamDns(key: FlowKey, data: ByteArray, payloadOff: Int, payloadLen: Int) {
        if (payloadLen <= 0) return
        var entry = dnsUpFlows[key]
        if (entry == null) {
            val flow = newFlow(Protocol.UDP, key, isVirtualDns = true)
            entry = DnsUpstreamFlow(key, flow)
            dnsUpFlows[key] = entry
            listener.onFlowStarted(flow)
        }
        entry.lastActive = now
        entry.flow.bytesOut += payloadLen
        val request = data.copyOfRange(payloadOff, payloadOff + payloadLen)
        val upstream = dnsUpstream ?: return
        dnsExecutor?.execute {
            val answer = try {
                upstream.query(request)
            } catch (e: Exception) {
                null
            } ?: return@execute
            if (answer.size > MAX_UDP_PAYLOAD) return@execute
            entry.flow.bytesIn += answer.size
            entry.lastActive = System.currentTimeMillis()
            listener.onDnsResponse(entry.flow, answer)
            val hdr = PacketWriter.ipHeaderLen(key.version) + PacketWriter.UDP_HEADER
            val start = RX_HEADROOM - hdr
            val rx = ByteArray(start + hdr + answer.size)
            val l4 = PacketWriter.writeIp(rx, start, key.version, IpPacket.PROTO_UDP, key.dst, key.src, 8 + answer.size, nextIpId())
            // Nutzdaten zuerst: writeUdp berechnet die Prüfsumme über das Paket
            System.arraycopy(answer, 0, rx, start + hdr, answer.size)
            PacketWriter.writeUdp(rx, start, l4, key.version, key.dstPort, key.srcPort, answer.size)
            writeToTun(rx, start, hdr + answer.size)
        }
    }

    private fun openUdp(virtualDns: Boolean, key: FlowKey): UdpSession? {
        val lastDenied = deniedUdp[key]
        if (lastDenied != null) {
            if (now - lastDenied < DENIED_RETRY_MS) {
                stats.droppedPackets++
                return null
            }
            deniedUdp.remove(key)
        }
        val target = if (virtualDns) {
            config.upstreamDns
        } else {
            InetSocketAddress(InetAddress.getByAddress(key.dstAddressBytes()), key.dstPort)
        }
        val flow = newFlow(Protocol.UDP, key, virtualDns)
        // Virtuelle DNS-Flüsse nie sperren; sonst entscheidet die Policy vor dem Socket
        if (!virtualDns && !policy.allow(flow)) {
            if (deniedUdp.size > DENIED_MAX) deniedUdp.clear()
            deniedUdp[key] = now
            flow.blocked = true
            listener.onFlowStarted(flow)
            flowEnded(flow)
            return null
        }
        val ch = try {
            DatagramChannel.open()
        } catch (e: IOException) {
            return null
        }
        try {
            ch.configureBlocking(false)
            // Ohne Schutz würde der Socket über das eigene VPN laufen (Schleife)
            if (!protector.protect(ch.socket())) throw IOException("protect failed")
            ch.connect(target)
        } catch (e: Exception) {
            runCatching { ch.close() }
            stats.droppedPackets++
            return null
        }
        val s = UdpSession(key, ch, flow, isDns = virtualDns || key.dstPort == 53)
        s.lastActive = now
        s.selectionKey = ch.register(selector, SelectionKey.OP_READ, s)
        udpSessions[key] = s
        listener.onFlowStarted(flow)
        return s
    }

    private fun readUdp(s: UdpSession) {
        val key = s.key
        val hdr = PacketWriter.ipHeaderLen(key.version) + PacketWriter.UDP_HEADER
        var count = 0
        while (count < 32) {
            rxBuf.clear()
            rxBuf.position(RX_HEADROOM)
            val n = try {
                s.channel.read(rxBuf)
            } catch (e: IOException) {
                // z. B. ICMP „Port unreachable“ der Gegenstelle
                closeUdp(s)
                return
            }
            if (n <= 0) break
            count++
            if (n > MAX_UDP_PAYLOAD) continue
            val start = RX_HEADROOM - hdr
            val l4 = PacketWriter.writeIp(rx, start, key.version, IpPacket.PROTO_UDP, key.dst, key.src, 8 + n, nextIpId())
            PacketWriter.writeUdp(rx, start, l4, key.version, key.dstPort, key.srcPort, n)
            writeToTun(rx, start, hdr + n)
            s.flow.bytesIn += n
            s.lastActive = now
            if (s.isDns) {
                s.answered = true
                listener.onDnsResponse(s.flow, rx.copyOfRange(RX_HEADROOM, RX_HEADROOM + n))
            }
        }
    }

    private fun closeUdp(s: UdpSession) {
        udpSessions.remove(s.key)
        s.selectionKey?.cancel()
        runCatching { s.channel.close() }
        flowEnded(s.flow)
    }

    private fun expireUdp() {
        if (udpSessions.isEmpty()) return
        val it = udpSessions.values.iterator()
        while (it.hasNext()) {
            val s = it.next()
            val limit = when {
                s.isDns && s.answered -> DNS_LINGER_MS
                s.isDns -> DNS_TIMEOUT_MS
                else -> UDP_IDLE_MS
            }
            if (now - s.lastActive > limit) {
                it.remove()
                s.selectionKey?.cancel()
                runCatching { s.channel.close() }
                flowEnded(s.flow)
            }
        }
        if (dnsUpFlows.isNotEmpty()) {
            val dit = dnsUpFlows.values.iterator()
            while (dit.hasNext()) {
                val e = dit.next()
                if (now - e.lastActive > DNS_TIMEOUT_MS) {
                    dit.remove()
                    flowEnded(e.flow)
                }
            }
        }
    }

    private fun closeAll() {
        for (s in udpSessions.values) {
            runCatching { s.channel.close() }
            flowEnded(s.flow)
        }
        udpSessions.clear()
        for (e in dnsUpFlows.values) flowEnded(e.flow)
        dnsUpFlows.clear()
        dnsExecutor?.shutdownNow()
        tcp.closeAll()
        icmp?.close()
        runCatching { dnsUpstream?.close() }
        runCatching { selector.close() }
        runCatching { io.close() }
    }

    internal companion object {
        const val POOL_SIZE = 256
        const val MAX_BATCH = 128
        const val TICK_MS = 1000L
        const val IDLE_SELECT_MS = 30_000L
        const val DNS_LINGER_MS = 3_000L
        const val DNS_TIMEOUT_MS = 15_000L
        const val UDP_IDLE_MS = 120_000L
        const val RX_HEADROOM = 64
        const val MAX_UDP_PAYLOAD = 65_535 - 48
        const val RX_SIZE = RX_HEADROOM + 65_536
        const val DENIED_RETRY_MS = 1_000L
        const val DENIED_MAX = 1024
    }
}

class PacketBuffer(size: Int) {
    val data = ByteArray(size)
    val view: ByteBuffer = ByteBuffer.wrap(data)
    var length = 0
}

internal class UdpSession(
    val key: FlowKey,
    val channel: DatagramChannel,
    val flow: Flow,
    val isDns: Boolean,
) {
    var selectionKey: SelectionKey? = null
    var lastActive = 0L
    var answered = false
}

/** DNS-Fluss, dessen Anfragen über [DnsUpstream] laufen. Nur vom Engine-Thread geändert. */
internal class DnsUpstreamFlow(
    val key: FlowKey,
    val flow: Flow,
) {
    @Volatile var lastActive = 0L
}
