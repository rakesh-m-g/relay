package com.dote.relay.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dote.relay.data.Library
import com.dote.relay.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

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
    val Down = icon("down", "M12 16.500 4 8.500 5.400 7l6.600 6.600L18.600 7 20 8.500z")
    val Back = icon("back", "M15.500 4 17 5.400 10.400 12l6.600 6.600-1.500 1.400-8-8z")
    val Plus = icon("plus", "M11 4h2v7h7v2h-7v7h-2v-7H4v-2h7z")
    val AddCircle = icon("addCircle", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20m0 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16M11 7h2v4h4v2h-4v4h-2v-4H7v-2h4z", evenOdd = true)
    val Check = icon("check", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20M10.5 16.500l7-7-1.400-1.400-5.600 5.600-2.600-2.600L6.500 12.500z", evenOdd = true)
    val More = icon("more", "M12 4a2 2 0 1 1 0 4 2 2 0 0 1 0-4m0 6a2 2 0 1 1 0 4 2 2 0 0 1 0-4m0 6a2 2 0 1 1 0 4 2 2 0 0 1 0-4")
    val Settings = icon("settings", "M10.500 2h3l.500 2.600 1.900.800 2.200-1.500 2.100 2.100-1.500 2.200.800 1.900 2.500.400v3l-2.600.500-.800 1.900 1.500 2.200-2.100 2.100-2.200-1.500-1.900.800-.400 2.500h-3l-.500-2.600-1.900-.800-2.200 1.500-2.100-2.100 1.500-2.200-.800-1.900L2 13.500v-3l2.600-.500.800-1.900-1.500-2.200 2.100-2.100 2.200 1.500 1.900-.800zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6", evenOdd = true)
    val Queue = icon("queue", "M3 5h13v2H3zm0 5h13v2H3zm0 5h8v2H3zm11-1 6 3.500-6 3.500z")
    val Moon = icon("moon", "M12.500 3a8 8 0 1 0 8.500 10.500A7 7 0 0 1 12.500 3")
    val Person = icon("person", "M12 3a4 4 0 1 1 0 8 4 4 0 0 1 0-8M4 20c0-3.300 3.600-6 8-6s8 2.700 8 6z")
    val Headphones = icon("headphones", "M12 3a9 9 0 0 1 9 9v6a3 3 0 0 1-3 3h-2v-8h3v-1a7 7 0 0 0-14 0v1h3v8H6a3 3 0 0 1-3-3v-6a9 9 0 0 1 9-9M5 15v3a1 1 0 0 0 1 1v-4zm13 0v4a1 1 0 0 0 1-1v-3z", evenOdd = true)
    val Bluetooth = icon("bluetooth", "M11 2h1l5.500 5.500L13.400 12l4.100 4.500L12 22h-1v-7.600l-3.800 3.800-1.400-1.400L10.600 12 5.800 7.200l1.400-1.400L11 9.600zm2 2.800v4.800l2.400-2.400zm0 9.600v4.800l2.400-2.400z", evenOdd = true)
    val Phone = icon("phone", "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2m0 2v16h10V4zm4 13h2v2h-2z", evenOdd = true)
    val Share = icon("share", "M18 2a3 3 0 1 1-2.400 4.800L8.900 10.600a3 3 0 0 1 0 2.800l6.700 3.800A3 3 0 1 1 15 19a3 3 0 0 1 .1-.700L8.300 14.400a3 3 0 1 1 0-4.800l6.800-3.900A3 3 0 0 1 18 2")
    val Timer = icon("timer", "M9 1h6v2H9zm3 4a9 9 0 1 1 0 18 9 9 0 0 1 0-18m0 2a7 7 0 1 0 0 14 7 7 0 0 0 0-14m-1 2h2v5h-2z", evenOdd = true)
    val Download = icon("download", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20m0 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16m-1 3h2v6.200l2.300-2.300 1.400 1.400L12 17l-4.700-4.700 1.400-1.400 2.300 2.300z", evenOdd = true)
    val Downloaded = icon("downloaded", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20m-1 5v6.200l-2.300-2.300-1.400 1.400L12 17l4.700-4.700-1.400-1.400-2.300 2.300V7z", evenOdd = true)
    val Sliders = icon("sliders", "M4 6h9v2H4zm13 0h3v2h-3zM13 4h2v6h-2zM4 16h3v2H4zm7 0h9v2h-9zM7 14h2v6H7z")
    val Chat = icon("chat", "M5 3h14a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3H9l-5 4v-4a3 3 0 0 1-2-3V6a3 3 0 0 1 3-3m0 2a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1h1v2l2.500-2H19a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1z", evenOdd = true)
    val Cast = icon("cast", "M21 3H3a2 2 0 0 0-2 2v3h2V5h18v14h-7v2h7a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2M1 18v3h3a3 3 0 0 0-3-3m0-4v2a5 5 0 0 1 5 5h2a7 7 0 0 0-7-7m0-4v2a9 9 0 0 1 9 9h2A11 11 0 0 0 1 10")
    val Note = icon("note", "M9 3v10.550A4 4 0 1 0 11 17V7h6V3z")
    val Film = icon("film", "M3 4h18v16H3zm2 2v2h2V6zm12 0v2h2V6zM5 10v4h14v-4zm0 6v2h2v-2zm12 0v2h2v-2z", evenOdd = true)
    val Remove = icon("remove", "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20M7 11v2h10v-2z", evenOdd = true)
    // Player controls.
    val Rewind = icon("rewind", "M12 4V1L7 5l5 4V6a6 6 0 1 1-6 6H4a8 8 0 1 0 8-8")
    val Forward = icon("forward", "M12 4V1l5 4-5 4V6a6 6 0 1 0 6 6h2a8 8 0 1 1-8-8")
    val Subtitles = icon("subtitles", "M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2m0 2v12h16V6zm2 6h4v2H6zm6 0h6v2h-6zm-6 3h8v2H6zm10 0h2v2h-2z", evenOdd = true)
    val Fill = icon("fill", "M3 3h6v2H5v4H3zm12 0h6v6h-2V5h-4zM3 15h2v4h4v2H3zm16 0h2v6h-6v-2h4z")
    val Sun = icon("sun", "M12 7a5 5 0 1 1 0 10 5 5 0 0 1 0-10M11 1h2v3h-2zm0 19h2v3h-2zM1 11h3v2H1zm19 0h3v2h-3zM4.200 2.800l2.100 2.100-1.400 1.400-2.100-2.100zm14.900 14.900 2.100 2.100-1.400 1.400-2.100-2.100zM2.800 19.800l2.100-2.100 1.400 1.400-2.100 2.100zM17.700 4.900l2.100-2.100 1.400 1.400-2.100 2.100z")
    val Volume = icon("volume", "M3 9h4l5-4v14l-5-4H3zm13.500 3A4.500 4.500 0 0 0 14 8v8a4.500 4.500 0 0 0 2.500-4M14 3.200v2.100a7 7 0 0 1 0 13.400v2.100a9 9 0 0 0 0-17.600")
    /** Smart Shuffle's mark, on the shuffle button and on every song it recommends. */
    val Sparkle = icon("sparkle", "M12 2l2.100 7.900L22 12l-7.900 2.100L12 22l-2.100-7.900L2 12l7.900-2.100z")
    val Close = icon("close","M6.400 5 12 10.600 17.600 5 19 6.400 13.400 12 19 17.600 17.600 19 12 13.400 6.400 19 5 17.600 10.600 12 5 6.400z")
}

@Composable
fun Glyph(vector: ImageVector, description: String?, tint: Color = Color.White, modifier: Modifier = Modifier) {
    Icon(imageVector = vector, contentDescription = description, tint = tint, modifier = modifier)
}

/** Decoded covers, sized by memory (32 MB) rather than count, so large art can't crowd memory and cause GC pauses. */
private val bitmaps = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Covers are drawn at most about 360dp wide, so anything past 600px is wasted decoding and upload. */
private const val MAX_COVER_PX = 600

private fun decode(bytes: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { it.prepareToDraw() }?.asImageBitmap() }.getOrNull()

/** Decodes at a reduced size: a 3000px album scan becomes about 600px, roughly 1/25th of the memory. */
private fun decode(path: String): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_COVER_PX) sample *= 2
    // prepareToDraw uploads the pixels ahead of time, off the frame that first shows them.
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.also { it.prepareToDraw() }?.asImageBitmap()
}.getOrNull()

/** A stable two-colour wash, so a song without art still has its own cover. */
fun artBrush(seed: String): Brush {
    val hue = (abs(seed.hashCode()) % 360).toFloat()
    return Brush.linearGradient(
        colors = listOf(Color.hsl(hue, 0.7f, 0.5f), Color.hsl((hue + 50f) % 360f, 0.65f, 0.18f)),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
}

/**
 * Shows, in order: a generated wash, Telegram's tiny blurred preview, then the real image.
 */
@Composable
fun Cover(seed: String, mini: ByteArray?, fileId: Int?, modifier: Modifier = Modifier) {
    val cacheKey = fileId?.let { "file:$it" } ?: "mini:$seed"
    var image by remember(cacheKey) { mutableStateOf<ImageBitmap?>(bitmaps.get(cacheKey)) }
    LaunchedEffect(cacheKey) {
        if (image != null) return@LaunchedEffect
        if (mini != null) image = withContext(Dispatchers.Default) { decode(mini) }
        if (fileId != null) {
            val path = runCatching { Library.imagePath(fileId) }.getOrNull()
            val full = path?.let { withContext(Dispatchers.IO) { decode(it) } }
            if (full != null) image = full
        }
        image?.let { bitmaps.put(cacheKey, it) }
    }
    // Art that arrives after the first frame fades in over its colour wash instead of popping.
    val shown by animateFloatAsState(if (image != null) 1f else 0f, tween(260), label = "cover")
    Box(modifier.background(artBrush(seed))) {
        image?.let {
            Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().graphicsLayer { alpha = shown })
        }
    }
}

/** A deep, readable colour taken from a song's cover, for the player's background. */
suspend fun coverColor(song: Song): Color? = withContext(Dispatchers.Default) {
    val bitmap = song.thumbnailFileId?.let { runCatching { Library.imagePath(it) }.getOrNull() }?.let { BitmapFactory.decodeFile(it) }
        ?: song.miniThumbnail?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        ?: return@withContext null
    // Scaling to one pixel averages the whole image.
    val pixel = Bitmap.createScaledBitmap(bitmap, 1, 1, true).getPixel(0, 0)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(pixel, hsv)
    hsv[1] = (hsv[1] * 1.3f).coerceIn(0.25f, 0.75f)
    hsv[2] = hsv[2].coerceIn(0.28f, 0.42f)
    Color(android.graphics.Color.HSVToColor(hsv))
}

fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
