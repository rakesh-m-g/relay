package com.dote.relay.profile

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The listener's Relay profile: a display name and a photo. It changes how they appear in Relay
 * only; their Telegram account is left as it is. Without one, Relay uses the Telegram first name.
 */
object Profile {
    const val MAX_NAME = 30
    /** Pictures larger than this are refused before decoding, so a huge file can't stall the phone. */
    const val MAX_SOURCE_BYTES = 10L * 1024 * 1024
    /** Saved photos are square, this many pixels a side. */
    const val PHOTO_PX = 512
    /** Saved photos are compressed until they fit in this many bytes. */
    const val MAX_PHOTO_BYTES = 200 * 1024

    private lateinit var prefs: SharedPreferences
    private lateinit var photoFile: File

    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name.asStateFlow()

    /** The saved photo's path, with a version so the picture refreshes after a change. */
    private val _photo = MutableStateFlow<Pair<String, Int>?>(null)
    val photo: StateFlow<Pair<String, Int>?> = _photo.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.profile", Context.MODE_PRIVATE)
        photoFile = File(context.filesDir, "profile.jpg")
        _name.value = prefs.getString("name", null)?.takeIf { it.isNotBlank() }
        if (photoFile.exists()) _photo.value = photoFile.absolutePath to prefs.getInt("photoVersion", 0)
    }

    /** Returns a message when [raw] can't be used, or null once it's saved. Blank goes back to the Telegram name. */
    fun setName(raw: String): String? {
        val name = raw.trim().replace(Regex("""\s+"""), " ")
        if (name.length > MAX_NAME) return "Names can be up to $MAX_NAME characters."
        _name.value = name.ifBlank { null }
        prefs.edit().putString("name", name).apply()
        return null
    }

    /**
     * Saves a picture as the profile photo: centre-cropped square, scaled to [PHOTO_PX] and
     * compressed under [MAX_PHOTO_BYTES]. Returns a message when the picture can't be used.
     */
    suspend fun setPhoto(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val size = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }
        }.getOrNull() ?: -1L
        if (size > MAX_SOURCE_BYTES) return@withContext "That picture is ${size / (1024 * 1024)} MB. Choose one under ${MAX_SOURCE_BYTES / (1024 * 1024)} MB."

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext "That file isn't a picture Relay can read."
        if (minOf(bounds.outWidth, bounds.outHeight) < 64) return@withContext "That picture is too small. Choose one at least 64 pixels wide."

        // Decode at roughly the size needed, never the full camera resolution.
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PHOTO_PX) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return@withContext "That picture couldn't be opened."
        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, PHOTO_PX, PHOTO_PX, true)

        var quality = 90
        var bytes: ByteArray
        do {
            bytes = ByteArrayOutputStream().use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, quality, out); out.toByteArray() }
            quality -= 10
        } while (bytes.size > MAX_PHOTO_BYTES && quality >= 40)
        photoFile.writeBytes(bytes)
        val version = prefs.getInt("photoVersion", 0) + 1
        prefs.edit().putInt("photoVersion", version).apply()
        _photo.value = photoFile.absolutePath to version
        null
    }

    fun removePhoto() {
        photoFile.delete()
        _photo.value = null
    }
}
