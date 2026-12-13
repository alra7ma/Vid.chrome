package com.example.data.stage8

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.data.editor.EditorAspectRatio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

object CompressionEstimator {

    /**
     * Computes exact bitrate, height recommendation, and output size estimate for either
     * manual bitrate mode or Target File Size (MB) mode (e.g. 10MB / 25MB / 100MB / Custom).
     */
    fun estimatePlan(
        durationMs: Long,
        originalSizeBytes: Long,
        codec: VideoCompressionCodec,
        resolutionPreset: CompressionResolutionPreset,
        manualVideoBitrateKbps: Int,
        targetFileSizeMb: Float? = null,
        audioBitrateKbps: Int = 128
    ): CompressionPlanEstimate {
        val durSec = (durationMs.coerceAtLeast(1000L) / 1000.0)
        val audioBps = audioBitrateKbps.coerceIn(64, 192) * 1000

        val rawVideoBps: Int
        val recHeight: Int
        if (targetFileSizeMb != null && targetFileSizeMb > 0f) {
            // Leave ~4% MP4 container & keyframe overhead headroom so final file comfortably fits <= Target MB
            val targetBits = (targetFileSizeMb * 1024.0 * 1024.0 * 8.0 * 0.94).toLong()
            val totalBps = (targetBits / durSec).toLong()
            val usableAudioBps = if (totalBps < 380_000L) 64_000 else audioBps
            rawVideoBps = (totalBps - usableAudioBps).coerceIn(180_000L, 18_000_000L).toInt()
            recHeight = when {
                resolutionPreset != CompressionResolutionPreset.ORIGINAL -> resolutionPreset.maxHeight
                rawVideoBps < 480_000 -> 360
                rawVideoBps < 950_000 -> 480
                rawVideoBps < 2_400_000 -> 720
                else -> 1080
            }
            val estBytes = (((rawVideoBps.toLong() + usableAudioBps.toLong()) * durSec) / 8.0).toLong()
            val pct = if (originalSizeBytes > 0L) ((estBytes * 100L) / originalSizeBytes).toInt().coerceIn(5, 100) else 50
            return CompressionPlanEstimate(
                estimatedSizeBytes = estBytes,
                calculatedVideoBitrateBps = rawVideoBps,
                audioBitrateBps = usableAudioBps,
                recommendedMaxHeight = recHeight,
                compressionRatioPercent = pct
            )
        } else {
            // In manual mode, HEVC achieves equivalent visual perceptual quality at ~56% bitrate (saving nearly half the size)
            rawVideoBps = ((manualVideoBitrateKbps.coerceIn(250, 25_000) * 1000f) * codec.sizeMultiplier).roundToInt()
            recHeight = resolutionPreset.maxHeight
            val estBytes = (((rawVideoBps.toLong() + audioBps.toLong()) * durSec) / 8.0).toLong()
            val pct = if (originalSizeBytes > 0L) ((estBytes * 100L) / originalSizeBytes).toInt().coerceIn(5, 100) else 55
            return CompressionPlanEstimate(
                estimatedSizeBytes = estBytes,
                calculatedVideoBitrateBps = rawVideoBps,
                audioBitrateBps = audioBps,
                recommendedMaxHeight = recHeight,
                compressionRatioPercent = pct
            )
        }
    }
}

data class VideoProbeSummary(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val bitrateBps: Long
)

