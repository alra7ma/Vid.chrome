package com.example.data.local.stage8

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.example.core.util.MediaCodecCompatUtils
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.AudioDspProcessor
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.CollageGridLayout
import com.example.data.model.EditorAspectRatio
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.SlideshowTransitionType
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

internal class CanvasVideoEncoderOps(
    private val context: Context,
    private val audioEngine: AudioCodecAndTagEngine,
    private val losslessTools: LosslessVideoToolsEngine
) {

    fun dimensionsForAspect(aspectRatio: EditorAspectRatio): Pair<Int, Int> = when (aspectRatio) {
        EditorAspectRatio.RATIO_9_16 -> 720 to 1280
        EditorAspectRatio.RATIO_1_1 -> 720 to 720
        EditorAspectRatio.RATIO_4_5 -> 720 to 896
        EditorAspectRatio.RATIO_2_35_1 -> 1280 to 544
        else -> 1280 to 720
    }

    suspend fun renderCanvasVideoToStorage(
        fileName: String,
        width: Int,
        height: Int,
        fps: Int,
        totalDurationMs: Long,
        optionalAudioUri: String,
        optionalPcmAudio: PcmAudioBuffer?,
        saveFolderUri: String,
        onProgress: (Int) -> Unit,
        drawFrame: (Canvas, Long) -> Unit
    ): LosslessOperationOutput {
        val w = (width / 16) * 16
        val h = (height / 16) * 16
        val safeFps = fps.coerceIn(6, 60)
        val safeDur = totalDurationMs.coerceIn(800L, 120_000L)
        val totalFrames = ((safeDur * safeFps) / 1000L).toInt().coerceAtLeast(safeFps)

        val workDir = File(context.cacheDir, "vcreate_${System.currentTimeMillis()}").apply { mkdirs() }
        val outMp4 = File(workDir, fileName)
        val tempAudioFile = File(workDir, "audio_track.m4a")

        try {
            var hasAudioTrack = false
            val pcmToMux: PcmAudioBuffer? = when {
                optionalPcmAudio != null -> optionalPcmAudio
                optionalAudioUri.isNotBlank() -> audioEngine.decodeUriToPcm(optionalAudioUri, maxDurationMs = safeDur).getOrNull()
                else -> null
            }
            if (pcmToMux != null && pcmToMux.frameCount > 0) {
                val fitted = if (pcmToMux.durationMs < safeDur) {
                    AudioDspProcessor.extendSeamlessLoop(pcmToMux, safeDur, crossfadeMs = 200)
                } else {
                    AudioDspProcessor.sliceBuffer(pcmToMux, 0L, safeDur)
                }
                val enc = audioEngine.encodeAndSaveAudio(
                    buffer = fitted,
                    baseName = "tmp_canvas_aac",
                    format = AudioExportFormat.M4A_AAC,
                    bitrateOption = AudioBitrateOption.KBPS_192,
                    sampleRateOption = AudioSampleRateOption.HZ_44100
                )
                enc.onSuccess { out ->
                    context.contentResolver.openInputStream(Uri.parse(out.uriString))?.use { inp ->
                        tempAudioFile.outputStream().use { it.write(inp.readBytes()) }
                    }
                    hasAudioTrack = tempAudioFile.exists() && tempAudioFile.length() > 128L
                }
            }

            val videoFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, safeFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val aExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false

            try {
                vCodec.configure(videoFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val inputSurface = vCodec.createInputSurface()
                vCodec.start()

                var aTrackSrc = -1
                var aFmt: MediaFormat? = null
                if (hasAudioTrack) {
                    aExtractor.setDataSource(tempAudioFile.absolutePath)
                    for (t in 0 until aExtractor.trackCount) {
                        val fmt = aExtractor.getTrackFormat(t)
                        if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                            aTrackSrc = t
                            aFmt = fmt
                            break
                        }
                    }
                }

                muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var vTrackMux = -1
                var aTrackMux = -1
                val info = MediaCodec.BufferInfo()

                fun drainVideo(eos: Boolean) {
                    if (eos) vCodec.signalEndOfInputStream()
                    while (true) {
                        val outIdx = vCodec.dequeueOutputBuffer(info, 8_000L)
                        if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            if (!eos) break
                        } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            vTrackMux = muxer.addTrack(vCodec.outputFormat)
                            if (aTrackSrc >= 0 && aFmt != null) {
                                aExtractor.selectTrack(aTrackSrc)
                                aTrackMux = muxer.addTrack(aFmt)
                            }
                            muxer.start()
                            muxerStarted = true
                        } else if (outIdx >= 0) {
                            val buf = vCodec.getOutputBuffer(outIdx)
                            if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer.writeSampleData(vTrackMux, buf, info)
                            }
                            vCodec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }

                for (frameIdx in 0 until totalFrames) {
                    val timeMs = (frameIdx.toLong() * 1000L) / safeFps
                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        drawFrame(canvas, timeMs)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    drainVideo(eos = false)
                    if (frameIdx % 8 == 0) onProgress((frameIdx * 85) / totalFrames)
                }
                drainVideo(eos = true)

                if (muxerStarted && aTrackMux >= 0) {
                    val aBuf = ByteBuffer.allocate(65536)
                    val aInfo = MediaCodec.BufferInfo()
                    while (true) {
                        val sz = aExtractor.readSampleData(aBuf, 0)
                        if (sz < 0) break
                        aInfo.offset = 0
                        aInfo.size = sz
                        aInfo.presentationTimeUs = aExtractor.sampleTime
                        aInfo.flags = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
                        muxer.writeSampleData(aTrackMux, aBuf, aInfo)
                        aExtractor.advance()
                    }
                }
                onProgress(95)
            } finally {
                runCatching { vCodec.stop() }
                runCatching { vCodec.release() }
                runCatching { aExtractor.release() }
                if (muxerStarted) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
            }

            if (!outMp4.exists() || outMp4.length() == 0L) {
                throw IllegalStateException("تعذر إنشاء ملف الفيديو")
            }
            val savedUri = losslessTools.saveVideoOrContainerToStorage(outMp4, fileName, "video/mp4", saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ ملف الفيديو الناتج")
            onProgress(100)
            return LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(fileName),
                totalOutputBytes = outMp4.length(),
                note = "تم إنتاج الفيديو بنجاح (${outMp4.length() / 1024} KB)"
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    fun decodeScaledBitmap(uriOrPath: String, maxW: Int, maxH: Int): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val isFile = uriOrPath.startsWith("/")
        if (isFile) {
            BitmapFactory.decodeFile(uriOrPath, opts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
        var sampleSize = 1
        val reqMax = max(maxW, maxH).coerceAtLeast(360)
        while (max(opts.outWidth / sampleSize, opts.outHeight / sampleSize) > reqMax * 2) {
            sampleSize *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = if (isFile) {
            BitmapFactory.decodeFile(uriOrPath, decOpts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it, null, decOpts) }
        }
        return bmp ?: Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
    }

    fun drawGradientBackground(canvas: Canvas, w: Float, h: Float, topColor: Int, bottomColor: Int) {
        val bg = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, bg)
    }

    fun drawSlideWithTransition(
        canvas: Canvas,
        cur: Bitmap,
        next: Bitmap?,
        w: Float,
        h: Float,
        u: Float,
        transFrac: Float,
        transition: SlideshowTransitionType
    ) {
        val full = RectF(0f, 0f, w, h)
        when (transition) {
            SlideshowTransitionType.KEN_BURNS -> {
                val scale = 1.0f + u * 0.14f
                drawBitmapCenterCropScaled(canvas, cur, full, scale, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            SlideshowTransitionType.CROSS_FADE -> {
                drawBitmapCenterCropScaled(canvas, cur, full, 1.04f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (transFrac * 255).toInt() }
                    drawBitmapCenterCropScaled(canvas, next, full, 1.0f, p)
                }
            }
            SlideshowTransitionType.SLIDE_LEFT -> {
                val dx = if (next != null) -transFrac * w else 0f
                drawBitmapCenterCropScaled(canvas, cur, RectF(dx, 0f, w + dx, h), 1.02f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    drawBitmapCenterCropScaled(canvas, next, RectF(w + dx, 0f, w * 2 + dx, h), 1.02f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
            SlideshowTransitionType.ZOOM_PULSE -> {
                val zoom = 1.0f + 0.12f * sin(u * PI).toFloat()
                drawBitmapCenterCropScaled(canvas, cur, full, zoom, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            SlideshowTransitionType.WIPE_HORIZONTAL -> {
                drawBitmapCenterCropScaled(canvas, cur, full, 1.0f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    canvas.save()
                    canvas.clipRect(0f, 0f, w * transFrac, h)
                    drawBitmapCenterCropScaled(canvas, next, full, 1.0f, Paint(Paint.FILTER_BITMAP_FLAG))
                    canvas.restore()
                }
            }
        }
    }

    fun drawBitmapCenterCropScaled(canvas: Canvas, bmp: Bitmap, dst: RectF, extraScale: Float, paint: Paint) {
        if (bmp.width <= 0 || bmp.height <= 0) return
        val scaleBase = max(dst.width() / bmp.width.toFloat(), dst.height() / bmp.height.toFloat())
        val finalScale = scaleBase * extraScale
        val dw = bmp.width * finalScale
        val dh = bmp.height * finalScale
        val left = dst.centerX() - dw * 0.5f
        val top = dst.centerY() - dh * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
    }

    fun drawArabicCaptionBanner(canvas: Canvas, caption: String, w: Float, h: Float, accent: Int, typeface: Typeface?) {
        val pill = RectF(w * 0.08f, h * 0.78f, w * 0.92f, h * 0.89f)
        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA0A0F1A.toInt() }
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(pill, 22f, 22f, bgP)
        canvas.drawRoundRect(pill, 22f, 22f, strokeP)

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.040f
            textAlign = Paint.Align.CENTER
            this.typeface = typeface ?: Typeface.DEFAULT_BOLD
        }
        canvas.drawText(caption, w * 0.5f, pill.centerY() + w * 0.014f, tp)
    }

    companion object {
        fun computeCollageRects(layout: CollageGridLayout, w: Float, h: Float, gap: Float = 16f): List<RectF> {
            val pad = gap * 1.5f
            val innerW = w - pad * 2f
            val innerH = h - pad * 2f
            return when (layout) {
                CollageGridLayout.SPLIT_2_VERTICAL -> {
                    val cellH = (innerH - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + innerW, pad + cellH),
                        RectF(pad, pad + cellH + gap, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.TRIPLE_FEATURE -> {
                    val topH = innerH * 0.54f
                    val botTop = pad + topH + gap
                    val botW = (innerW - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + innerW, pad + topH),
                        RectF(pad, botTop, pad + botW, pad + innerH),
                        RectF(pad + botW + gap, botTop, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.GRID_2X2 -> {
                    val cw = (innerW - gap) / 2f
                    val ch = (innerH - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + cw, pad + ch),
                        RectF(pad + cw + gap, pad, pad + innerW, pad + ch),
                        RectF(pad, pad + ch + gap, pad + cw, pad + innerH),
                        RectF(pad + cw + gap, pad + ch + gap, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.GRID_3X2 -> {
                    val cw = (innerW - gap) / 2f
                    val ch = (innerH - gap * 2f) / 3f
                    (0 until 6).map { idx ->
                        val col = idx % 2
                        val row = idx / 2
                        val l = pad + col * (cw + gap)
                        val t = pad + row * (ch + gap)
                        RectF(l, t, l + cw, t + ch)
                    }
                }
            }
        }

        fun splitScriptIntoCards(rawText: String, maxCharsPerCard: Int = 72): List<String> {
            val sentences = rawText.trim()
                .split(Regex("""[\n.!؟]+"""))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val cards = mutableListOf<String>()
            sentences.forEach { sentence ->
                if (sentence.length <= maxCharsPerCard) {
                    cards += sentence
                } else {
                    val words = sentence.split(Regex("""\s+"""))
                    val buf = StringBuilder()
                    for (word in words) {
                        if (buf.length + word.length + 1 > maxCharsPerCard && buf.isNotEmpty()) {
                            cards += buf.toString().trim()
                            buf.clear()
                        }
                        if (buf.isNotEmpty()) buf.append(' ')
                        buf.append(word)
                    }
                    if (buf.isNotEmpty()) cards += buf.toString().trim()
                }
            }
            return cards
        }
    }
}
