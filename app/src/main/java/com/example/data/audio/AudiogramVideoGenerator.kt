package com.example.data.audio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.res.ResourcesCompat
import androidx.documentfile.provider.DocumentFile
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class AudiogramVideoGenerator(
    private val context: Context,
    private val codecEngine: AudioCodecAndTagEngine
) {

    /**
     * Generates a real animated MP4 Audiogram Pro video (with Canvas 32-band reactive FFT spectrum,
     * waveform/circular pulse, Arabic typography, album cover & progress bar) muxed with AAC audio.
     */
    suspend fun generateAudiogramMp4(
        audioBuffer: PcmAudioBuffer,
        title: String,
        subtitle: String,
        style: AudiogramVisualStyle,
        accentColorArgb: Int = 0xFF00E5A3.toInt(),
        coverBitmap: Bitmap? = null,
        width: Int = 720,
        height: Int = 720,
        fps: Int = 24,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val w = (width / 16) * 16
            val h = (height / 16) * 16
            val safeFps = fps.coerceIn(15, 30)
            val maxDurMs = min(audioBuffer.durationMs, 120_000L).coerceAtLeast(1_000L)
            val totalVideoFrames = ((maxDurMs * safeFps) / 1000L).toInt().coerceAtLeast(safeFps)

            val workDir = File(context.cacheDir, "audiogram_${System.currentTimeMillis()}").apply { mkdirs() }
            val aacM4a = File(workDir, "audio_track.m4a")
            val finalMp4 = File(workDir, "audiogram_${System.currentTimeMillis()}.mp4")

            try {
                // 1. Encode AAC audio track cleanly to temporary M4A
                val clippedAudio = AudioDspProcessor.sliceBuffer(audioBuffer, 0L, maxDurMs)
                val encRes = codecEngine.encodeAndSaveAudio(
                    buffer = clippedAudio,
                    baseName = "audiogram_tmp_aac",
                    format = AudioExportFormat.M4A_AAC,
                    bitrateOption = AudioBitrateOption.KBPS_192,
                    sampleRateOption = AudioSampleRateOption.HZ_44100
                )
                // Also write local m4a directly in workDir via muxer/copy so extractor never hits SAF permission issues
                context.contentResolver.openInputStream(Uri.parse(encRes.getOrThrow().uriString))?.use { inp ->
                    aacM4a.outputStream().use { out -> inp.copyTo(out) }
                }
                onProgress(15)

                // 2. Configure H.264 MediaCodec Surface encoder + MediaMuxer
                val videoFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, 2_800_000)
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

                    aExtractor.setDataSource(aacM4a.absolutePath)
                    var aTrackSrc = -1
                    var aFormat: MediaFormat? = null
                    for (t in 0 until aExtractor.trackCount) {
                        val fmt = aExtractor.getTrackFormat(t)
                        if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                            aTrackSrc = t
                            aFormat = fmt
                            break
                        }
                    }

                    muxer = MediaMuxer(finalMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
                    val mono = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()

                    var vTrackMux = -1
                    var aTrackMux = -1
                    val info = MediaCodec.BufferInfo()
                    val smoothedBands = FloatArray(32)

                    fun drainVideoEncoder(eos: Boolean) {
                        if (eos) vCodec.signalEndOfInputStream()
                        while (true) {
                            val outIdx = vCodec.dequeueOutputBuffer(info, 8_000L)
                            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                                if (!eos) break
                            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                vTrackMux = muxer.addTrack(vCodec.outputFormat)
                                if (aTrackSrc >= 0 && aFormat != null) {
                                    aExtractor.selectTrack(aTrackSrc)
                                    aTrackMux = muxer.addTrack(aFormat)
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

                    for (frameIdx in 0 until totalVideoFrames) {
                        val timeMs = (frameIdx.toLong() * 1000L) / safeFps
                        val sampleStart = ((timeMs * clippedAudio.sampleRate) / 1000L).toInt()
                        val rawBands = AudioFftAndAnalysisEngine.compute32BandSpectrum(clippedAudio, sampleStart, 1024)
                        for (b in 0 until 32) {
                            smoothedBands[b] = smoothedBands[b] * 0.45f + rawBands[b] * 0.55f
                        }

                        val canvas = inputSurface.lockCanvas(null)
                        try {
                            drawAudiogramFrame(
                                canvas = canvas,
                                w = w.toFloat(),
                                h = h.toFloat(),
                                title = title.ifBlank { "فيديوهاتك Audio" },
                                subtitle = subtitle.ifBlank { "إنتاج صوتي احترافي" },
                                style = style,
                                accentColor = accentColorArgb,
                                bands = smoothedBands,
                                timeMs = timeMs,
                                totalMs = maxDurMs,
                                coverBitmap = coverBitmap,
                                cairoTypeface = cairo,
                                monoTypeface = mono
                            )
                        } finally {
                            inputSurface.unlockCanvasAndPost(canvas)
                        }
                        drainVideoEncoder(eos = false)
                        if (frameIdx % 10 == 0) {
                            onProgress(15 + ((frameIdx * 75) / totalVideoFrames))
                        }
                    }

                    drainVideoEncoder(eos = true)

                    // Copy encoded AAC samples into muxer
                    if (muxerStarted && aTrackMux >= 0) {
                        val aBuf = ByteBuffer.allocate(65536)
                        val aInfo = MediaCodec.BufferInfo()
                        while (true) {
                            val sz = aExtractor.readSampleData(aBuf, 0)
                            if (sz < 0) break
                            aInfo.offset = 0
                            aInfo.size = sz
                            aInfo.presentationTimeUs = aExtractor.sampleTime
                            aInfo.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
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

                if (!finalMp4.exists() || finalMp4.length() == 0L) {
                    throw IllegalStateException("تعذر تصدير فيديو Audiogram")
                }
                val savedUri = saveMp4(finalMp4, finalMp4.name, saveFolderUri)
                    ?: throw IllegalStateException("فشل حفظ ملف Audiogram MP4")
                onProgress(100)
                savedUri
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    private fun drawAudiogramFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        title: String,
        subtitle: String,
        style: AudiogramVisualStyle,
        accentColor: Int,
        bands: FloatArray,
        timeMs: Long,
        totalMs: Long,
        coverBitmap: Bitmap?,
        cairoTypeface: android.graphics.Typeface?,
        monoTypeface: android.graphics.Typeface?
    ) {
        // Luxury dark gradient background
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFF0A0E17.toInt(), 0xFF131B2E.toInt(), 0xFF090D14.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Ambient glow halo driven by bass bands
        val bassEnergy = ((bands[1] + bands[2] + bands[3]) / 3f).coerceIn(0f, 1f)
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = (35 + bassEnergy * 55).toInt()
        }
        canvas.drawCircle(w * 0.5f, h * 0.44f, w * (0.24f + bassEnergy * 0.08f), haloPaint)

        when (style) {
            AudiogramVisualStyle.BARS_SPECTRUM -> {
                val barCount = 32
                val marginX = w * 0.10f
                val availW = w - marginX * 2f
                val step = availW / barCount
                val barW = step * 0.62f
                val baseY = h * 0.68f
                val maxBarH = h * 0.34f
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                for (i in 0 until barCount) {
                    val mag = bands[i].coerceIn(0.05f, 1f)
                    val bh = mag * maxBarH
                    val left = marginX + i * step
                    canvas.drawRoundRect(
                        RectF(left, baseY - bh, left + barW, baseY),
                        barW * 0.45f, barW * 0.45f, barPaint
                    )
                }
            }
            AudiogramVisualStyle.CIRCULAR_PULSE -> {
                val cx = w * 0.5f
                val cy = h * 0.45f
                val baseR = min(w, h) * 0.19f
                val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    strokeWidth = (w * 0.011f).coerceAtLeast(4f)
                    strokeCap = Paint.Cap.ROUND
                }
                for (i in 0 until 32) {
                    val angle = (i.toDouble() / 32.0) * 2.0 * PI - PI * 0.5
                    val len = bands[i].coerceIn(0.06f, 1f) * min(w, h) * 0.15f
                    val x1 = cx + cos(angle).toFloat() * baseR
                    val y1 = cy + sin(angle).toFloat() * baseR
                    val x2 = cx + cos(angle).toFloat() * (baseR + len)
                    val y2 = cy + sin(angle).toFloat() * (baseR + len)
                    canvas.drawLine(x1, y1, x2, y2, spokePaint)
                }
            }
            AudiogramVisualStyle.WAVEFORM_RIBBON -> {
                val cy = h * 0.52f
                val path = Path()
                val marginX = w * 0.08f
                val spanW = w - marginX * 2f
                path.moveTo(marginX, cy)
                for (i in 0 until 32) {
                    val x = marginX + (i.toFloat() / 31f) * spanW
                    val sign = if (i % 2 == 0) -1f else 1f
                    val y = cy + sign * bands[i] * h * 0.18f
                    path.lineTo(x, y)
                }
                val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    setStyle(Paint.Style.STROKE)
                    strokeWidth = 6f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawPath(path, wavePaint)
            }
        }

        // Cover Art Thumbnail Circle / Card
        if (coverBitmap != null && !coverBitmap.isRecycled) {
            val cSize = min(w, h) * 0.20f
            val dst = RectF(w * 0.5f - cSize * 0.5f, h * 0.14f, w * 0.5f + cSize * 0.5f, h * 0.14f + cSize)
            canvas.drawBitmap(coverBitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        // Title & Subtitle
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.052f
            textAlign = Paint.Align.CENTER
            typeface = cairoTypeface ?: android.graphics.Typeface.DEFAULT_BOLD
        }
        canvas.drawText(title, w * 0.5f, h * 0.79f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB8C4D9.toInt()
            textSize = w * 0.032f
            textAlign = Paint.Align.CENTER
            typeface = cairoTypeface ?: android.graphics.Typeface.DEFAULT
        }
        canvas.drawText(subtitle, w * 0.5f, h * 0.85f, subPaint)

        // Progress Bar + Timer
        val progress = (timeMs.toFloat() / totalMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        val barLeft = w * 0.12f
        val barRight = w * 0.88f
        val barY = h * 0.91f
        val trackPaint = Paint().apply { color = 0x33FFFFFF }
        val fillPaint = Paint().apply { color = accentColor }
        canvas.drawRoundRect(RectF(barLeft, barY - 4f, barRight, barY + 4f), 4f, 4f, trackPaint)
        canvas.drawRoundRect(
            RectF(barLeft, barY - 4f, barLeft + (barRight - barLeft) * progress, barY + 4f),
            4f, 4f, fillPaint
        )

        val curSec = timeMs / 1000L
        val totSec = totalMs / 1000L
        val timerStr = String.format(Locale.US, "%02d:%02d / %02d:%02d", curSec / 60, curSec % 60, totSec / 60, totSec % 60)
        val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.025f
            textAlign = Paint.Align.CENTER
            typeface = monoTypeface ?: android.graphics.Typeface.MONOSPACE
        }
        canvas.drawText(timerStr, w * 0.5f, h * 0.96f, timerPaint)
    }

    private fun saveMp4(sourceFile: File, fileName: String, saveFolderUri: String): String? {
        if (saveFolderUri.isNotBlank()) {
            val saf = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val created = tree?.createFile("video/mp4", fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (saf != null) return saf
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Audiograms")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek/Audiograms"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }
}
