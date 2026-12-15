package com.example.data.local.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.ColorGradingConfig
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorClip
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.VideoScopeData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToLong

object EditorBitmapRetriever {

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            null
        }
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

    suspend fun captureFreezeImageUri(
        context: Context,
        analyzerEngine: VideoAnalyzerEngine,
        clipId: String,
        sourceUri: String,
        sourceMs: Long
    ): String? {
        val outDir = File(context.filesDir, "freeze_frames").apply { mkdirs() }
        val outFile = File(outDir, "freeze_${clipId}_${System.currentTimeMillis()}.png")
        val ok = analyzerEngine.captureFreezeFrameToFile(sourceUri, sourceMs, outFile)
        return if (ok) Uri.fromFile(outFile).toString() else null
    }

    suspend fun readSrtCuesFromUri(context: Context, uri: Uri): List<EditableSubtitleCue>? =
        withContext(Dispatchers.IO) {
            val raw = try {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                null
            } ?: return@withContext null
            Stage6SubtitleEngine.parseRawSubtitles(raw)
        }

    suspend fun writeSrtCuesToUri(
        context: Context,
        uri: Uri,
        cues: List<EditableSubtitleCue>
    ): Boolean = withContext(Dispatchers.IO) {
        val srt = Stage6SubtitleEngine.exportToSrt(cues)
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(srt.toByteArray(Charsets.UTF_8))
            } != null
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            false
        }
    }

    fun buildPresetAnimatedPath(presetKey: String, startMs: Long): AnimatedPathOverlay {
        val points = when (presetKey) {
            "UNDERLINE" -> listOf(
                NormalizedPathPoint(0.22f, 0.72f),
                NormalizedPathPoint(0.42f, 0.70f),
                NormalizedPathPoint(0.62f, 0.71f),
                NormalizedPathPoint(0.78f, 0.72f)
            )
            "CIRCLE" -> listOf(
                NormalizedPathPoint(0.50f, 0.28f),
                NormalizedPathPoint(0.68f, 0.34f),
                NormalizedPathPoint(0.70f, 0.50f),
                NormalizedPathPoint(0.64f, 0.66f),
                NormalizedPathPoint(0.48f, 0.69f),
                NormalizedPathPoint(0.32f, 0.62f),
                NormalizedPathPoint(0.30f, 0.45f),
                NormalizedPathPoint(0.36f, 0.31f),
                NormalizedPathPoint(0.50f, 0.28f)
            )
            else -> listOf(
                NormalizedPathPoint(0.25f, 0.68f),
                NormalizedPathPoint(0.42f, 0.55f),
                NormalizedPathPoint(0.58f, 0.46f),
                NormalizedPathPoint(0.72f, 0.34f),
                NormalizedPathPoint(0.64f, 0.35f),
                NormalizedPathPoint(0.72f, 0.34f),
                NormalizedPathPoint(0.70f, 0.43f)
            )
        }
        val title = when (presetKey) {
            "UNDERLINE" -> "تسطير متحرك"
            "CIRCLE" -> "دائرة تمييز متحركة"
            else -> "سهم مسار متحرك"
        }
        return AnimatedPathOverlay(
            id = UUID.randomUUID().toString().take(8),
            title = title,
            points = points,
            colorArgb = 0xFF00E5A3L,
            strokeWidthPx = 9f,
            startMs = startMs.coerceAtLeast(0L),
            endMs = startMs.coerceAtLeast(0L) + 4_500L,
            animateReveal = true
        )
    }
}
