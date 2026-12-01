package org.netmap.capture.engine

import org.netmap.capture.packet.Bytes
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.packet.PacketWriter
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.Protocol
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardSocketOptions
import java.nio.channels.SelectionKey
import java.nio.channels.SocketChannel
import java.security.SecureRandom

/**
 * Userspace-TCP zwischen App (über das TUN) und einem echten Socket zur Gegenstelle.
 *
 * Zur App hin spielt der Relay die Gegenstelle: SYN → (Socket verbunden) → SYN-ACK, Daten mit
 * Bestätigung und Fenster, FIN/RST in beide Richtungen, Neuübertragung nach Timeout (Go-Back-N).
 * Ohne Window-Scaling und ohne SACK: der Weg App ↔ TUN ist lokal und praktisch verlustfrei,
 * 64 KB Fenster reichen für volle Geschwindigkeit.
 *
 * Läuft nur im Engine-Thread. Pro Paket keine Allokation; pro Verbindung zwei Ringpuffer.
 */
internal class TcpRelay(
    private val engine: TunEngine,
    private val protector: SocketProtector,
    private val listener: EngineListener,
) {
    private val sessions = HashMap<FlowKey, TcpSession>()
    private val timed = LinkedHashSet<TcpSession>()
    private val out = ByteArray(maxOf(engine.mtu, 1500) + 128)
    private val random = SecureRandom()
    private var lastTimerCheck = 0L

    val isEmpty: Boolean get() = sessions.isEmpty()
    val size: Int get() = sessions.size

    fun nextTimeout(default: Long): Long = if (timed.isEmpty()) default else TIMER_GRANULARITY_MS

    // ------------------------------------------------------------------ Pakete von der App

    fun onPacket(b: ByteArray, ip: IpPacket, scratch: FlowKey) {
        val l4 = ip.l4Off
        if (ip.end - l4 < 20) return
        val srcPort = Bytes.u16(b, l4)
        val dstPort = Bytes.u16(b, l4 + 2)
        val seq = Bytes.u32(b, l4 + 4)
        val ack = Bytes.u32(b, l4 + 8)
        val dataOff = ((b[l4 + 12].toInt() ushr 4) and 0xF) * 4
        if (dataOff < 20 || l4 + dataOff > ip.end) return
        val flags = b[l4 + 13].toInt() and 0xFF
        val window = Bytes.u16(b, l4 + 14)
        val payloadOff = l4 + dataOff
        val payloadLen = ip.end - payloadOff

        scratch.set(ip.version, IpPacket.PROTO_TCP, b, ip.srcOff, ip.dstOff, ip.addrLen, srcPort, dstPort)
        val s = sessions[scratch]
        if (s == null) {
            if (flags and RST != 0) return
            if (flags and SYN != 0 && flags and ACK == 0) {
                open(b, ip, l4, dataOff, seq, window, scratch)
            } else {
                sendRstFor(b, l4, ip.end, scratch)
            }
            return
        }
        s.lastActive = engine.now

        if (flags and RST != 0) {
            abort(s, notifyApp = false)
            return
        }
        if (flags and SYN != 0) {
            // Wiederholtes SYN: SYN-ACK erneut senden, falls schon verbunden
            if (s.state == SYN_ACK_SENT) sendSynAck(s)
            return
        }
        if (flags and ACK != 0) onAck(s, ack, window)
        if (s.closed) return
        if (payloadLen > 0) {
            onData(s, b, payloadOff, payloadLen, seq)
        } else if (flags and FIN == 0 && seq == s.rcvNxt - 1 && s.state == ESTABLISHED) {
            sendAck(s) // Keepalive
        }
        if (flags and FIN != 0) onFin(s, seq + payloadLen)
        if (s.closed) return
        pumpToApp(s)
        maybeFinish(s)
    }

    private fun open(b: ByteArray, ip: IpPacket, l4: Int, dataOff: Int, seq: Int, window: Int, scratch: FlowKey) {
        val toVirtualDns = engine.isVirtualDns(b, ip.dstOff, ip.addrLen)
        val vdns = toVirtualDns && scratch.dstPort == 53
        // DNS-over-TLS (853) u. Ä. an die virtuelle Adresse sofort ablehnen: der Resolver fällt dann
        // auf normales DNS zurück, das NetMap sieht. Kein Log-Eintrag.
        if ((engine.mode == CaptureMode.DNS && !vdns) || (toVirtualDns && !vdns)) {
            sendRstFor(b, l4, ip.end, scratch)
            return
        }
        if (sessions.size >= MAX_SESSIONS) {
            sendRstFor(b, l4, ip.end, scratch)
            return
        }
        val key = scratch.copy()
        val target = if (vdns) {
            InetSocketAddress(engine.upstreamDns().address, 53)
        } else {
            InetSocketAddress(InetAddress.getByAddress(key.dstAddressBytes()), key.dstPort)
        }
        val flow = engine.newFlow(Protocol.TCP, key, vdns)
        // Virtuelle DNS-Flüsse nie sperren; sonst RST an die App und kein Socket
        if (!vdns && !engine.policy.allow(flow)) {
            flow.blocked = true
            listener.onFlowStarted(flow)
            engine.flowEnded(flow)
            sendRstFor(b, l4, ip.end, key)
            return
        }
        val ch = try {
            SocketChannel.open()
        } catch (e: IOException) {
            sendRstFor(b, l4, ip.end, key)
            return
        }
        val ourMss = engine.mtu - PacketWriter.ipHeaderLen(key.version) - PacketWriter.TCP_HEADER
        val s = TcpSession(key, flow, ch)
        s.rcvNxt = seq + 1
        s.appWindow = window
        s.mss = minOf(parseMss(b, l4, dataOff, key.version), ourMss)
        s.ourMss = ourMss
        s.iss = random.nextInt()
        s.sndUna = s.iss
        s.lastActive = engine.now
        // IPv6 ohne Verbindung schnell abbrechen: die App weicht dann auf IPv4 aus, statt 20 s zu warten
        s.deadline = engine.now + if (key.version == 6) CONNECT_TIMEOUT_V6_MS else CONNECT_TIMEOUT_MS
        sessions[key] = s
        listener.onFlowStarted(s.flow)
        try {
            ch.configureBlocking(false)
            if (!protector.protect(ch.socket())) throw IOException("protect failed")
            ch.setOption(StandardSocketOptions.TCP_NODELAY, true)
            s.selectionKey = ch.register(engine.selector, 0, s)
            if (ch.connect(target)) onConnected(s) else updateInterest(s)
        } catch (e: Exception) {
            abort(s, notifyApp = true)
        }
    }

    private fun parseMss(b: ByteArray, l4: Int, dataOff: Int, version: Int): Int {
        var p = l4 + 20
        val end = l4 + dataOff
        while (p < end) {
            val kind = b[p].toInt() and 0xFF
            if (kind == 0) break
            if (kind == 1) {
                p++
                continue
            }
            if (p + 1 >= end) break
            val len = b[p + 1].toInt() and 0xFF
            if (len < 2 || p + len > end) break
            if (kind == 2 && len == 4) return Bytes.u16(b, p + 2).coerceAtLeast(64)
            p += len
        }
        return if (version == 4) 536 else 1220
    }

    private fun onConnected(s: TcpSession) {
        s.state = SYN_ACK_SENT
        s.deadline = engine.now + HANDSHAKE_TIMEOUT_MS
        sendSynAck(s)
        updateInterest(s)
    }

    private fun onAck(s: TcpSession, ack: Int, window: Int) {
        if (s.state == SYN_ACK_SENT) {
            if (ack != s.iss + 1) return
            s.state = ESTABLISHED
            s.sndUna = s.iss + 1
            s.deadline = 0
            disarm(s)
        }
        if (s.state != ESTABLISHED) return
        s.appWindow = window
        val acked = ack - s.sndUna
        val inFlight = s.dataSent + (if (s.finSent && !s.finAcked) 1 else 0)
        if (acked in 1..inFlight) {
            val dataAcked = minOf(acked, s.dataSent)
            s.toApp.discard(dataAcked)
            s.dataSent -= dataAcked
            s.sndUna += dataAcked
            if (acked > dataAcked) {
                s.finAcked = true
                s.sndUna += 1
            }
            s.retries = 0
            s.rto = INITIAL_RTO_MS
            if (s.dataSent > 0 || (s.finSent && !s.finAcked)) arm(s, engine.now + s.rto) else disarm(s)
            if (!s.remoteEof) updateInterest(s)
        }
    }

    private fun onData(s: TcpSession, b: ByteArray, off: Int, len: Int, seq: Int) {
        if (s.state != ESTABLISHED || s.finFromApp) {
            if (s.state == ESTABLISHED) sendAck(s)
            return
        }
        val diff = seq - s.rcvNxt
        if (diff > 0) {
            // Lücke: doppelte Bestätigung, die App sendet neu
            sendAck(s)
            return
        }
        val skip = -diff
        if (skip >= len) {
            sendAck(s)
            return
        }
        val n = minOf(len - skip, s.toRemote.free)
        if (n > 0) {
            collectServerName(s, b, off + skip, n)
            s.toRemote.write(b, off + skip, n)
            s.rcvNxt += n
            s.flow.bytesOut += n
            flushToRemote(s)
            if (s.closed) return
        }
        sendAck(s)
    }

    private fun onFin(s: TcpSession, finSeq: Int) {
        if (s.state != ESTABLISHED) return
        if (s.finFromApp) {
            sendAck(s)
            return
        }
        if (finSeq != s.rcvNxt) return // Daten fehlen noch
        s.rcvNxt += 1
        s.finFromApp = true
        sendAck(s)
        flushToRemote(s)
    }

    /** Sammelt den Anfang des Datenstroms (TLS-ClientHello kann über mehrere Segmente gehen). */
    private fun collectServerName(s: TcpSession, b: ByteArray, off: Int, n: Int) {
        if (s.sniDone) return
        var buf = s.sniBuf
        if (buf == null) {
            if (b[off].toInt() != 0x16) {
                // Kein TLS: erste Bytes (HTTP-Host o. Ä.) genügen
                listener.onFlowPayload(s.flow, b.copyOfRange(off, off + minOf(n, 2048)))
                s.sniDone = true
                return
            }
            buf = ByteArray(SNI_MAX)
            s.sniBuf = buf
        }
        val take = minOf(n, buf.size - s.sniLen)
        System.arraycopy(b, off, buf, s.sniLen, take)
        s.sniLen += take
        s.sniSegments++
        val needed = if (s.sniLen >= 5) minOf(5 + Bytes.u16(buf, 3), SNI_MAX) else Int.MAX_VALUE
        if (s.sniLen >= needed || s.sniLen == buf.size || s.sniSegments >= SNI_MAX_SEGMENTS) {
            listener.onFlowPayload(s.flow, buf.copyOf(minOf(s.sniLen, needed)))
            s.sniBuf = null
            s.sniDone = true
        }
    }

    // ------------------------------------------------------------------ Socket-Ereignisse

    fun onSelected(s: TcpSession, key: SelectionKey) {
        if (s.closed) return
        if (key.isConnectable) {
            try {
                if (!s.channel.finishConnect()) return
            } catch (e: IOException) {
                abort(s, notifyApp = true)
                return
            }
            onConnected(s)
        }
        if (s.closed) return
        if (key.isValid && key.isWritable) flushToRemote(s)
        if (s.closed) return
        if (key.isValid && key.isReadable) readFromRemote(s)
        if (s.closed) return
        pumpToApp(s)
        maybeFinish(s)
    }

    private fun readFromRemote(s: TcpSession) {
        var total = 0
        try {
            while (s.toApp.free > 0) {
                val n = s.toApp.readFrom(s.channel)
                if (n < 0) {
                    s.remoteEof = true
                    break
                }
                if (n == 0) break
                total += n
            }
        } catch (e: IOException) {
            abort(s, notifyApp = true)
            return
        }
        if (total > 0) {
            s.flow.bytesIn += total
            s.lastActive = engine.now
        }
        updateInterest(s)
    }

    private fun flushToRemote(s: TcpSession) {
        if (s.state == CONNECTING) return
        try {
            while (s.toRemote.size > 0) {
                if (s.toRemote.writeTo(s.channel) <= 0) break
            }
            if (s.toRemote.size == 0 && s.finFromApp && !s.outputShutdown) {
                s.outputShutdown = true
                s.channel.shutdownOutput()
            }
        } catch (e: IOException) {
            abort(s, notifyApp = true)
            return
        }
        updateInterest(s)
        // Fenster wieder offen: App benachrichtigen, damit sie weitersendet
        if (s.state == ESTABLISHED && s.lastAdvertised < s.mss && s.toRemote.free >= s.mss) sendAck(s)
    }

    private fun updateInterest(s: TcpSession) {
        val k = s.selectionKey ?: return
        if (!k.isValid) return
        var ops = 0
        if (s.state == CONNECTING) {
            ops = SelectionKey.OP_CONNECT
        } else {
            if (!s.remoteEof && s.toApp.free > 0) ops = ops or SelectionKey.OP_READ
            if (s.toRemote.size > 0) ops = ops or SelectionKey.OP_WRITE
        }
        if (k.interestOps() != ops) k.interestOps(ops)
    }

    // ------------------------------------------------------------------ Senden zur App

    private fun pumpToApp(s: TcpSession) {
        if (s.state != ESTABLISHED) return
        while (true) {
            val unsent = s.toApp.size - s.dataSent
            val room = s.appWindow - s.dataSent
            if (unsent <= 0 || room <= 0) break
            val len = minOf(unsent, s.mss, room)
            sendData(s, s.dataSent, len)
            s.dataSent += len
            if (!s.armed) arm(s, engine.now + s.rto)
        }
        if (s.remoteEof && !s.finSent && s.toApp.size == s.dataSent) {
            s.finSent = true
            sendControl(s, FIN or ACK, s.sndUna + s.dataSent, s.rcvNxt, 0)
            if (!s.armed) arm(s, engine.now + s.rto)
        }
        // Null-Fenster: später ein Byte als Fensterprobe senden
        if (s.appWindow == 0 && s.toApp.size > s.dataSent && !s.armed) arm(s, engine.now + PERSIST_MS)
    }

    private fun sendData(s: TcpSession, ringOffset: Int, len: Int) {
        val k = s.key
        val l4 = PacketWriter.writeIp(out, 0, k.version, IpPacket.PROTO_TCP, k.dst, k.src, PacketWriter.TCP_HEADER + len, engine.nextIpId())
        s.toApp.copyOut(ringOffset, out, l4 + PacketWriter.TCP_HEADER, len)
        val win = s.toRemote.free
        PacketWriter.writeTcp(out, 0, l4, k.version, k.dstPort, k.srcPort, s.sndUna + ringOffset, s.rcvNxt, ACK or PSH, win, 0, len)
        s.lastAdvertised = win
        engine.writeToTun(out, 0, l4 + PacketWriter.TCP_HEADER + len)
    }

    private fun sendAck(s: TcpSession) = sendControl(s, ACK, s.sndUna + s.dataSent + (if (s.finSent) 1 else 0), s.rcvNxt, 0)

    private fun sendSynAck(s: TcpSession) {
        sendControl(s, SYN or ACK, s.iss, s.rcvNxt, s.ourMss)
        arm(s, engine.now + s.rto)
    }

    private fun sendControl(s: TcpSession, flags: Int, seq: Int, ack: Int, mss: Int) {
        val k = s.key
        val hdr = if (mss > 0) PacketWriter.TCP_HEADER + 4 else PacketWriter.TCP_HEADER
        val l4 = PacketWriter.writeIp(out, 0, k.version, IpPacket.PROTO_TCP, k.dst, k.src, hdr, engine.nextIpId())
        val win = if (flags and RST != 0) 0 else s.toRemote.free
        PacketWriter.writeTcp(out, 0, l4, k.version, k.dstPort, k.srcPort, seq, ack, flags, win, mss, 0)
        s.lastAdvertised = win
        engine.writeToTun(out, 0, l4 + hdr)
    }

    /** RST als Antwort auf ein Segment ohne Sitzung (RFC 9293, „Reset Generation“). */
    fun sendRstFor(b: ByteArray, l4: Int, end: Int, key: FlowKey) {
        val flags = b[l4 + 13].toInt()
        if (flags and RST != 0) return
        val seq = Bytes.u32(b, l4 + 4)
        val ack = Bytes.u32(b, l4 + 8)
        val dataOff = ((b[l4 + 12].toInt() ushr 4) and 0xF) * 4
        val payload = maxOf(0, end - l4 - dataOff)
        val segLen = payload + (if (flags and SYN != 0) 1 else 0) + (if (flags and FIN != 0) 1 else 0)
        val rSeq: Int
        val rAck: Int
        val rFlags: Int
        if (flags and ACK != 0) {
            rSeq = ack
            rAck = 0
            rFlags = RST
        } else {
            rSeq = 0
            rAck = seq + segLen
            rFlags = RST or ACK
        }
        val l4Out = PacketWriter.writeIp(out, 0, key.version, IpPacket.PROTO_TCP, key.dst, key.src, PacketWriter.TCP_HEADER, engine.nextIpId())
        val hdr = PacketWriter.writeTcp(out, 0, l4Out, key.version, key.dstPort, key.srcPort, rSeq, rAck, rFlags, 0, 0, 0)
        engine.writeToTun(out, 0, l4Out + hdr)
    }

    // ------------------------------------------------------------------ Zeitgeber

    private fun arm(s: TcpSession, at: Long) {
        s.timerAt = at
        s.armed = true
        timed.add(s)
    }

    private fun disarm(s: TcpSession) {
        s.armed = false
        s.timerAt = 0
        timed.remove(s)
    }

    fun onTimer(now: Long) {
        if (timed.isEmpty() || now - lastTimerCheck < TIMER_GRANULARITY_MS) return
        lastTimerCheck = now
        val due = ArrayList<TcpSession>(4)
        for (s in timed) if (now >= s.timerAt) due += s
        for (s in due) {
            if (s.closed) {
                timed.remove(s)
                continue
            }
            disarm(s)
            retransmit(s, now)
        }
    }

    private fun retransmit(s: TcpSession, now: Long) {
        if (s.state == SYN_ACK_SENT) {
            if (++s.retries > MAX_RETRIES) return abort(s, notifyApp = true)
            s.rto = minOf(s.rto * 2, MAX_RTO_MS)
            sendSynAck(s)
            return
        }
        if (s.state != ESTABLISHED) return
        val zeroWindow = s.appWindow == 0
        if (!zeroWindow && ++s.retries > MAX_RETRIES) return abort(s, notifyApp = true)
        s.rto = minOf(s.rto * 2, MAX_RTO_MS)
        // Go-Back-N: alles Unbestätigte erneut senden
        s.dataSent = 0
        if (s.finSent && !s.finAcked) s.finSent = false
        if (zeroWindow && s.toApp.size > 0) {
            // Fensterprobe mit einem Byte
            sendData(s, 0, 1)
            s.dataSent = 1
            arm(s, now + s.rto)
        } else {
            pumpToApp(s)
            if (!s.armed && (s.dataSent > 0 || (s.finSent && !s.finAcked))) arm(s, now + s.rto)
        }
    }

    /** Einmal pro Sekunde: hängende Verbindungsaufbauten und alte Verbindungen beenden. */
    fun expire(now: Long) {
        if (sessions.isEmpty()) return
        var victims: ArrayList<TcpSession>? = null
        for (s in sessions.values) {
            val idle = now - s.lastActive
            val dead = when {
                s.deadline > 0 && now > s.deadline -> true
                s.finFromApp || s.finSent -> idle > HALF_CLOSED_IDLE_MS
                else -> idle > IDLE_MS
            }
            if (dead) (victims ?: ArrayList<TcpSession>().also { victims = it }) += s
        }
        victims?.forEach { abort(it, notifyApp = true) }
    }

    // ------------------------------------------------------------------ Abbau

    private fun maybeFinish(s: TcpSession) {
        if (!s.closed && s.finFromApp && s.finSent && s.finAcked && s.toRemote.size == 0) close(s)
    }

    private fun abort(s: TcpSession, notifyApp: Boolean) {
        if (s.closed) return
        if (notifyApp && s.state != CONNECTING) {
            sendControl(s, RST or ACK, s.sndUna + s.dataSent, s.rcvNxt, 0)
        } else if (notifyApp) {
            // Verbindung kam nicht zustande: RST auf das SYN der App
            sendControl(s, RST or ACK, 0, s.rcvNxt, 0)
        }
        // Gegenstelle per RST statt FIN schließen
        runCatching { s.channel.socket().setSoLinger(true, 0) }
        close(s)
    }

    private fun close(s: TcpSession) {
        if (s.closed) return
        s.closed = true
        sessions.remove(s.key)
        timed.remove(s)
        s.selectionKey?.cancel()
        runCatching { s.channel.close() }
        engine.flowEnded(s.flow)
    }

    fun closeAll() {
        for (s in ArrayList(sessions.values)) {
            runCatching { s.channel.socket().setSoLinger(true, 0) }
            close(s)
        }
    }

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val PSH = 0x08
        const val ACK = 0x10

        const val CONNECTING = 0
        const val SYN_ACK_SENT = 1
        const val ESTABLISHED = 2

        const val BUFFER = 32 * 1024
        const val MAX_SESSIONS = 4096
        const val INITIAL_RTO_MS = 400L
        const val MAX_RTO_MS = 8_000L
        const val MAX_RETRIES = 10
        const val PERSIST_MS = 500L
        const val TIMER_GRANULARITY_MS = 50L
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val CONNECT_TIMEOUT_V6_MS = 4_000L
        const val HANDSHAKE_TIMEOUT_MS = 30_000L
        const val HALF_CLOSED_IDLE_MS = 60_000L
        const val IDLE_MS = 2 * 60 * 60_000L
        const val SNI_MAX = 16 * 1024 + 5
        const val SNI_MAX_SEGMENTS = 8
    }
}

