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