@OptIn(UnstableApi::class)
class SmartCompressorEngine(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {

    fun probeVideoSummary(uriString: String): VideoProbeSummary {
        val uri = Uri.parse(uriString)
        val sizeBytes = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        }.getOrDefault(0L)

        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
            val br = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 3_000_000L
            VideoProbeSummary(dur, w, h, max(sizeBytes, (br * dur) / 8000L), br)
        } catch (_: Throwable) {
            VideoProbeSummary(10_000L, 1280, 720, sizeBytes, 3_000_000L)
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Hardware-accelerated smart video compressor supporting H.264 / HEVC, custom resolution, FPS,
     * platform presets, and exact Target File Size (10MB / 25MB / 100MB / custom).
     */
    suspend fun compressVideo(
        sourceUriString: String,
        codec: VideoCompressionCodec,
        resolutionPreset: CompressionResolutionPreset,
        manualVideoBitrateKbps: Int,
        targetFps: Int,
        targetFileSizeMb: Float?,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> {
        val uriCheck = MediaEdgeCaseGuards.validateReadableMediaUri(context, sourceUriString)
        if (uriCheck.isFailure) {
            return Result.failure(uriCheck.exceptionOrNull() ?: IllegalArgumentException("ملف الفيديو غير قابل للقراءة"))
        }
        val probe = withContext(Dispatchers.IO) { probeVideoSummary(sourceUriString) }
        val plan = CompressionEstimator.estimatePlan(
            durationMs = probe.durationMs,
            originalSizeBytes = probe.sizeBytes,
            codec = codec,
            resolutionPreset = resolutionPreset,
            manualVideoBitrateKbps = manualVideoBitrateKbps,
            targetFileSizeMb = targetFileSizeMb
        )
        val spaceCheck = StoragePreflightGuard.checkSpace(
            targetDir = context.cacheDir,
            estimatedOutputBytes = plan.estimatedSizeBytes,
            minSafetyMarginMb = 48
        )
        if (spaceCheck is StorageCheckResult.Insufficient) {
            return Result.failure(IllegalStateException(spaceCheck.messageAr))
        }

        val workDir = File(context.cacheDir, "comp_${System.currentTimeMillis()}").apply { mkdirs() }
        val outName = "Compressed_${codec.extTag()}_${System.currentTimeMillis()}.mp4"
        val outMp4 = File(workDir, outName)

        return try {
            val videoEffects = mutableListOf<Effect>()
            if (plan.recommendedMaxHeight > 0 && (probe.height > plan.recommendedMaxHeight || resolutionPreset != CompressionResolutionPreset.ORIGINAL)) {
                videoEffects += Presentation.createForHeight(plan.recommendedMaxHeight)
            }
            if (targetFps in 15..29) {
                videoEffects += FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat())
            }

            val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(sourceUriString)))
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
            val composition = Composition.Builder(EditedMediaItemSequence(listOf(editedItem))).build()

            val mime = if (codec == VideoCompressionCodec.HEVC_H265) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
            val txResult = runTransformerWithBitrate(
                composition = composition,
                outputFile = outMp4,
                videoMime = mime,
                videoBitrateBps = plan.calculatedVideoBitrateBps,
                audioBitrateBps = plan.audioBitrateBps,
                onProgress = onProgress
            )
            if (txResult.isFailure || !outMp4.exists() || outMp4.length() == 0L) {
                throw txResult.exceptionOrNull() ?: IllegalStateException("تعذر ضغط الفيديو بالعتاد")
            }

            val savedUri = withContext(Dispatchers.IO) {
                losslessTools.saveVideoOrContainerToStorage(outMp4, outName, "video/mp4", saveFolderUri)
            } ?: throw IllegalStateException("تعذر حفظ الفيديو المضغوط")

            val savedPct = if (probe.sizeBytes > 0L) {
                val reduction = 100 - ((outMp4.length() * 100L) / probe.sizeBytes).toInt()
                "توفير ${reduction.coerceAtLeast(0)}%"
            } else ""

            Result.success(
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outMp4.length(),
                    note = "تم الضغط (${outMp4.length() / (1024 * 1024)} MB) $savedPct"
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * Multi-Aspect Batch Export: exports each selected video across multiple aspect ratios (e.g. 16:9 + 9:16 + 1:1)
     * in a single batch workflow.
     */
    suspend fun exportMultiAspectBatch(
        sourceUris: List<String>,
        aspects: List<EditorAspectRatio>,
        saveFolderUri: String = "",
        onProgress: (completedJobs: Int, totalJobs: Int, activeLabel: String) -> Unit = { _, _, _ -> }
    ): Result<LosslessOperationOutput> {
        if (sourceUris.isEmpty() || aspects.isEmpty()) {
            return Result.failure(IllegalArgumentException("اختر فيديو ومقاساً واحداً على الأقل"))
        }
        val spaceCheck = StoragePreflightGuard.checkSpace(
            targetDir = context.cacheDir,
            estimatedOutputBytes = (sourceUris.size * aspects.size * 20L * 1024L * 1024L),
            minSafetyMarginMb = 64
        )
        if (spaceCheck is StorageCheckResult.Insufficient) {
            return Result.failure(IllegalStateException(spaceCheck.messageAr))
        }
        val total = sourceUris.size * aspects.size
        var done = 0
        val outUris = mutableListOf<String>()
        val outNames = mutableListOf<String>()
        var totalBytes = 0L

        val workDir = File(context.cacheDir, "multiaspect_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            sourceUris.forEachIndexed { vIdx, uri ->
                aspects.forEach { aspect ->
                    val tag = aspect.labelAr.substringBefore(" ").replace(":", "x")
                    val name = "Batch_${vIdx + 1}_${tag}_${System.currentTimeMillis() % 10000}.mp4"
                    val file = File(workDir, name)
                    onProgress(done, total, "تصدير مقطع ${vIdx + 1} بمقاس ${aspect.labelAr}...")

                    val effects = if (aspect != EditorAspectRatio.FREE) {
                        listOf(Presentation.createForAspectRatio(aspect.ratioFloat, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                    } else emptyList()

                    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(uri)))
                        .setEffects(Effects(emptyList(), effects))
                        .build()
                    val comp = Composition.Builder(EditedMediaItemSequence(listOf(item))).build()
                    val res = runTransformerWithBitrate(comp, file, MimeTypes.VIDEO_H264, 3_500_000, 128_000) {}
                    if (res.isSuccess && file.exists() && file.length() > 0L) {
                        val saved = withContext(Dispatchers.IO) {
                            losslessTools.saveVideoOrContainerToStorage(file, name, "video/mp4", saveFolderUri)
                        }
                        if (saved != null) {
                            outUris += saved
                            outNames += name
                            totalBytes += file.length()
                        }
                    }
                    done++
                }
            }
            if (outUris.isEmpty()) return Result.failure(IllegalStateException("فشل التصدير متعدد المقاسات"))
            return Result.success(
                LosslessOperationOutput(
                    outputUris = outUris,
                    outputNames = outNames,
                    totalOutputBytes = totalBytes,
                    note = "تم تصدير ${outUris.size} نسخ متعددة المقاسات دفعة واحدة"
                )
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * Batch Intro / Outro Stamping: prepends [introUri] and/or appends [outroUri] cleanly to every video in [mainUris].
     */
    suspend fun batchStampIntroOutro(
        introUri: String?,
        outroUri: String?,
        mainUris: List<String>,
        saveFolderUri: String = "",
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<LosslessOperationOutput> {
        if (mainUris.isEmpty() || (introUri.isNullOrBlank() && outroUri.isNullOrBlank())) {
            return Result.failure(IllegalArgumentException("أضف فيديو رئيسي مع مقدمة أو خاتمة على الأقل"))
        }
        val workDir = File(context.cacheDir, "stamp_${System.currentTimeMillis()}").apply { mkdirs() }
        val outUris = mutableListOf<String>()
        val outNames = mutableListOf<String>()
        var totalBytes = 0L

        try {
            mainUris.forEachIndexed { idx, mainUri ->
                val sequenceItems = mutableListOf<EditedMediaItem>()
                if (!introUri.isNullOrBlank()) {
                    sequenceItems += EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(introUri))).build()
                }
                sequenceItems += EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(mainUri))).build()
                if (!outroUri.isNullOrBlank()) {
                    sequenceItems += EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(outroUri))).build()
                }

                val name = "Stamped_${idx + 1}_${System.currentTimeMillis() % 10000}.mp4"
                val outFile = File(workDir, name)
                val comp = Composition.Builder(EditedMediaItemSequence(sequenceItems)).build()
                val res = runTransformerWithBitrate(comp, outFile, MimeTypes.VIDEO_H264, 4_200_000, 128_000) {}
                if (res.isSuccess && outFile.exists() && outFile.length() > 0L) {
                    val saved = withContext(Dispatchers.IO) {
                        losslessTools.saveVideoOrContainerToStorage(outFile, name, "video/mp4", saveFolderUri)
                    }
                    if (saved != null) {
                        outUris += saved
                        outNames += name
                        totalBytes += outFile.length()
                    }
                }
                onProgress(idx + 1, mainUris.size)
            }
            if (outUris.isEmpty()) return Result.failure(IllegalStateException("فشل ختم المقدمة والخاتمة الجماعي"))
            return Result.success(
                LosslessOperationOutput(
                    outputUris = outUris,
                    outputNames = outNames,
                    totalOutputBytes = totalBytes,
                    note = "تم ختم ${outUris.size} فيديوهات بالمقدمة/الخاتمة بنجاح"
                )
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private suspend fun runTransformerWithBitrate(
        composition: Composition,
        outputFile: File,
        videoMime: String,
        videoBitrateBps: Int,
        audioBitrateBps: Int,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(videoBitrateBps.coerceIn(150_000, 28_000_000))
                        .build()
                )
                .setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder()
                        .setBitrate(audioBitrateBps.coerceIn(64_000, 256_000))
                        .build()
                )
                .setEnableFallback(true)
                .build()

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(videoMime)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Result.success(Unit))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            transformer.start(composition, outputFile.absolutePath)

            val holder = ProgressHolder()
            val poller = CoroutineScope(Dispatchers.Main).launch {
                while (isActive && cont.isActive) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress.coerceIn(0, 99))
                    }
                    delay(250L)
                }
            }

            cont.invokeOnCancellation {
                poller.cancel()
                transformer.cancel()
            }
        }
    }

    private fun VideoCompressionCodec.extTag(): String =
        if (this == VideoCompressionCodec.HEVC_H265) "HEVC" else "H264"
}
