package com.example.data.editor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

data class AudioSyncResult(
    val offsetMs: Long, // Positive means target starts later than reference; negative means target needs to start earlier / trim slack
    val confidence: Float // 0..1 normalized Pearson correlation peak
)

object AudioSyncEngine {

    private const val BIN_MS = 10L
    private const val MAX_ANALYZE_DURATION_MS = 45_000L

    /**
     * Extracts 10ms RMS energy envelope from an audio or video URI, then computes
     * Cross-Correlation lag between reference video/clip and external mic or second camera.
     */
    suspend fun syncAudioTracks(
        context: Context,
        referenceUri: String,
        targetUri: String,
        referenceTrimStartMs: Long = 0L,
        maxLagMs: Long = 20_000L
    ): AudioSyncResult? = withContext(Dispatchers.IO) {
        val refEnv = extractRmsEnvelope(context, Uri.parse(referenceUri), referenceTrimStartMs)
            ?: return@withContext null
        val targetEnv = extractRmsEnvelope(context, Uri.parse(targetUri), 0L)
            ?: return@withContext null
        if (refEnv.size < 10 || targetEnv.size < 10) return@withContext null
        computeBestLagMs(refEnv, targetEnv, BIN_MS, maxLagMs)
    }

    /**
     * Pure DSP Cross-Correlation over PCM RMS envelopes:
     * Tests candidate shifts in [-maxShiftBins .. +maxShiftBins] and maximizes normalized correlation.
     */
    fun computeBestLagMs(
        refEnvelope: FloatArray,
        targetEnvelope: FloatArray,
        binMs: Long = BIN_MS,
        maxShiftMs: Long = 20_000L
    ): AudioSyncResult {
        if (refEnvelope.isEmpty() || targetEnvelope.isEmpty()) {
            return AudioSyncResult(0L, 0f)
        }
        val maxLagBins = (maxShiftMs / binMs).toInt().coerceIn(1, 3_000)
        val minOverlapBins = min(20, min(refEnvelope.size, targetEnvelope.size) / 2).coerceAtLeast(4)

        var bestLag = 0
        var bestCorr = -1f

        for (lag in -maxLagBins..maxLagBins) {
            // lag > 0 means target starts at refIndex = lag (i.e. target delayed by +lag*binMs relative to reference)
            val startRef = maxOf(0, lag)
            val startTgt = maxOf(0, -lag)
            val overlap = min(refEnvelope.size - startRef, targetEnvelope.size - startTgt)
            if (overlap < minOverlapBins) continue

            var sumR = 0.0
            var sumT = 0.0
            for (k in 0 until overlap) {
                sumR += refEnvelope[startRef + k]
                sumT += targetEnvelope[startTgt + k]
            }
            val meanR = sumR / overlap
            val meanT = sumT / overlap

            var num = 0.0
            var denR = 0.0
            var denT = 0.0
            for (k in 0 until overlap) {
                val dr = refEnvelope[startRef + k] - meanR
                val dt = targetEnvelope[startTgt + k] - meanT
                num += dr * dt
                denR += dr * dr
                denT += dt * dt
            }
            val denom = sqrt(denR * denT)
            val corr = if (denom > 1e-9) (num / denom).toFloat() else 0f
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }

        return if (bestCorr <= 1e-4f) {
            AudioSyncResult(offsetMs = 0L, confidence = 0f)
        } else {
            AudioSyncResult(
                offsetMs = bestLag * binMs,
                confidence = bestCorr.coerceIn(0f, 1f)
            )
        }
    }

    private fun extractRmsEnvelope(
        context: Context,
        uri: Uri,
        startOffsetMs: Long
    ): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val bins = ArrayList<Float>(1024)

        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return null

            extractor.selectTrack(audioTrackIndex)
            if (startOffsetMs > 0L) {
                extractor.seekTo(startOffsetMs * 1_000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val sampleRate = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(audioFormat, MediaFormat.KEY_SAMPLE_RATE, 44100)
            val channelCount = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(audioFormat, MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
            val samplesPerBin = ((sampleRate * BIN_MS) / 1000L).toInt().coerceAtLeast(64)
            val maxBins = (MAX_ANALYZE_DURATION_MS / BIN_MS).toInt()

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var binEnergySum = 0.0
            var binSampleCounter = 0

            while (!outputDone && bins.size < maxBins) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)
                        if (buf != null) {
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0 || extractor.sampleTime > (startOffsetMs + MAX_ANALYZE_DURATION_MS) * 1_000L) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        var i = 0
                        while (i + channelCount <= totalShorts && bins.size < maxBins) {
                            var mono = 0.0
                            for (c in 0 until channelCount) {
                                mono += abs(shortBuf.get(i + c).toDouble()) / 32768.0
                            }
                            mono /= channelCount
                            binEnergySum += mono * mono
                            binSampleCounter++
                            if (binSampleCounter >= samplesPerBin) {
                                bins.add(sqrt(binEnergySum / binSampleCounter).toFloat())
                                binEnergySum = 0.0
                                binSampleCounter = 0
                            }
                            i += channelCount
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    break
                }
            }
            if (binSampleCounter > 0 && bins.size < maxBins) {
                bins.add(sqrt(binEnergySum / binSampleCounter).toFloat())
            }
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }

        return if (bins.isEmpty()) null else bins.toFloatArray()
    }
}
