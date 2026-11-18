package org.netmap.capture.engine

import org.netmap.capture.packet.IpPacket

/** Leitet ICMP-Echo (Ping) weiter. Android-Implementierung in :capture (Ping-Sockets). */
interface IcmpForwarder {
    fun onPacket(b: ByteArray, ip: IpPacket, engine: TunEngine)
    fun close()
}
