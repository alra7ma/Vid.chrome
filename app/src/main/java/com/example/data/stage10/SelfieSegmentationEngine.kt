package com.example.data.stage10

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage8.LosslessVideoToolsEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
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
        runCatching {
            val fg = decodeScaledBitmap(sourceUriString, 1280, 1280)
                ?: throw IllegalStateException("تعذر قراءة الصورة المحددة")
            val bg = if (mode == SelfieSegMode.CUSTOM_BACKGROUND && !customBackgroundUri.isNullOrBlank()) {
                decodeScaledBitmap(customBackgroundUri, fg.width, fg.height)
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
            val savedUri = savePngToPictures(composited, fileName)
            composited to savedUri.toString()
        }
    }

    suspend fun segmentFrameStream(
        frameBitmap: Bitmap,
        mode: SelfieSegMode,
        customBackground: Bitmap? = null,
        blurRadius: Int = 10
    ): Bitmap? = withContext(Dispatchers.Default) {
        runCatching {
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
        runCatching {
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
                    decodeScaledBitmap(customBackgroundUri, outW, outH)
                } else null

                val fps = 18
                val maxDurationMs = durationMs.coerceAtMost(60_000L)
                val totalFrames = ((maxDurationMs / 1000.0) * fps).roundToInt().coerceAtLeast(1)

                val silentMp4 = File(workDir, "seg_video_only.mp4")
                encodeSegmentedFrames(
                    retriever = retriever,
                    outFile = silentMp4,
                    outW = outW,
                    outH = outH,
                    fps = fps,
                    totalFrames = totalFrames,
                    mode = mode,
                    bgBitmap = bgBitmap,
                    blurRadius = blurRadius,
                    onProgress = { pct -> onProgress((pct * 85) / 100) }
                )

                // Preserve audio from source video if available
                val finalMp4 = File(workDir, "SelfieSeg_${System.currentTimeMillis()}.mp4")
                val muxedWithAudio = muxVideoWithSourceAudio(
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

    private suspend fun encodeSegmentedFrames(
        retriever: MediaMetadataRetriever,
        outFile: File,
        outW: Int,
        outH: Int,
        fps: Int,
        totalFrames: Int,
        mode: SelfieSegMode,
        bgBitmap: Bitmap?,
        blurRadius: Int,
        onProgress: (Int) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = encoder.createInputSurface()
        encoder.start()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drain(eos: Boolean) {
            if (eos) encoder.signalEndOfInputStream()
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(info, 8_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!eos) break
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val buf = encoder.getOutputBuffer(outIdx)
                    if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, buf, info)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }

        try {
            val checkerBg = if (mode == SelfieSegMode.TRANSPARENT_CUTOUT) null else null
            for (idx in 0 until totalFrames) {
                val timeUs = (idx.toLong() * 1_000_000L) / fps
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                val scaledFg = if (raw != null) {
                    Bitmap.createScaledBitmap(raw, outW, outH, true).also { if (it !== raw) raw.recycle() }
                } else {
                    Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                }

                val segmented = segmentFrameStream(scaledFg, mode, bgBitmap ?: checkerBg, blurRadius) ?: scaledFg
                val canvas = surface.lockCanvas(null)
                try {
                    if (mode == SelfieSegMode.TRANSPARENT_CUTOUT) {
                        canvas.drawColor(Color.rgb(0, 177, 64)) // Studio Green screen fallback in video
                    } else {
                        canvas.drawColor(Color.BLACK)
                    }
                    canvas.drawBitmap(segmented, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                if (segmented !== scaledFg && !segmented.isRecycled) segmented.recycle()
                if (!scaledFg.isRecycled) scaledFg.recycle()
                drain(eos = false)
                onProgress((idx * 100) / totalFrames)
            }
            drain(eos = true)
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { surface.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun muxVideoWithSourceAudio(
        videoOnlyFile: File,
        audioSourceUri: String,
        outputMp4: File
    ): Boolean {
        val vExtractor = MediaExtractor()
        val aExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            vExtractor.setDataSource(videoOnlyFile.absolutePath)
            var vTrackSrc = -1
            for (i in 0 until vExtractor.trackCount) {
                if (vExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                    vTrackSrc = i
                    break
                }
            }
            if (vTrackSrc < 0) return false
            vExtractor.selectTrack(vTrackSrc)

            if (audioSourceUri.startsWith("/")) {
                aExtractor.setDataSource(audioSourceUri)
            } else {
                aExtractor.setDataSource(context, Uri.parse(audioSourceUri), null)
            }
            var aTrackSrc = -1
            for (i in 0 until aExtractor.trackCount) {
                if (aExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    aTrackSrc = i
                    break
                }
            }
            if (aTrackSrc < 0) return false
            aExtractor.selectTrack(aTrackSrc)

            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vDst = muxer.addTrack(vExtractor.getTrackFormat(vTrackSrc))
            val aDst = muxer.addTrack(aExtractor.getTrackFormat(aTrackSrc))
            muxer.start()
            muxerStarted = true

            val buf = ByteBuffer.allocate(131072)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sz = vExtractor.readSampleData(buf, 0)
                if (sz < 0) break
                info.set(
                    0,
                    sz,
                    vExtractor.sampleTime,
                    com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(vExtractor.sampleFlags)
                )
                muxer.writeSampleData(vDst, buf, info)
                vExtractor.advance()
            }
            while (true) {
                val sz = aExtractor.readSampleData(buf, 0)
                if (sz < 0 || aExtractor.sampleTime > 60_000_000L) break
                info.set(
                    0,
                    sz,
                    aExtractor.sampleTime,
                    com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
                )
                muxer.writeSampleData(aDst, buf, info)
                aExtractor.advance()
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { vExtractor.release() }
            runCatching { aExtractor.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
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

    private fun decodeScaledBitmap(uriOrPath: String, maxW: Int, maxH: Int): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (uriOrPath.startsWith("/")) {
                BitmapFactory.decodeFile(uriOrPath, opts)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }
            var sample = 1
            while (max(opts.outWidth / sample, opts.outHeight / sample) > max(maxW, maxH) * 2) {
                sample *= 2
            }
            val dec = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = if (uriOrPath.startsWith("/")) {
                BitmapFactory.decodeFile(uriOrPath, dec)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use {
                    BitmapFactory.decodeStream(it, null, dec)
                }
            } ?: return@runCatching null
            if (raw.width > maxW || raw.height > maxH) {
                val scale = min(maxW.toFloat() / raw.width, maxH.toFloat() / raw.height)
                val nw = (raw.width * scale).roundToInt().coerceAtLeast(16)
                val nh = (raw.height * scale).roundToInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(raw, nw, nh, true).also { if (it !== raw) raw.recycle() }
            } else raw
        }.getOrNull()
    }

    private fun savePngToPictures(bitmap: Bitmap, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek/Cutouts")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                return uri
            }
        }
        val outDir = File(context.filesDir, "selfie_cutouts").apply { mkdirs() }
        val file = File(outDir, fileName)
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return Uri.fromFile(file)
    }

    companion object {
        /**
         * Pure pixel compositor for Selfie Segmentation:
         * Applies soft feathered alpha mask across BLUR_BACKGROUND, CUSTOM_BACKGROUND, or TRANSPARENT_CUTOUT.
         */
        fun applyMaskComposite(
            foreground: Bitmap,
            maskConfidences: FloatArray,
            maskWidth: Int,
            maskHeight: Int,
            mode: SelfieSegMode,
            customBackground: Bitmap? = null,
            blurRadius: Int = 12
        ): Bitmap {
            val w = foreground.width
            val h = foreground.height
            if (w <= 0 || h <= 0 || maskWidth <= 0 || maskHeight <= 0 || maskConfidences.size < maskWidth * maskHeight) {
                return foreground.copy(Bitmap.Config.ARGB_8888, false)
            }

            val fgPixels = IntArray(w * h)
            foreground.getPixels(fgPixels, 0, w, 0, 0, w, h)

            val bgPixels: IntArray? = when (mode) {
                SelfieSegMode.TRANSPARENT_CUTOUT -> null
                SelfieSegMode.BLUR_BACKGROUND -> boxBlurPixels(fgPixels, w, h, blurRadius.coerceIn(3, 24))
                SelfieSegMode.CUSTOM_BACKGROUND -> {
                    val bgBmp = customBackground
                    if (bgBmp != null) {
                        val fitted = centerCropBitmap(bgBmp, w, h)
                        IntArray(w * h).also { arr ->
                            fitted.getPixels(arr, 0, w, 0, 0, w, h)
                            if (fitted !== bgBmp && !fitted.isRecycled) fitted.recycle()
                        }
                    } else {
                        boxBlurPixels(fgPixels, w, h, 14)
                    }
                }
            }

            val outPixels = IntArray(w * h)
            for (y in 0 until h) {
                val my = ((y.toFloat() / h) * maskHeight).toInt().coerceIn(0, maskHeight - 1)
                val rowOff = y * w
                val maskRow = my * maskWidth
                for (x in 0 until w) {
                    val mx = ((x.toFloat() / w) * maskWidth).toInt().coerceIn(0, maskWidth - 1)
                    val conf = maskConfidences[maskRow + mx]
                    // Smooth feather transition between 0.35 and 0.68
                    val alpha = ((conf - 0.35f) / 0.33f).coerceIn(0f, 1f)
                    val idx = rowOff + x
                    val fg = fgPixels[idx]
                    val fr = (fg shr 16) and 0xFF
                    val fgG = (fg shr 8) and 0xFF
                    val fb = fg and 0xFF

                    if (mode == SelfieSegMode.TRANSPARENT_CUTOUT || bgPixels == null) {
                        val aOut = (alpha * 255f).roundToInt().coerceIn(0, 255)
                        outPixels[idx] = (aOut shl 24) or (fr shl 16) or (fgG shl 8) or fb
                    } else {
                        val bg = bgPixels[idx]
                        val br = (bg shr 16) and 0xFF
                        val bgG = (bg shr 8) and 0xFF
                        val bb = bg and 0xFF
                        val inv = 1f - alpha
                        val r = (fr * alpha + br * inv).roundToInt().coerceIn(0, 255)
                        val g = (fgG * alpha + bgG * inv).roundToInt().coerceIn(0, 255)
                        val b = (fb * alpha + bb * inv).roundToInt().coerceIn(0, 255)
                        outPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }

            return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
        }

        private fun boxBlurPixels(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
            val horiz = IntArray(src.size)
            val vert = IntArray(src.size)
            val window = radius * 2 + 1
            for (y in 0 until h) {
                val off = y * w
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (kx in -radius..radius) {
                    val cx = kx.coerceIn(0, w - 1)
                    val p = src[off + cx]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until w) {
                    horiz[off + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val outX = (x - radius).coerceIn(0, w - 1)
                    val inX = (x + radius + 1).coerceIn(0, w - 1)
                    val pOut = src[off + outX]
                    val pIn = src[off + inX]
                    rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                    gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                    bSum += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (ky in -radius..radius) {
                    val cy = ky.coerceIn(0, h - 1)
                    val p = horiz[cy * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until h) {
                    vert[y * w + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val outY = (y - radius).coerceIn(0, h - 1)
                    val inY = (y + radius + 1).coerceIn(0, h - 1)
                    val pOut = horiz[outY * w + x]
                    val pIn = horiz[inY * w + x]
                    rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                    gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                    bSum += (pIn and 0xFF) - (pOut and 0xFF)
                }
            }
            return vert
        }

        private fun centerCropBitmap(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
            if (src.width == dstW && src.height == dstH) {
                return src
            }
            val srcPixels = IntArray(src.width * src.height)
            src.getPixels(srcPixels, 0, src.width, 0, 0, src.width, src.height)
            val scale = max(dstW.toFloat() / src.width, dstH.toFloat() / src.height)
            val scaledW = src.width * scale
            val scaledH = src.height * scale
            val offX = (scaledW - dstW) * 0.5f
            val offY = (scaledH - dstH) * 0.5f
            val outPixels = IntArray(dstW * dstH)
            for (y in 0 until dstH) {
                val sy = (((y + offY) / scale).toInt()).coerceIn(0, src.height - 1)
                val outRow = y * dstW
                val srcRow = sy * src.width
                for (x in 0 until dstW) {
                    val sx = (((x + offX) / scale).toInt()).coerceIn(0, src.width - 1)
                    outPixels[outRow + x] = srcPixels[srcRow + sx]
                }
            }
            return Bitmap.createBitmap(outPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
        }
    }
}