internal class TcpSession(val key: FlowKey, val flow: Flow, val channel: SocketChannel) {
    var selectionKey: SelectionKey? = null
    var state = TcpRelay.CONNECTING
    var closed = false
    var lastActive = 0L
    /** Frist für Verbindungsaufbau/Handshake, 0 = keine. */
    var deadline = 0L

    // App → Gegenstelle
    var rcvNxt = 0
    val toRemote = ByteRing(TcpRelay.BUFFER)
    var finFromApp = false
    var outputShutdown = false
    var lastAdvertised = 0

    // Gegenstelle → App
    val toApp = ByteRing(TcpRelay.BUFFER)
    var iss = 0
    /** Sequenznummer des ersten Bytes im Ringpuffer. */
    var sndUna = 0
    /** Bereits gesendete, unbestätigte Bytes am Anfang des Ringpuffers. */
    var dataSent = 0
    var appWindow = 0
    var mss = 536
    var ourMss = 1460
    var remoteEof = false
    var finSent = false
    var finAcked = false

    // Neuübertragung
    var rto = TcpRelay.INITIAL_RTO_MS
    var retries = 0
    var armed = false
    var timerAt = 0L

    // Servername
    var sniBuf: ByteArray? = null
    var sniLen = 0
    var sniSegments = 0
    var sniDone = false
}
