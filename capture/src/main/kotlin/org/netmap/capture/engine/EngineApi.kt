package org.netmap.capture.engine

import org.netmap.core.model.CaptureMode
import org.netmap.core.model.Protocol
import java.io.Closeable
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Abstraktion des TUN-Geräts. Auf Android ein ParcelFileDescriptor, in Tests eine Warteschlange. */
interface PacketIo : Closeable {
    /** Liest ein Paket. Rückgabe: Länge, 0 = gerade nichts (Timeout), -1 = geschlossen. */
    fun read(buf: ByteArray, off: Int, len: Int): Int

    /** Schreibt ein Paket. Muss thread-sicher sein. */
    fun write(buf: ByteArray, off: Int, len: Int)
}

/** Schützt Sockets vor dem eigenen VPN (VpnService.protect). */
interface SocketProtector {
    fun protect(socket: Socket): Boolean
    fun protect(socket: DatagramSocket): Boolean

    companion object {
        val NONE = object : SocketProtector {
            override fun protect(socket: Socket) = true
            override fun protect(socket: DatagramSocket) = true
        }
    }
}

class EngineConfig(
    val mode: CaptureMode,
    /** Virtuelle DNS-Adresse im Tunnel (4 Byte). */
    val virtualDns4: ByteArray,
    /** Virtuelle IPv6-DNS-Adresse (16 Byte) oder null. */
    val virtualDns6: ByteArray?,
    /** Echter DNS-Server, an den Anfragen an die virtuelle Adresse gehen. */
    val upstreamDns: InetSocketAddress,
    val mtu: Int = DEFAULT_MTU,
) {
    companion object {
        const val DEFAULT_MTU = 1500
    }
}

/**
 * Eine Verbindung (Fluss). Wird vom Engine-Thread angelegt und gezählt,
 * vom Recorder gelesen und um App, Domain und Ort ergänzt.
 */
class Flow(
    val id: Long,
    val protocol: Protocol,
    val ipVersion: Int,
    val localAddress: InetAddress,
    val localPort: Int,
    /** Ziel aus Sicht der App (bei DNS: die virtuelle Adresse). */
    val remoteAddress: InetAddress,
    val remotePort: Int,
    val startedAt: Long,
    /** Anfrage an den virtuellen DNS-Server im Tunnel. */
    val isVirtualDns: Boolean,
) {
    @Volatile var bytesOut = 0L
    @Volatile var bytesIn = 0L
    @Volatile var endedAt = 0L
    @Volatile var closed = false
    /** Von der [FlowPolicy] gesperrt; der Recorder schreibt dann Status BLOCKED. */
    @Volatile var blocked = false

    // Ab hier nur vom Recorder-Thread benutzt
    var uid = UID_UNKNOWN
    var dbId = 0L
    var domain: String? = null
    var sni: String? = null
    var alpn: String? = null
    var httpLine: String? = null
    var writtenBytesOut = -1L
    var writtenBytesIn = -1L
    var dirty = false

    val durationMs: Long get() = (if (endedAt > 0) endedAt else System.currentTimeMillis()) - startedAt

    companion object {
        const val UID_UNKNOWN = -1
    }
}

/** Entscheidet pro neuer Verbindung, ob sie aufgebaut wird. Wird nur einmal pro Fluss gerufen. */
fun interface FlowPolicy {
    fun allow(flow: Flow): Boolean
}

/**
 * Optionaler Beobachter für jedes Paket, das die Engine liest (aus dem TUN) oder schreibt (ins TUN).
 * Aufrufe kommen aus dem Lese- bzw. Engine-Thread und dürfen nicht blockieren; die Daten werden
 * vom Aufrufer kopiert, wenn sie über den Aufruf hinaus gebraucht werden.
 */
interface PacketTap {
    /** Paket, das die Engine gerade aus dem TUN gelesen hat (von einer App). */
    fun onTunRead(data: ByteArray, off: Int, len: Int)

    /** Paket, das die Engine gerade ins TUN geschrieben hat (zu einer App). */
    fun onTunWrite(data: ByteArray, off: Int, len: Int)
}

/** Ereignisse der Engine. Aufrufe kommen aus dem Engine-Thread und dürfen nicht blockieren. */
interface EngineListener {
    fun onFlowStarted(flow: Flow)

    /** Erste Nutzdaten einer TCP-Verbindung (für SNI/Host). */
    fun onFlowPayload(flow: Flow, data: ByteArray)

    /** Eine DNS-Antwort (Kopie der UDP-Nutzdaten). */
    fun onDnsResponse(flow: Flow, payload: ByteArray)

    fun onFlowClosed(flow: Flow)
}

/** Laufzeitzähler, vom Engine-Thread geschrieben, von außen gelesen. */
class EngineStats {
    @Volatile var packetsFromApps = 0L
    @Volatile var packetsToApps = 0L
    @Volatile var bytesFromApps = 0L
    @Volatile var bytesToApps = 0L
    @Volatile var activeFlows = 0
    @Volatile var totalFlows = 0L
    @Volatile var droppedPackets = 0L
}
