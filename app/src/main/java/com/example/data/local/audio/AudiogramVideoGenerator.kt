package com.example.data.local.audio

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.AudiogramVisualStyle
import com.example.data.model.PcmAudioBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.min

class AudiogramVideoGenerator(
    private val context: Context,
    private val codecEngine: AudioCodecAndTagEngine
) {

    /**
     * Generates an animated MP4 Audiogram video muxed with AAC audio.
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
                val clippedAudio = AudioDspProcessor.sliceBuffer(audioBuffer, 0L, maxDurMs)
                val encRes = codecEngine.encodeAndSaveAudio(
                    buffer = clippedAudio,
                    baseName = "audiogram_tmp_aac",
                    format = AudioExportFormat.M4A_AAC,
                    bitrateOption = AudioBitrateOption.KBPS_192,
                    sampleRateOption = AudioSampleRateOption.HZ_44100
                )
                context.contentResolver.openInputStream(Uri.parse(encRes.getOrThrow().uriString))?.use { inp ->
                    aacM4a.outputStream().use { out -> inp.copyTo(out) }
                }
                onProgress(15)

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
                            AudiogramFrameRenderer.drawFrame(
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

                if (!finalMp4.exists() || finalMp4.length() == 0L) {
                    throw IllegalStateException("تعذر تصدير فيديو Audiogram")
                }
                val savedUri = AudiogramFrameRenderer.saveMp4(context, finalMp4, finalMp4.name, saveFolderUri)
                    ?: throw IllegalStateException("فشل حفظ ملف Audiogram MP4")
                onProgress(100)
                savedUri
            } finally {
                workDir.deleteRecursively()
            }
        }.rethrowIfCancellation()
    }
}
