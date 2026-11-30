package com.dote.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// A sixth of the app's memory: enough for several screens of posters, so scrolling back never reloads.
private val webImages = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).toInt().coerceIn(24 shl 20, 96 shl 20)) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Downloads an image once into the app's cache folder, then decodes it at no more than [maxPx]. */
private suspend fun loadWebImage(context: Context, url: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    webImages.get("$url@$maxPx")?.let { return@withContext it }
    val file = File(context.cacheDir, "web-images/" + url.hashCode().toUInt().toString(16)).apply { parentFile?.mkdirs() }
    if (!file.exists()) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            try {
                if (c.responseCode != 200) {
                    android.util.Log.w("RelayImage", "HTTP ${c.responseCode} for $url")
                    return@withContext null
                }
                val tmp = File(file.path + ".part")
                c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(file)
            } finally {
                c.disconnect()
            }
        }.onFailure {
            android.util.Log.w("RelayImage", "can't load $url: ${it::class.simpleName}: ${it.message}")
            return@withContext null
        }
    }
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?.also { it.prepareToDraw() }?.asImageBitmap()
    }.getOrNull()?.also { webImages.put("$url@$maxPx", it) }
}

/** Fetches and decodes an image ahead of time, so it is already in memory when its screen opens. */
suspend fun prefetchWebImage(context: Context, url: String, maxPx: Int) {
    loadWebImage(context.applicationContext, url, maxPx)
}

/**
 * A placeholder that softly pulses while content is on its way. The pulse is read only while
 * drawing, so it never recomposes what it sits under.
 */
fun Modifier.breathing(base: Color = Color(0xFF262626), peak: Color = Color(0xFF3A3A3A)): Modifier = composed {
    val t = rememberInfiniteTransition(label = "breathe")
    val a = t.animateFloat(0f, 1f, infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    drawBehind { drawRect(androidx.compose.ui.graphics.lerp(base, peak, a.value)) }
}

/**
 * An image from the web that fades in when it arrives. Until then it shows [placeholder], or, with
 * [breathe], a gently pulsing skeleton so a slow connection reads as "loading", not "empty".
 */
@Composable
fun UrlImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxPx: Int = 780,
    placeholder: Color = Color(0xFF1C1C1C),
    breathe: Boolean = false,
) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(url?.let { webImages.get("$it@$maxPx") }, url) {
        if (url != null && value == null) value = loadWebImage(context, url, maxPx)
    }
    // An image already in memory shows at once; only ones that had to load fade in.
    val shown by animateFloatAsState(if (image != null) 1f else 0f, tween(260), label = "web image")
    val waiting = breathe && url != null && image == null
    Box(if (waiting) modifier.breathing() else modifier.background(placeholder)) {
        image?.let { Image(it, null, contentScale = contentScale, modifier = Modifier.matchParentSize().graphicsLayer { alpha = shown }) }
    }
}
