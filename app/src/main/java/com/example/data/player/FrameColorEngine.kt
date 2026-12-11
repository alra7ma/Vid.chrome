package com.example.data.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ExtractedPaletteSwatches(
    val dominantHex: String,
    val vibrantHex: String,
    val darkVibrantHex: String,
    val lightVibrantHex: String,
    val mutedHex: String,
    val dominantInt: Int,
    val vibrantInt: Int,
    val darkVibrantInt: Int
)

class FrameColorEngine(private val context: Context) {

    private val scrubFrameCache = object : LruCache<String, Bitmap>(32) {}

    suspend fun extractFrame(
        uriString: String,
        positionMs: Long,
        maxWidth: Int = 480
    ): Bitmap? = withContext(Dispatchers.IO) {
        val bucketMs = (positionMs / 1500L) * 1500L
        val cacheKey = "${uriString}_${bucketMs}_$maxWidth"
        scrubFrameCache.get(cacheKey)?.let { return@withContext it }

        val retriever = MediaMetadataRetriever()
        val bitmap = runCatching {
            retriever.setDataSource(context, Uri.parse(uriString))
            val raw = retriever.getFrameAtTime(
                positionMs * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: return@runCatching null
            if (raw.width > maxWidth && maxWidth > 0) {
                val ratio = maxWidth.toFloat() / raw.width.toFloat()
                val targetH = (raw.height * ratio).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(raw, maxWidth, targetH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        }.getOrNull()
        runCatching { retriever.release() }

        if (bitmap != null) {
            scrubFrameCache.put(cacheKey, bitmap)
        }
        bitmap
    }

    suspend fun extractPalette(bitmap: Bitmap): ExtractedPaletteSwatches = withContext(Dispatchers.Default) {
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val dominant = palette.getDominantColor(0xFF1A2233.toInt())
        val vibrant = palette.getVibrantColor(0xFFF5A623.toInt())
        val darkVibrant = palette.getDarkVibrantColor(0xFF0B0F17.toInt())
        val lightVibrant = palette.getLightVibrantColor(0xFF22D3EE.toInt())
        val muted = palette.getMutedColor(0xFF475569.toInt())

        ExtractedPaletteSwatches(
            dominantHex = toHex(dominant),
            vibrantHex = toHex(vibrant),
            darkVibrantHex = toHex(darkVibrant),
            lightVibrantHex = toHex(lightVibrant),
            mutedHex = toHex(muted),
            dominantInt = dominant,
            vibrantInt = vibrant,
            darkVibrantInt = darkVibrant
        )
    }

    fun samplePixelHex(bitmap: Bitmap, normalizedX: Float, normalizedY: Float): Pair<Int, String> {
        val x = (normalizedX.coerceIn(0f, 1f) * (bitmap.width - 1)).toInt()
        val y = (normalizedY.coerceIn(0f, 1f) * (bitmap.height - 1)).toInt()
        val pixel = bitmap.getPixel(x, y)
        return pixel to toHex(pixel)
    }

    companion object {
        fun toHex(colorInt: Int): String {
            return String.format("#%02X%02X%02X", Color.red(colorInt), Color.green(colorInt), Color.blue(colorInt))
        }
    }
}
