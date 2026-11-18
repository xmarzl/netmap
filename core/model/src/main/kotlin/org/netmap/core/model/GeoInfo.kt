package org.netmap.core.model

import java.net.InetAddress

data class GeoInfo(
    val countryCode: String?,
    val countryName: String?,
    val city: String?,
    val lat: Double?,
    val lon: Double?,
)

/** Liefert den Ort einer IP-Adresse. Implementierung in :geo (MMDB). */
fun interface GeoResolver {
    fun resolve(ip: InetAddress): GeoInfo?

    companion object {
        val NONE = GeoResolver { null }
    }
}
