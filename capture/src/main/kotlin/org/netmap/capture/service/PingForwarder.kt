package org.netmap.capture.service

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import org.netmap.capture.engine.Flow
import org.netmap.capture.engine.IcmpForwarder
import org.netmap.capture.engine.TunEngine
import org.netmap.capture.packet.Bytes
import org.netmap.capture.packet.Checksum
import org.netmap.capture.packet.IpPacket
import org.netmap.capture.packet.PacketWriter
import java.io.FileDescriptor
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Leitet ICMP-Echo (Ping, IPv4 und IPv6) über unprivilegierte Ping-Sockets weiter
 * (SOCK_DGRAM + IPPROTO_ICMP; Android erlaubt sie allen Apps). Andere ICMP-Typen werden verworfen.
 * Ping ist selten, deshalb ein kleiner Thread-Pool statt Einbindung in den Selector.
 */
class PingForwarder : IcmpForwarder {
    private val pool = ThreadPoolExecutor(
        0, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64), ThreadPoolExecutor.DiscardPolicy(),
    )

    override fun onPacket(b: ByteArray, ip: IpPacket, engine: TunEngine) {
        val l4 = ip.l4Off
        val len = ip.end - l4
        if (len < 8) return
        val type = b[l4].toInt() and 0xFF
        val isEcho = (ip.version == 4 && type == 8) || (ip.version == 6 && type == 128)
        if (!isEcho) return
        val src = b.copyOfRange(ip.srcOff, ip.srcOff + ip.addrLen)
        val dst = b.copyOfRange(ip.dstOff, ip.dstOff + ip.addrLen)
        val request = b.copyOfRange(l4, ip.end)
        val flow = engine.startIcmpFlow(b, ip, Bytes.u16(b, l4 + 4)) ?: return
        flow.bytesOut = len.toLong()
        val version = ip.version
        pool.execute { echo(version, src, dst, request, engine, flow) }
    }

    private fun echo(version: Int, src: ByteArray, dst: ByteArray, request: ByteArray, engine: TunEngine, flow: Flow) {
        var fd: FileDescriptor? = null
        try {
            fd = if (version == 4) {
                Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMP)
            } else {
                Os.socket(OsConstants.AF_INET6, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMPV6)
            }
            Os.sendto(fd, request, 0, request.size, 0, InetAddress.getByAddress(dst), 0)
            val poll = arrayOf(StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() })
            if (Os.poll(poll, TIMEOUT_MS) <= 0) return
            val reply = ByteArray(2048)
            val n = Os.recvfrom(fd, reply, 0, reply.size, 0, null)
            if (n < 8) return
            // Der Kernel ersetzt die Echo-ID durch die Socket-ID: Original wiederherstellen
            reply[4] = request[4]
            reply[5] = request[5]
            val proto = if (version == 4) IpPacket.PROTO_ICMP else IpPacket.PROTO_ICMPV6
            val ipLen = PacketWriter.ipHeaderLen(version)
            val out = ByteArray(ipLen + n)
            val l4 = PacketWriter.writeIp(out, 0, version, proto, dst, src, n, 0)
            System.arraycopy(reply, 0, out, l4, n)
            out[l4 + 2] = 0
            out[l4 + 3] = 0
            val cs = if (version == 4) {
                Checksum.finish(Checksum.sum(out, l4, n))
            } else {
                Checksum.transport(out, 8, 24, 16, proto, l4, n)
            }
            Bytes.put16(out, l4 + 2, cs)
            engine.writeToTun(out, 0, out.size)
            flow.bytesIn = n.toLong()
        } catch (e: ErrnoException) {
            // Netz nicht erreichbar o. Ä.: keine Antwort, wie bei echtem Paketverlust
        } catch (e: Exception) {
            // ebenso
        } finally {
            fd?.let { runCatching { Os.close(it) } }
            engine.finishFromWorker(flow)
        }
    }

    override fun close() {
        pool.shutdownNow()
    }

    private companion object {
        const val TIMEOUT_MS = 4000
    }
}
