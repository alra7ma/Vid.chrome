package com.example.data.local.stage9

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.core.util.suspendRunCatching
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.LosslessContainerFormat
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.PlatformComplianceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.math.max

internal class VideoComplianceAndRepairOps(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {

    suspend fun repairContainerAndFastStart(sourceUriString: String, saveFolderUri: String = ""): Result<LosslessOperationOutput> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val remuxed = losslessTools.remuxContainerLossless(
                    videoUriString = sourceUriString,
                    targetFormat = LosslessContainerFormat.MP4,
                    saveFolderUri = ""
                ).getOrThrow()
                val remuxUri = remuxed.outputUris.firstOrNull()
                    ?: throw IllegalStateException("تعذر إصلاح الحاوية")
                val fsResult = losslessTools.optimizeMp4FastStart(remuxUri, saveFolderUri).getOrThrow()
                fsResult.copy(note = "تم إعادة بناء التغليف وإصلاح التزامن + تفعيل Fast-Start بنجاح")
            }
        }

    @OptIn(UnstableApi::class)
    suspend fun autoFixForPlatform(
        sourceUriString: String,
        compliance: PlatformComplianceResult,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> {
        val platform = compliance.platform
        val workDir = File(context.cacheDir, "pfix_${System.currentTimeMillis()}").apply { mkdirs() }
        val outName = "${platform.name}_${System.currentTimeMillis()}.mp4"
        val outFile = File(workDir, outName)

        return try {
            onProgress(10)
            val mediaBuilder = MediaItem.Builder().setUri(Uri.parse(sourceUriString))
            compliance.recommendedMaxDurationMs?.let { maxDur ->
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(maxDur)
                        .build()
                )
            }

            val videoEffects = mutableListOf<Effect>()
            if (compliance.requiresVerticalCrop) {
                videoEffects += Presentation.createForAspectRatio(
                    9f / 16f,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            }
            if (compliance.recommendedMaxHeight > 0) {
                videoEffects += Presentation.createForHeight(compliance.recommendedMaxHeight)
            }

            val edited = EditedMediaItem.Builder(mediaBuilder.build())
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
            val composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(edited)).build()).build()

            val targetBps = if (compliance.recommendedMaxMb != null) {
                val durSec = ((compliance.recommendedMaxDurationMs ?: 30_000L) / 1000.0).coerceAtLeast(1.0)
                val bits = compliance.recommendedMaxMb * 1024.0 * 1024.0 * 8.0 * 0.88
                (bits / durSec - 128_000.0).toInt().coerceIn(500_000, 6_000_000)
            } else {
                4_500_000
            }

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder().setBitrate(targetBps).build()
                )
                .build()

            val txRes = suspendCancellableCoroutine<Result<Unit>> { cont ->
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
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
                transformer.start(composition, outFile.absolutePath)
                cont.invokeOnCancellation { transformer.cancel() }
            }
            if (txRes.isFailure || !outFile.exists()) {
                throw txRes.exceptionOrNull() ?: IllegalStateException("تعذر الإصلاح التلقائي للمنصة")
            }
            onProgress(95)

            val savedUri = withContext(Dispatchers.IO) {
                losslessTools.saveVideoOrContainerToStorage(outFile, outName, "video/mp4", saveFolderUri)
            } ?: throw IllegalStateException("فشل حفظ الفيديو المهيأ للمنصة")

            onProgress(100)
            Result.success(
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outFile.length(),
                    note = "تم تجهيز الفيديو متوافقاً بالكامل مع معايير ${platform.labelAr}"
                )
            )
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }

    suspend fun stripMetadataLossless(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val workDir = File(context.cacheDir, "strip_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val srcFile = File(workDir, "src.mp4")
                context.contentResolver.openInputStream(Uri.parse(sourceUriString))?.use { inp ->
                    srcFile.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("تعذر قراءة الملف المصدر")

                val muxClean = File(workDir, "muxed.mp4")
                val extractor = MediaExtractor()
                var muxer: MediaMuxer? = null
                var started = false
                try {
                    extractor.setDataSource(srcFile.absolutePath)
                    muxer = MediaMuxer(muxClean.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val trackMap = mutableMapOf<Int, Int>()
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        }
                    }
                    if (trackMap.isEmpty()) throw IllegalStateException("لا توجد مسارات وسائط صالحة")
                    muxer.start()
                    started = true
                    val buf = ByteBuffer.allocate(1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var baseUs = -1L
                    while (true) {
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) break
                        val pts = extractor.sampleTime
                        if (baseUs < 0) baseUs = pts
                        val dst = trackMap[extractor.sampleTrackIndex]
                        if (dst != null) {
                            info.set(
                                0,
                                sz,
                                (pts - baseUs).coerceAtLeast(0L),
                                MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                            )
                            muxer.writeSampleData(dst, buf, info)
                        }
                        extractor.advance()
                    }
                } finally {
                    runCatching { extractor.release() }
                    if (started) runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                val finalName = "PrivacyClean_${System.currentTimeMillis()}.mp4"
                val finalFile = File(workDir, finalName)
                val removedBoxes = Mp4MetadataStripper.stripPrivacyAtoms(muxClean, finalFile)
                val savedUri = losslessTools.saveVideoOrContainerToStorage(finalFile, finalName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ النسخة الخالية من البيانات الوصفية")

                val summary = if (removedBoxes.isNotEmpty()) {
                    "تم حذف GPS والبيانات الوصفية (${removedBoxes.joinToString(", ")}) بدون إعادة ترميز"
                } else {
                    "تم إنشاء نسخة نظيفة تماماً خالية من GPS وبيانات الجهاز والكاميرا"
                }
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(finalName),
                    totalOutputBytes = finalFile.length(),
                    note = summary
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    suspend fun fineTuneAudioSyncLossless(
        sourceUriString: String,
        audioOffsetMs: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val offsetUs = audioOffsetMs.coerceIn(-2000, 2000) * 1000L
            val workDir = File(context.cacheDir, "sync_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val outName = "Synced_${if (audioOffsetMs >= 0) "+${audioOffsetMs}" else audioOffsetMs}ms_${System.currentTimeMillis()}.mp4"
                val outFile = File(workDir, outName)
                val extractor = MediaExtractor()
                var muxer: MediaMuxer? = null
                var started = false
                try {
                    extractor.setDataSource(context, Uri.parse(sourceUriString), null)
                    muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    var videoSrc = -1
                    var audioSrc = -1
                    val trackMap = mutableMapOf<Int, Int>()
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && videoSrc < 0) {
                            videoSrc = i
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        } else if (mime.startsWith("audio/") && audioSrc < 0) {
                            audioSrc = i
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        }
                    }
                    if (videoSrc < 0 || audioSrc < 0) {
                        throw IllegalStateException("يجب أن يحتوي الفيديو على مسار فيديو ومسار صوت معاً")
                    }
                    muxer.start()
                    started = true

                    val buf = ByteBuffer.allocate(1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var baseUs = -1L
                    var lastAudioPtsUs = -1L
                    var lastVideoPtsUs = -1L

                    while (true) {
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) break
                        val rawPts = extractor.sampleTime
                        if (baseUs < 0L) baseUs = rawPts
                        val relPts = (rawPts - baseUs).coerceAtLeast(0L)
                        val src = extractor.sampleTrackIndex
                        val dst = trackMap[src]
                        if (dst != null) {
                            if (src == audioSrc) {
                                val shifted = relPts + offsetUs
                                if (shifted >= 0L && shifted > lastAudioPtsUs) {
                                    lastAudioPtsUs = shifted
                                    info.set(
                                        0,
                                        sz,
                                        shifted,
                                        MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                                    )
                                    muxer.writeSampleData(dst, buf, info)
                                }
                            } else {
                                val safeV = max(relPts, lastVideoPtsUs + 1L)
                                lastVideoPtsUs = safeV
                                info.set(
                                    0,
                                    sz,
                                    safeV,
                                    MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                                )
                                muxer.writeSampleData(dst, buf, info)
                            }
                        }
                        extractor.advance()
                    }
                } finally {
                    runCatching { extractor.release() }
                    if (started) runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                val savedUri = losslessTools.saveVideoOrContainerToStorage(outFile, outName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ الفيديو بعد ضبط التزامن")

                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outFile.length(),
                    note = "تم تعديل تزامن الصوت بمقدار ${audioOffsetMs}ms بدون إعادة ترميز"
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }
}
