package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.AudiogramVideoGenerator
import com.example.data.model.AudiogramVisualStyle
import com.example.data.model.PcmAudioBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AudioStudioGateway(
    private val context: Context,
    private val codecEngine: AudioCodecAndTagEngine,
    private val audiogramGenerator: AudiogramVideoGenerator
) {
    private val appContext = context.applicationContext

    suspend fun decodeUriToPcm(uriString: String, maxDurationMs: Long = 300_000L): Result<PcmAudioBuffer> =
        codecEngine.decodeUriToPcm(uriString, maxDurationMs)

    suspend fun loadCoverBitmapSafe(uriStr: String): Bitmap? = withContext(Dispatchers.IO) {
        if (uriStr.isBlank()) return@withContext null
        runCatching {
            appContext.contentResolver.openInputStream(Uri.parse(uriStr))?.use { inp ->
                BitmapFactory.decodeStream(inp)
            }
        }.getOrNull()
    }

    fun resolveDisplayName(uriStr: String): String {
        val uri = Uri.parse(uriStr)
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "ملف_صوتي"
    }

    suspend fun generateAudiogramMp4(
        audioBuffer: PcmAudioBuffer,
        title: String,
        subtitle: String,
        style: AudiogramVisualStyle,
        accentColorArgb: Int,
        coverArtUri: String,
        saveFolderUri: String,
        onProgress: (Int) -> Unit
    ): Result<String> {
        val coverBmp = loadCoverBitmapSafe(coverArtUri)
        return try {
            audiogramGenerator.generateAudiogramMp4(
                audioBuffer = audioBuffer,
                title = title,
                subtitle = subtitle,
                style = style,
                accentColorArgb = accentColorArgb,
                coverBitmap = coverBmp,
                saveFolderUri = saveFolderUri,
                onProgress = onProgress
            )
        } finally {
            coverBmp?.recycle()
        }
    }
}
