package com.dote.relay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dote.relay.data.Library
import com.dote.relay.data.Song
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage

// The phone app's palette and icons, so both apps look like one product.
val Ground = Color(0xFF000000)
val Panel = Color(0xFF121212)
val Raised = Color(0xFF1F1F1F)
val Hover = Color(0xFF2A2A2A)
val Muted = Color(0xFFB3B3B3)
val Accent = Color(0xFF1ED760)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color.Black,
    background = Ground,
    onBackground = Color.White,
    surface = Panel,
    onSurface = Color.White,
    surfaceVariant = Raised,
    onSurfaceVariant = Muted,
    outline = Muted,
    error = Color(0xFFFF8A80),
)

@Composable
fun RelayTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)

/** Icons are drawn from path data, so the app needs no icon library. */
private fun icon(name: String, path: String, evenOdd: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = addPathNodes(path),
            fill = SolidColor(Color.White),
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
        )
        .build()

object Icons {
    val Home = icon("home", "M12 3 3 10.5V21h6v-6h6v6h6V10.5z")
    val Search = icon("search", "M10.5 3a7.5 7.5 0 0 1 5.9 12.1l4.8 4.8-1.3 1.3-4.8-4.8A7.5 7.5 0 1 1 10.5 3m0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11")
    val Library = icon("library", "M4 3h2v18H4zm5 0h2v18H9zm5.5.5 2-.5L21 20.500l-2 .5z")
    val Play = icon("play", "M7 4v16l13-8z")
    val Pause = icon("pause", "M6 4h4v16H6zm8 0h4v16h-4z")
    val Next = icon("next", "M16.5 4H19v16h-2.5zM4 4l11.5 8L4 20z")
    val Previous = icon("previous", "M5 4h2.5v16H5zM20 4v16L8.5 12z")
    val Shuffle = icon("shuffle", "M17 3l4 4-4 4V8h-2.2l-3 4 3 4H17v-3l4 4-4 4v-3h-3.2l-3.6-4.8L6.5 18H3v-2h2.5l3.5-4.7L5.5 7H3V5h3.5l3.7 4.9L13.8 6H17z")
    val Repeat = icon("repeat", "M7 5h10a4 4 0 0 1 4 4v5h-2V9a2 2 0 0 0-2-2H7v3L3 6l4-4zM17 19H7a4 4 0 0 1-4-4v-5h2v5a2 2 0 0 0 2 2h10v-3l4 4-4 4z")
    val Heart = icon("heart", "M12 21 3.5 12.4a5.3 5.3 0 0 1 7.5-7.500l1 1 1-1a5.300 5.300 0 0 1 7.500 7.500zM5 6.300a3.300 3.300 0 0 0 0 4.700l7 7.100 7-7.100a3.300 3.300 0 0 0-4.700-4.700L12 8.700 9.700 6.300a3.300 3.300 0 0 0-4.700 0z")
    val HeartFilled = icon("heartFilled", "M12 21 3.5 12.4a5.3 5.3 0 0 1 7.5-7.500l1 1 1-1a5.300 5.300 0 0 1 7.500 7.500z")
    val Back = icon("back", "M15.500 4 17 5.400 10.400 12l6.600 6.600-1.500 1.400-8-8z")
    val Plus = icon("plus", "M11 4h2v7h7v2h-7v7h-2v-7H4v-2h7z")
    val More = icon("more", "M12 4a2 2 0 1 1 0 4 2 2 0 0 1 0-4m0 6a2 2 0 1 1 0 4 2 2 0 0 1 0-4m0 6a2 2 0 1 1 0 4 2 2 0 0 1 0-4")
    val Settings = icon("settings", "M10.500 2h3l.500 2.600 1.900.800 2.200-1.500 2.100 2.100-1.500 2.200.800 1.900 2.500.400v3l-2.600.500-.800 1.900 1.500 2.200-2.100 2.100-2.200-1.500-1.900.800-.400 2.500h-3l-.500-2.600-1.900-.800-2.200 1.500-2.100-2.100 1.500-2.200-.800-1.900L2 13.500v-3l2.600-.500.800-1.900-1.500-2.200 2.100-2.100 2.200 1.500 1.900-.800zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6", evenOdd = true)
    val Queue = icon("queue", "M3 5h13v2H3zm0 5h13v2H3zm0 5h8v2H3zm11-1 6 3.500-6 3.500z")
    val Person = icon("person", "M12 3a4 4 0 1 1 0 8 4 4 0 0 1 0-8M4 20c0-3.300 3.600-6 8-6s8 2.700 8 6z")
    val Timer = icon("timer", "M9 1h6v2H9zm3 4a9 9 0 1 1 0 18 9 9 0 0 1 0-18m0 2a7 7 0 1 0 0 14 7 7 0 0 0 0-14m-1 2h2v5h-2z", evenOdd = true)
    val Remove = icon("remove", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20M7 11v2h10v-2z", evenOdd = true)
    val Volume = icon("volume", "M3 9h4l5-4v14l-5-4H3zm13.500 3a4.500 4.500 0 0 0-2.500-4v8a4.500 4.500 0 0 0 2.500-4M14 3.200v2.100a7 7 0 0 1 0 13.400v2.100a9 9 0 0 0 0-17.600")
    val Mute = icon("mute", "M3 9h4l5-4v14l-5-4H3zm13.600-.600 2.400 2.400 2.400-2.400 1.400 1.400-2.400 2.400 2.400 2.400-1.400 1.400-2.400-2.400-2.400 2.400-1.400-1.400 2.400-2.400-2.400-2.400z")
    val Lyrics = icon("lyrics", "M4 4h16v12H7l-3 3zm3 4v2h10V8zm0 4v2h7v-2z")
    val Close = icon("close", "M6.400 5 12 10.600 17.600 5 19 6.400 13.400 12 19 17.600 17.600 19 12 13.400 6.400 19 5 17.600 10.600 12 5 6.400z")
    val Sync = icon("sync", "M12 4a8 8 0 0 1 7.700 5.800l1.900-.600A10 10 0 0 0 4 6.300V3H2v7h7V8H5.400A8 8 0 0 1 12 4m0 16a8 8 0 0 1-7.700-5.800l-1.900.6A10 10 0 0 0 20 17.700V21h2v-7h-7v2h3.600A8 8 0 0 1 12 20")
}

@Composable
fun Glyph(vector: ImageVector, description: String?, tint: Color = Color.White, modifier: Modifier = Modifier) {
    Icon(imageVector = vector, contentDescription = description, tint = tint, modifier = modifier)
}

/** A small least-recently-used cache for decoded covers. */
private val bitmaps = object : LinkedHashMap<String, ImageBitmap>(200, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 300
}

private fun decode(bytes: ByteArray): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

private fun decode(path: String): ImageBitmap? = runCatching { decode(File(path).readBytes()) }.getOrNull()

/** A stable two-colour wash, so a song without art still has its own cover. */
fun artBrush(seed: String): Brush {
    val hue = (abs(seed.hashCode()) % 360).toFloat()
    return Brush.linearGradient(
        colors = listOf(Color.hsl(hue, 0.7f, 0.5f), Color.hsl((hue + 50f) % 360f, 0.65f, 0.18f)),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
}

/** Shows, in order: a generated wash, Telegram's tiny blurred preview, then the real image. */
@Composable
fun Cover(seed: String, mini: ByteArray?, fileId: Int?, modifier: Modifier = Modifier) {
    val cacheKey = fileId?.let { "file:$it" } ?: "mini:$seed"
    var image by remember(cacheKey) { mutableStateOf(synchronized(bitmaps) { bitmaps[cacheKey] }) }
    LaunchedEffect(cacheKey) {
        if (image != null) return@LaunchedEffect
        if (mini != null) image = withContext(Dispatchers.Default) { decode(mini) }
        if (fileId != null) {
            val path = runCatching { Library.imagePath(fileId) }.getOrNull()
            val full = path?.let { withContext(Dispatchers.IO) { decode(it) } }
            if (full != null) image = full
        }
        image?.let { synchronized(bitmaps) { bitmaps[cacheKey] = it } }
    }
    val shown by animateFloatAsState(if (image != null) 1f else 0f, tween(260), label = "cover")
    Box(modifier.background(artBrush(seed))) {
        image?.let {
            Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().graphicsLayer { alpha = shown })
        }
    }
}

/** A deep, readable colour taken from a song's cover, for the Now Playing background. */
suspend fun coverColor(song: Song): Color? = withContext(Dispatchers.Default) {
    val image = song.thumbnailFileId?.let { runCatching { Library.imagePath(it) }.getOrNull() }?.let(::decode)
        ?: song.miniThumbnail?.let(::decode)
        ?: return@withContext null
    val pixels = image.toPixelMap()
    var r = 0f; var g = 0f; var b = 0f; var n = 0
    val step = maxOf(1, minOf(image.width, image.height) / 16)
    for (x in 0 until image.width step step) for (y in 0 until image.height step step) {
        val c = pixels[x, y]
        r += c.red; g += c.green; b += c.blue; n++
    }
    if (n == 0) return@withContext null
    val hsv = FloatArray(3)
    java.awt.Color.RGBtoHSB((r / n * 255).toInt(), (g / n * 255).toInt(), (b / n * 255).toInt(), hsv)
    val saturation = (hsv[1] * 1.3f).coerceIn(0.25f, 0.75f)
    val value = hsv[2].coerceIn(0.28f, 0.42f)
    Color(java.awt.Color.HSBtoRGB(hsv[0], saturation, value))
}

fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
