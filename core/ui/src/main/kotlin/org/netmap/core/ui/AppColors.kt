package org.netmap.core.ui

import android.graphics.Color as AColor

/**
 * Stabile Farbe pro Paketname. String.hashCode ist in der Java-Spezifikation festgelegt,
 * die Farbe bleibt also über Neustarts und Geräte gleich.
 */
fun appColor(packageName: String): Int {
    val h = packageName.hashCode()
    val hue = ((h and 0x7FFFFFFF) % 360).toFloat()
    // Sättigung/Helligkeit leicht variieren, damit benachbarte Farbtöne unterscheidbar bleiben
    val sat = 0.60f + ((h ushr 9) and 0x3) * 0.1f
    val value = 0.80f + ((h ushr 13) and 0x1) * 0.12f
    return AColor.HSVToColor(floatArrayOf(hue, sat, value))
}
