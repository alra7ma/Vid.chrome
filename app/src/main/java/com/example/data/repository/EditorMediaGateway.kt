package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.util.rethrowIfCancellation
import com.example.data.local.editor.AudioSyncEngine
import com.example.data.local.editor.ColorMatchEngine
import com.example.data.local.editor.CubeLutParser
import com.example.data.local.editor.MlKitVisionEngine
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.editor.VideoScopesEngine
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.AudioSyncResult
import com.example.data.model.ColorGradingConfig
import com.example.data.model.CubeLut3D
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorAudioLayer
import com.example.data.model.EditorClip
import com.example.data.model.FaceScanResult
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.ObjectAttachMode
import com.example.data.model.SmartReframeConfig
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.TrackedObjectAttachment
import com.example.data.model.VideoScopeData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToLong

class EditorMediaGateway(
    context: Context,
    private val analyzerEngine: VideoAnalyzerEngine
) {
    private val appContext = context.applicationContext

    fun createPreviewPlayer(): ExoPlayer = ExoPlayer.Builder(appContext).build()

    fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    fun resolveDisplayName(uri: Uri): String? {
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun probeVideoClip(uri: Uri): EditorClip {
        val title = resolveDisplayName(uri) ?: "مقطع"
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5_000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            EditorClip(
                id = UUID.randomUUID().toString().take(8),
                title = title,
                sourceUri = uri.toString(),
                sourceDurationMs = dur.coerceAtLeast(500L),
                trimStartMs = 0L,
                trimEndMs = dur.coerceAtLeast(500L),
                width = w,
                height = h
            )
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("EditorMediaGateway", "probeVideoClip failed for $uri", t)
            EditorClip(
                id = UUID.randomUUID().toString().take(8),
                title = title,
                sourceUri = uri.toString(),
                sourceDurationMs = 5_000L,
                trimEndMs = 5_000L
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun probeAudioLayer(uri: Uri): EditorAudioLayer {
        val title = resolveDisplayName(uri) ?: "مقطع صوتي"
        val retriever = MediaMetadataRetriever()
        val dur = try {
            retriever.setDataSource(appContext, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("EditorMediaGateway", "probeAudioLayer failed for $uri", t)
            10_000L
        } finally {
            runCatching { retriever.release() }
        }
        return EditorAudioLayer(
            id = UUID.randomUUID().toString().take(8),
            title = title,
            sourceUri = uri.toString(),
            durationMs = dur.coerceAtLeast(1_000L)
        )
    }

    suspend fun captureFreezeImageUri(clipId: String, sourceUri: String, sourceMs: Long): String? {
        val outDir = File(appContext.filesDir, "freeze_frames").apply { mkdirs() }
        val outFile = File(outDir, "freeze_${clipId}_${System.currentTimeMillis()}.png")
        val ok = analyzerEngine.captureFreezeFrameToFile(sourceUri, sourceMs, outFile)
        return if (ok) Uri.fromFile(outFile).toString() else null
    }

    suspend fun writeUtf8Text(uri: Uri, content: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) } != null
        }.getOrDefault(false)
    }

    suspend fun readUtf8Text(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
    }

    suspend fun importCubeLut(uri: Uri): Pair<CubeLut3D, String>? {
        val raw = readUtf8Text(uri) ?: return null
        val parsed = CubeLutParser.parse(raw, resolveDisplayName(uri) ?: "Custom.cube") ?: return null
        return parsed to raw
    }

    suspend fun sampleClipFrameBitmap(clip: EditorClip, timelineMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        if (clip.isCompound) return@withContext null
        val localOffset = (timelineMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
        if (clip.isFreezeFrame && clip.freezeImageUri.isNotBlank()) {
            return@withContext decodeBitmapFromUri(Uri.parse(clip.freezeImageUri))
        }
        if (clip.isProcedural || clip.sourceUri.isBlank()) return@withContext null
        val sourceMs = clip.trimStartMs + (localOffset * clip.speed).roundToLong()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, Uri.parse(clip.sourceUri))
            retriever.getFrameAtTime(sourceMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("EditorMediaGateway", "sampleClipFrameBitmap failed for ${clip.id}", t)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun decodeBitmapFromUri(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = 2 })
            }
        }.getOrNull()
    }

    suspend fun computeScopesForClip(clip: EditorClip, timelineMs: Long): VideoScopeData? = withContext(Dispatchers.Default) {
        val frame = sampleClipFrameBitmap(clip, timelineMs) ?: return@withContext null
        try { VideoScopesEngine.computeScopes(frame) } finally { frame.recycle() }
    }

    suspend fun computeWhiteBalanceAtPoint(
        clip: EditorClip,
        timelineMs: Long,
        normX: Float,
        normY: Float
    ): Pair<Float, Float>? = withContext(Dispatchers.Default) {
        val frame = sampleClipFrameBitmap(clip, timelineMs) ?: return@withContext null
        try {
            val px = (normX.coerceIn(0f, 1f) * (frame.width - 1)).toInt()
            val py = (normY.coerceIn(0f, 1f) * (frame.height - 1)).toInt()
            var rSum = 0; var gSum = 0; var bSum = 0; var count = 0
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val c = frame.getPixel((px + dx).coerceIn(0, frame.width - 1), (py + dy).coerceIn(0, frame.height - 1))
                    rSum += Color.red(c); gSum += Color.green(c); bSum += Color.blue(c); count++
                }
            }
            ColorMatchEngine.computeWhiteBalanceCorrection(rSum / count, gSum / count, bSum / count)
        } finally { frame.recycle() }
    }

    suspend fun computeReinhardMatchMerged(
        clip: EditorClip,
        timelineMs: Long,
        referenceImageUri: Uri,
        existingConfig: ColorGradingConfig
    ): ColorGradingConfig? = withContext(Dispatchers.Default) {
        val refBmp = decodeBitmapFromUri(referenceImageUri) ?: return@withContext null
        val srcBmp = sampleClipFrameBitmap(clip, timelineMs)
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
        } finally { srcBmp?.recycle(); refBmp.recycle() }
    }

    suspend fun scanFacesForPrivacyBlur(clip: EditorClip): FaceScanResult =
        MlKitVisionEngine.scanFacesForPrivacyBlur(appContext, clip)

    suspend fun pickBestSmilingFrames(clip: EditorClip, maxCandidates: Int = 5): List<SmilingFrameCandidate> =
        MlKitVisionEngine.pickBestSmilingFrames(appContext, clip, maxCandidates)

    suspend fun computeSmartFaceReframe(clip: EditorClip): SmartReframeConfig =
        MlKitVisionEngine.computeSmartFaceReframe(appContext, clip)

    suspend fun trackMovingObject(
        clip: EditorClip,
        seedNormX: Float,
        seedNormY: Float,
        attachMode: ObjectAttachMode,
        overlayText: String
    ): TrackedObjectAttachment? =
        MlKitVisionEngine.trackMovingObject(appContext, clip, seedNormX, seedNormY, attachMode, overlayText)

    suspend fun syncAudioTracks(refUri: String, targetUri: String, refTrimStartMs: Long): AudioSyncResult? =
        AudioSyncEngine.syncAudioTracks(appContext, refUri, targetUri, refTrimStartMs)

    suspend fun readSrtCuesFromUri(uri: Uri): List<EditableSubtitleCue>? =
        readUtf8Text(uri)?.let { Stage6SubtitleEngine.parseRawSubtitles(it) }

    suspend fun writeSrtCuesToUri(uri: Uri, cues: List<EditableSubtitleCue>): Boolean =
        writeUtf8Text(uri, Stage6SubtitleEngine.exportToSrt(cues))

    fun buildPresetAnimatedPath(presetKey: String, startMs: Long): AnimatedPathOverlay {
        val points = when (presetKey) {
            "UNDERLINE" -> listOf(
                NormalizedPathPoint(0.22f, 0.72f), NormalizedPathPoint(0.42f, 0.70f),
                NormalizedPathPoint(0.62f, 0.71f), NormalizedPathPoint(0.78f, 0.72f)
            )
            "CIRCLE" -> listOf(
                NormalizedPathPoint(0.50f, 0.28f), NormalizedPathPoint(0.68f, 0.34f),
                NormalizedPathPoint(0.70f, 0.50f), NormalizedPathPoint(0.64f, 0.66f),
                NormalizedPathPoint(0.48f, 0.69f), NormalizedPathPoint(0.32f, 0.62f),
                NormalizedPathPoint(0.30f, 0.45f), NormalizedPathPoint(0.36f, 0.31f),
                NormalizedPathPoint(0.50f, 0.28f)
            )
            else -> listOf(
                NormalizedPathPoint(0.25f, 0.68f), NormalizedPathPoint(0.42f, 0.55f),
                NormalizedPathPoint(0.58f, 0.46f), NormalizedPathPoint(0.72f, 0.34f),
                NormalizedPathPoint(0.64f, 0.35f), NormalizedPathPoint(0.72f, 0.34f),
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
