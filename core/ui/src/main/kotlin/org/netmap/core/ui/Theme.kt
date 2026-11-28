package org.netmap.core.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import org.netmap.core.model.Purpose

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B6E7F),
    onPrimary = Color.White,
    secondary = Color(0xFF4A6267),
    tertiary = Color(0xFF7A5900),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD3E4),
    onPrimary = Color(0xFF00363F),
    secondary = Color(0xFFB1CBD0),
    tertiary = Color(0xFFF5BF48),
)

/** Farbtabelle je Zweck. Mittelton, damit sie auf hellem und dunklem Grund lesbar bleibt. */
private val PurposeColorTable: Map<Purpose, Color> = mapOf(
    Purpose.ADVERTISING to Color(0xFFD32F2F),
    Purpose.TRACKER to Color(0xFFC2185B),
    Purpose.ANALYTICS to Color(0xFFF57C00),
    Purpose.UPDATE to Color(0xFF388E3C),
    Purpose.CLOUD to Color(0xFF1976D2),
    Purpose.OTHER to Color(0xFF757575),
)

/** Farbe je Zweck, für Chips und Badges (Werbung/Tracker rot, Analyse orange, Update grün, Cloud blau). */
fun purposeColor(purpose: Purpose): Color = PurposeColorTable[purpose] ?: Color(0xFF757575)

/** Folgt dem System (hell/dunkel). Ab Android 12 mit Material-You-Farben des Geräts. */
@Composable
fun NetMapTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
