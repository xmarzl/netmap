package org.netmap.capture.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import org.netmap.core.model.NetType

/**
 * Kennt die Netzart der aktiven Verbindung (NetworkCallback, zwischengesetzt ohne blockierenden Aufruf).
 * Wird von der Regel-Prüfung (NetType) und der Aufzeichnung (Spalte mobile) gemeinsam benutzt.
 */
class NetworkState(context: Context) {

    @Volatile private var netType: NetType = NetType.ANY
    @Volatile private var known = false

    /** true = Mobilfunk, false = WLAN/anderes bekanntes Netz, null = noch nichts gemeldet. */
    fun isMobile(): Boolean? = when {
        !known -> null
        netType == NetType.MOBILE -> true
        netType == NetType.WIFI -> false
        else -> null
    }

    /** Netzart für die Regel-Prüfung ([FlowContext.netType]). */
    fun currentNetType(): NetType = netType

    private val nets = java.util.concurrent.ConcurrentHashMap<Network, NetType>()

    /** WLAN gewinnt, wenn mehrere Netze aktiv sind (Android bevorzugt WLAN). VPN-Netze zählen nicht. */
    private fun recompute() {
        val types = nets.values
        netType = when {
            types.any { it == NetType.WIFI } -> NetType.WIFI
            types.any { it == NetType.MOBILE } -> NetType.MOBILE
            else -> NetType.ANY
        }
        known = types.isNotEmpty()
    }

    init {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            runCatching {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build()
                cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        nets[network] = when {
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetType.WIFI
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetType.MOBILE
                            else -> NetType.ANY
                        }
                        recompute()
                    }

                    override fun onLost(network: Network) {
                        nets.remove(network)
                        recompute()
                    }
                })
            }
        }
    }
}
