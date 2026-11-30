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

    init {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    known = true
                    netType = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetType.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetType.MOBILE
                        else -> NetType.ANY
                    }
                }
            })
        }
    }
}
