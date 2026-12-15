package com.example.data.local.stage10

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.core.util.suspendRunCatching
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.SelfieSegMode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Offline Background Removal & Segmentation Engine using bundled Google ML Kit Selfie Segmentation.
 * Supports Background Blur, Custom Background Image Replacement, and Transparent PNG Cutout export
 * for photos, live preview frames, and video clips without internet access.
 */
class SelfieSegmentationEngine(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {
    private val singleImageSegmenter by lazy {
        val opts = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(opts)
    }

    private val streamSegmenter by lazy {
        val opts = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(opts)
    }

    suspend fun segmentPhoto(
        sourceUriString: String,
        mode: SelfieSegMode,
        customBackgroundUri: String? = null,
        blurRadius: Int = 14
    ): Result<Pair<Bitmap, String>> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val fg = SelfieVideoEncoderHelper.decodeScaledBitmap(context, sourceUriString, 1280, 1280)
                ?: throw IllegalStateException("تعذر قراءة الصورة المحددة")
            val bg = if (mode == SelfieSegMode.CUSTOM_BACKGROUND && !customBackgroundUri.isNullOrBlank()) {
                SelfieVideoEncoderHelper.decodeScaledBitmap(context, customBackgroundUri, fg.width, fg.height)
            } else null

            val (maskW, maskH, confidences) = runSegmenterAwait(fg, useStream = false)
            val composited = applyMaskComposite(
                foreground = fg,
                maskConfidences = confidences,
                maskWidth = maskW,
                maskHeight = maskH,
                mode = mode,
                customBackground = bg,
                blurRadius = blurRadius
            )
            val fileName = "Cutout_${System.currentTimeMillis()}.png"
            val savedUri = SelfieVideoEncoderHelper.savePngToPictures(context, composited, fileName)
            composited to savedUri.toString()
        }
    }

    suspend fun segmentFrameStream(
        frameBitmap: Bitmap,
        mode: SelfieSegMode,
        customBackground: Bitmap? = null,
        blurRadius: Int = 10
    ): Bitmap? = withContext(Dispatchers.Default) {
        suspendRunCatching {
            val (maskW, maskH, confidences) = runSegmenterAwait(frameBitmap, useStream = true)
            applyMaskComposite(
                foreground = frameBitmap,
                maskConfidences = confidences,
                maskWidth = maskW,
                maskHeight = maskH,
                mode = mode,
                customBackground = customBackground,
                blurRadius = blurRadius
            )
        }.getOrNull()
    }

    /**
     * Applies offline ML Kit Selfie Segmentation across frames of a local video clip and saves a new MP4.
     */
    suspend fun segmentVideoToMp4(
        videoUriString: String,
        mode: SelfieSegMode,
        customBackgroundUri: String? = null,
        blurRadius: Int = 14,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val retriever = MediaMetadataRetriever()
            val workDir = File(context.cacheDir, "seg_vid_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                if (videoUriString.startsWith("/")) {
                    retriever.setDataSource(videoUriString)
                } else {
                    retriever.setDataSource(context, Uri.parse(videoUriString))
                }
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 3000L
                val srcW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
                val srcH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val isRotated = rot == 90 || rot == 270
                val logicalW = if (isRotated) srcH else srcW
                val logicalH = if (isRotated) srcW else srcH

                val scale = min(1f, 720f / max(logicalW, logicalH).coerceAtLeast(1))
                val outW = (((logicalW * scale).roundToInt() / 16) * 16).coerceAtLeast(360)
                val outH = (((logicalH * scale).roundToInt() / 16) * 16).coerceAtLeast(360)

                val bgBitmap = if (mode == SelfieSegMode.CUSTOM_BACKGROUND && !customBackgroundUri.isNullOrBlank()) {
                    SelfieVideoEncoderHelper.decodeScaledBitmap(context, customBackgroundUri, outW, outH)
                } else null

                val fps = 18
                val maxDurationMs = durationMs.coerceAtMost(60_000L)
                val totalFrames = ((maxDurationMs / 1000.0) * fps).roundToInt().coerceAtLeast(1)

                val silentMp4 = File(workDir, "seg_video_only.mp4")
                SelfieVideoEncoderHelper.encodeSegmentedFrames(
                    retriever = retriever,
                    outFile = silentMp4,
                    outW = outW,
                    outH = outH,
                    fps = fps,
                    totalFrames = totalFrames,
                    mode = mode,
                    bgBitmap = bgBitmap,
                    blurRadius = blurRadius,
                    segmentFrame = ::segmentFrameStream,
                    onProgress = { pct -> onProgress((pct * 85) / 100) }
                )

                val finalMp4 = File(workDir, "SelfieSeg_${System.currentTimeMillis()}.mp4")
                val muxedWithAudio = SelfieVideoEncoderHelper.muxVideoWithSourceAudio(
                    context = context,
                    videoOnlyFile = silentMp4,
                    audioSourceUri = videoUriString,
                    outputMp4 = finalMp4
                )
                val resultFile = if (muxedWithAudio && finalMp4.exists() && finalMp4.length() > 1024L) {
                    finalMp4
                } else silentMp4

                val fileName = "SelfieSeg_${System.currentTimeMillis()}.mp4"
                val savedUri = losslessTools.saveVideoOrContainerToStorage(resultFile, fileName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ الفيديو بعد عزل الخلفية")
                onProgress(100)
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(fileName),
                    totalOutputBytes = resultFile.length(),
                    note = "تم عزل الخلفية بالذكاء المحلي بنجاح"
                )
            } finally {
                runCatching { retriever.release() }
                workDir.deleteRecursively()
            }
        }
    }

    private suspend fun runSegmenterAwait(bitmap: Bitmap, useStream: Boolean): Triple<Int, Int, FloatArray> =
        suspendCancellableCoroutine { cont ->
            val segmenter = if (useStream) streamSegmenter else singleImageSegmenter
            val input = InputImage.fromBitmap(bitmap, 0)
            segmenter.process(input)
                .addOnSuccessListener { mask ->
                    val w = mask.width
                    val h = mask.height
                    val buf = mask.buffer
                    buf.rewind()
                    val floats = FloatArray(w * h)
                    for (i in floats.indices) {
                        floats[i] = buf.float
                    }
                    if (cont.isActive) cont.resume(Triple(w, h, floats))
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
        }

    companion object {
        fun applyMaskComposite(
            foreground: Bitmap,
            maskConfidences: FloatArray,
            maskWidth: Int,
            maskHeight: Int,
            mode: SelfieSegMode,
            customBackground: Bitmap? = null,
            blurRadius: Int = 12
        ): Bitmap = applySelfieMaskComposite(
            foreground = foreground,
            maskConfidences = maskConfidences,
            maskWidth = maskWidth,
            maskHeight = maskHeight,
            mode = mode,
            customBackground = customBackground,
            blurRadius = blurRadius
        )
    }
}
