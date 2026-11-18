package org.netmap.core.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import org.netmap.core.data.AppDirectory
import java.util.concurrent.ConcurrentHashMap

/** Wird in :app gesetzt. */
val LocalAppDirectory = compositionLocalOf<AppDirectory?> { null }

private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val dir = LocalAppDirectory.current
    val bitmap = remember(packageName, dir) {
        iconCache[packageName] ?: runCatching {
            dir?.icon(packageName)?.toBitmap(96, 96)?.asImageBitmap()
        }.getOrNull()?.also { iconCache[packageName] = it }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(modifier.size(size).background(Color(appColor(packageName)), CircleShape))
    }
}

/** Farbpunkt einer App (Legende, Logs). */
@Composable
fun AppDot(packageName: String, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(modifier.size(size).background(Color(appColor(packageName)), CircleShape))
}
