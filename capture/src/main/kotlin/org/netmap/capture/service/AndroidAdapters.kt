package org.netmap.capture.service

import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import org.netmap.capture.engine.Flow
import org.netmap.capture.engine.PacketIo
import org.netmap.capture.engine.SocketProtector
import org.netmap.capture.record.UidResolver
import org.netmap.core.model.Protocol
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket

/**
 * TUN-Zugriff. Lesen mit poll() und Timeout, damit der Lese-Thread beim Stoppen nicht
 * in einem blockierenden read() hängen bleibt.
 */
class TunPacketIo(private val pfd: ParcelFileDescriptor) : PacketIo {
    private val fd = pfd.fileDescriptor
    private val input = FileInputStream(fd)
    private val output = FileOutputStream(fd)
    private val pollFds = arrayOf(StructPollfd().apply {
        this.fd = this@TunPacketIo.fd
        events = OsConstants.POLLIN.toShort()
    })
    @Volatile private var closed = false

    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (closed) return -1
        pollFds[0].revents = 0
        val ready = try {
            Os.poll(pollFds, POLL_MS)
        } catch (e: ErrnoException) {
            return if (e.errno == OsConstants.EINTR) 0 else -1
        }
        if (ready == 0) return 0
        val rev = pollFds[0].revents.toInt()
        if (rev and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) return -1
        return try {
            input.read(buf, off, len)
        } catch (e: IOException) {
            -1
        }
    }

    override fun write(buf: ByteArray, off: Int, len: Int) {
        synchronized(output) { output.write(buf, off, len) }
    }

    override fun close() {
        closed = true
        runCatching { pfd.close() }
    }

    private companion object {
        const val POLL_MS = 500
    }
}

class VpnSocketProtector(private val vpn: VpnService) : SocketProtector {
    override fun protect(socket: Socket): Boolean = vpn.protect(socket)
    override fun protect(socket: DatagramSocket): Boolean = vpn.protect(socket)
}

/** UID über die Socket-Tabelle des Kernels (nur für die aktive VPN-App erlaubt, ab Android 10). */
class ConnectivityUidResolver(private val cm: ConnectivityManager) : UidResolver {
    override fun uidOf(flow: Flow): Int {
        val proto = when (flow.protocol) {
            Protocol.TCP -> OsConstants.IPPROTO_TCP
            Protocol.UDP -> OsConstants.IPPROTO_UDP
            else -> return Flow.UID_UNKNOWN
        }
        return try {
            cm.getConnectionOwnerUid(
                proto,
                InetSocketAddress(flow.localAddress, flow.localPort),
                InetSocketAddress(flow.remoteAddress, flow.remotePort),
            )
        } catch (e: Exception) {
            Flow.UID_UNKNOWN
        }
    }
}
