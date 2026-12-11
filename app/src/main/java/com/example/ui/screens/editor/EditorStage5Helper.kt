package com.example.ui.screens.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.data.editor.ColorGradingConfig
import com.example.data.editor.ColorMatchEngine
import com.example.data.editor.EditorClip
import com.example.data.editor.VideoScopeData
import com.example.data.editor.VideoScopesEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

object EditorStage5Helper {

    suspend fun sampleClipFrameBitmap(
        context: Context,
        clip: EditorClip,
        timelineMs: Long
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (clip.isCompound) return@withContext null
        val localOffset = (timelineMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
        if (clip.isFreezeFrame && clip.freezeImageUri.isNotBlank()) {
            return@withContext decodeBitmapFromUri(context, Uri.parse(clip.freezeImageUri))
        }
        if (clip.isProcedural || clip.sourceUri.isBlank()) {
            return@withContext null
        }
        val sourceMs = clip.trimStartMs + (localOffset * clip.speed).roundToLong()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(clip.sourceUri))
            retriever.getFrameAtTime(sourceMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.getOrNull()
    }

    suspend fun computeScopesForClip(
        context: Context,
        clip: EditorClip,
        timelineMs: Long
    ): VideoScopeData? = withContext(Dispatchers.Default) {
        val frame = sampleClipFrameBitmap(context, clip, timelineMs) ?: return@withContext null
        try {
            VideoScopesEngine.computeScopes(frame)
        } finally {
            frame.recycle()
        }
    }

    suspend fun computeWhiteBalanceAtPoint(
        context: Context,
        clip: EditorClip,
        timelineMs: Long,
        normX: Float,
        normY: Float
    ): Pair<Float, Float>? = withContext(Dispatchers.Default) {
        val frame = sampleClipFrameBitmap(context, clip, timelineMs) ?: return@withContext null
        try {
            val px = (normX.coerceIn(0f, 1f) * (frame.width - 1)).toInt()
            val py = (normY.coerceIn(0f, 1f) * (frame.height - 1)).toInt()
            // Average 3x3 patch around tapped point to reduce compression noise
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var count = 0
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val sx = (px + dx).coerceIn(0, frame.width - 1)
                    val sy = (py + dy).coerceIn(0, frame.height - 1)
                    val c = frame.getPixel(sx, sy)
                    rSum += Color.red(c)
                    gSum += Color.green(c)
                    bSum += Color.blue(c)
                    count++
                }
            }
            ColorMatchEngine.computeWhiteBalanceCorrection(rSum / count, gSum / count, bSum / count)
        } finally {
            frame.recycle()
        }
    }

    suspend fun computeReinhardMatchMerged(
        context: Context,
        clip: EditorClip,
        timelineMs: Long,
        referenceImageUri: Uri,
        existingConfig: ColorGradingConfig
    ): ColorGradingConfig? = withContext(Dispatchers.Default) {
        val refBmp = decodeBitmapFromUri(context, referenceImageUri) ?: return@withContext null
        val srcBmp = sampleClipFrameBitmap(context, clip, timelineMs)
        try {
            if (srcBmp == null) return@withContext null
            val matched = ColorMatchEngine.computeReinhardMatch(srcBmp, refBmp)
            existingConfig.copy(
                reinhardApplied = matched.reinhardApplied,
                reinhardScaleR = matched.reinhardScaleR,
                reinhardScaleG = matched.reinhardScaleG,
                reinhardScaleB = matched.reinhardScaleB,
                reinhardShiftR = matched.reinhardShiftR,
                reinhardShiftG = matched.reinhardShiftG,
                reinhardShiftB = matched.reinhardShiftB
            )
        } finally {
            srcBmp?.recycle()
            refBmp.recycle()
        }
    }
}
