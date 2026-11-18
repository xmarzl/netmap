package org.netmap.capture.engine

import org.junit.Assert.assertTrue
import org.netmap.capture.FakeTun
import org.netmap.capture.TestPackets
import org.netmap.capture.packet.Bytes
import org.netmap.capture.packet.Checksum
import org.netmap.capture.packet.IpPacket
import java.io.ByteArrayOutputStream

/** Minimaler TCP-Client, der „die App“ spielt: spricht über das Fake-TUN mit der Engine. */
class AppTcpClient(
    private val tun: FakeTun,
    private val src: String,
    private val sPort: Int,
    private val dst: String,
    private val dPort: Int,
) {
    var seq = 100_000
    var rcvNxt = 0
    var peerAcked = 0
    var peerWindow = 0
    var finReceived = false
    var reset = false
    var synAckMss = 0
    var autoAck = true
    val received = ByteArrayOutputStream()
    val seenSeqs = ArrayList<Int>()
    private val ip = IpPacket()

    private fun send(flags: Int, payload: ByteArray = ByteArray(0), s: Int = seq, mss: Int = 0, window: Int = 65535) {
        tun.toEngine.put(TestPackets.tcp(src, sPort, dst, dPort, s, rcvNxt, flags, window, payload, mss))
    }

    fun connect(): Boolean {
        send(SYN, mss = 1460)
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val p = tun.next(500) ?: continue
            if (!ip.parse(p, p.size) || ip.protocol != 6) continue
            val l4 = ip.l4Off
            val flags = p[l4 + 13].toInt() and 0xFF
            if (flags and RST != 0) {
                reset = true
                return false
            }
            if (flags and (SYN or ACK) == (SYN or ACK)) {
                assertTrue(Checksum.verifyTransport(p, ip.srcOff, ip.dstOff, ip.addrLen, 6, l4, ip.end - l4))
                assertTrue(Bytes.u32(p, l4 + 8) == seq + 1)
                if ((p[l4 + 12].toInt() ushr 4) * 4 >= 24 && p[l4 + 20].toInt() == 2) synAckMss = Bytes.u16(p, l4 + 22)
                rcvNxt = Bytes.u32(p, l4 + 4) + 1
                seq += 1
                peerWindow = Bytes.u16(p, l4 + 14)
                peerAcked = seq
                send(ACK)
                return true
            }
        }
        return false
    }

    /** Verarbeitet eingehende Pakete bis [until] erfüllt ist oder die Zeit abläuft. */
    fun pump(timeoutMs: Long = 5000, until: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!until()) {
            if (System.currentTimeMillis() > deadline) return false
            val p = tun.next(100) ?: continue
            handle(p)
        }
        return true
    }

    private fun handle(p: ByteArray) {
        if (!ip.parse(p, p.size) || ip.protocol != 6) return
        val l4 = ip.l4Off
        assertTrue("TCP-Prüfsumme", Checksum.verifyTransport(p, ip.srcOff, ip.dstOff, ip.addrLen, 6, l4, ip.end - l4))
        if (ip.version == 4) assertTrue("IP-Prüfsumme", Checksum.finish(Checksum.sum(p, 0, 20)) == 0)
        val flags = p[l4 + 13].toInt() and 0xFF
        val s = Bytes.u32(p, l4 + 4)
        val a = Bytes.u32(p, l4 + 8)
        val dataOff = ((p[l4 + 12].toInt() ushr 4) and 0xF) * 4
        val len = ip.end - l4 - dataOff
        if (flags and RST != 0) {
            reset = true
            return
        }
        if (flags and ACK != 0 && a - peerAcked > 0) peerAcked = a
        peerWindow = Bytes.u16(p, l4 + 14)
        if (len > 0) {
            seenSeqs += s
            if (s == rcvNxt) {
                received.write(p, l4 + dataOff, len)
                rcvNxt += len
            }
            if (autoAck) send(ACK)
        }
        if (flags and FIN != 0 && s + len == rcvNxt) {
            rcvNxt += 1
            finReceived = true
            send(ACK)
        }
    }

    /** Sendet Daten unter Beachtung des Fensters der Engine, mit Neuübertragung. */
    fun write(data: ByteArray, segment: Int = 1400, timeoutMs: Long = 20_000): Boolean {
        val base = seq
        var acked = 0
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastProgress = System.currentTimeMillis()
        var nextToSend = 0
        while (acked < data.size) {
            if (System.currentTimeMillis() > deadline) return false
            while (nextToSend < data.size && nextToSend - acked < maxOf(peerWindow, 1)) {
                val n = minOf(segment, data.size - nextToSend, maxOf(peerWindow - (nextToSend - acked), 1))
                send(PSH or ACK, data.copyOfRange(nextToSend, nextToSend + n), base + nextToSend)
                nextToSend += n
            }
            val p = tun.next(50)
            if (p != null) handle(p)
            val nowAcked = peerAcked - base
            if (nowAcked > acked) {
                acked = nowAcked
                lastProgress = System.currentTimeMillis()
            } else if (System.currentTimeMillis() - lastProgress > 200) {
                nextToSend = acked // Go-Back-N
                lastProgress = System.currentTimeMillis()
            }
        }
        seq = base + data.size
        return true
    }

    fun fin() {
        send(FIN or ACK)
        seq += 1
    }

    fun rst() = send(RST or ACK)

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val PSH = 0x08
        const val ACK = 0x10
    }
}
