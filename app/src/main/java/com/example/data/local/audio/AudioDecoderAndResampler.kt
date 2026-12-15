package com.example.data.local.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.PcmAudioBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.min

internal class AudioDecoderAndResampler(private val context: Context) {

    suspend fun decodeUriToPcm(
        uriString: String,
        maxDurationMs: Long = 240_000L
    ): Result<PcmAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = MediaEdgeCaseGuards.validateReadableMediaUri(context, uriString).getOrThrow()
            val localPath = uri.path
            if (uri.scheme == "file" && localPath != null && localPath.endsWith(".wav", true)) {
                val f = File(localPath)
                if (f.exists()) return@runCatching AudioTagReadWriteEngine.readWavPcm16(f)
            }

            if (uri.scheme == "content") {
                val firstBytes = ByteArray(12)
                val readHeader = context.contentResolver.openInputStream(uri)?.use { it.read(firstBytes) } ?: 0
                if (readHeader == 12 &&
                    String(firstBytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(firstBytes, 8, 4, Charsets.US_ASCII) == "WAVE"
                ) {
                    val tmpWav = File(context.cacheDir, "dec_wav_${System.currentTimeMillis()}.wav")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmpWav.outputStream().use { out -> inp.copyTo(out) }
                        }
                        return@runCatching AudioTagReadWriteEngine.readWavPcm16(tmpWav)
                    } finally {
                        tmpWav.delete()
                    }
                }
            }

            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                var audioIdx = -1
                var audioFmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioIdx = i
                        audioFmt = fmt
                        break
                    }
                }
                if (audioIdx < 0 || audioFmt == null) {
                    throw IllegalStateException("الملف المختار لا يحتوي على مسار صوتي صالح")
                }

                extractor.selectTrack(audioIdx)
                val mime = audioFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val initialSr = MediaCodecCompatUtils.getIntOrDefault(audioFmt, MediaFormat.KEY_SAMPLE_RATE, 44100)
                var currentSr = initialSr
                var currentCh = MediaCodecCompatUtils.getIntOrDefault(audioFmt, MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 2)

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(audioFmt, null, null, 0)
                codec.start()

                val leftChunks = ArrayList<FloatArray>()
                val rightChunks = ArrayList<FloatArray>()
                var totalFrames = 0
                val maxFrames = ((maxDurationMs * initialSr) / 1000L).toInt().coerceAtLeast(initialSr * 10)
                val info = MediaCodec.BufferInfo()
                var inDone = false
                var outDone = false

                while (!outDone && totalFrames < maxFrames) {
                    if (!inDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)
                            if (buf != null) {
                                val readSize = extractor.readSampleData(buf, 0)
                                if (readSize < 0 || extractor.sampleTime > maxDurationMs * 1_000L) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, readSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val newFmt = codec.outputFormat
                        currentSr = MediaCodecCompatUtils.getIntOrDefault(newFmt, MediaFormat.KEY_SAMPLE_RATE, currentSr)
                        currentCh = MediaCodecCompatUtils.getIntOrDefault(newFmt, MediaFormat.KEY_CHANNEL_COUNT, currentCh).coerceIn(1, 8)
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val shorts = ShortArray(shortBuf.remaining())
                            shortBuf.get(shorts)
                            val ch = currentCh.coerceAtLeast(1)
                            val frames = shorts.size / ch
                            if (frames > 0) {
                                val cL = FloatArray(frames)
                                val cR = FloatArray(frames)
                                for (f in 0 until frames) {
                                    val base = f * ch
                                    cL[f] = shorts[base] / 32768f
                                    cR[f] = if (ch >= 2) shorts[base + 1] / 32768f else cL[f]
                                }
                                leftChunks += cL
                                rightChunks += cR
                                totalFrames += frames
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outDone = true
                        }
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                        break
                    }
                }

                if (totalFrames == 0) {
                    throw IllegalStateException("تعذر فك ترميز عينات الصوت من الملف")
                }

                val outL = FloatArray(totalFrames)
                val outR = FloatArray(totalFrames)
                var offset = 0
                for (i in leftChunks.indices) {
                    val l = leftChunks[i]
                    val r = rightChunks[i]
                    l.copyInto(outL, offset)
                    r.copyInto(outR, offset)
                    offset += l.size
                }
                PcmAudioBuffer(outL, outR, currentSr, min(2, currentCh))
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }.rethrowIfCancellation()
    }
}
