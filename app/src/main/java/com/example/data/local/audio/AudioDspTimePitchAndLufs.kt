package com.example.data.local.audio

import com.example.data.model.PcmAudioBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal object AudioDspTimePitchAndLufs {

    fun resampleBuffer(buffer: PcmAudioBuffer, targetSampleRate: Int): PcmAudioBuffer {
        if (buffer.sampleRate == targetSampleRate || buffer.frameCount <= 1) return buffer
        val ratio = buffer.sampleRate.toDouble() / targetSampleRate.toDouble()
        val outLen = ((buffer.frameCount / ratio).roundToInt()).coerceAtLeast(1)
        val outL = FloatArray(outLen)
        val outR = FloatArray(outLen)
        val maxIdx = buffer.frameCount - 1
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, maxIdx)
            val idx1 = min(maxIdx, idx0 + 1)
            val frac = (srcPos - idx0).toFloat()
            outL[i] = buffer.left[idx0] + (buffer.left[idx1] - buffer.left[idx0]) * frac
            outR[i] = buffer.right[idx0] + (buffer.right[idx1] - buffer.right[idx0]) * frac
        }
        return PcmAudioBuffer(outL, outR, targetSampleRate, buffer.channels)
    }

    fun sliceBuffer(buffer: PcmAudioBuffer, startMs: Long, endMs: Long): PcmAudioBuffer {
        val sr = buffer.sampleRate.coerceAtLeast(1)
        val startFrame = ((startMs.coerceAtLeast(0L) * sr) / 1000L).toInt().coerceIn(0, max(0, buffer.frameCount - 1))
        val endFrame = ((endMs.coerceAtLeast(startMs + 50L) * sr) / 1000L).toInt().coerceIn(startFrame + 1, buffer.frameCount)
        return PcmAudioBuffer(
            left = buffer.left.copyOfRange(startFrame, endFrame),
            right = buffer.right.copyOfRange(startFrame, endFrame),
            sampleRate = sr,
            channels = buffer.channels
        )
    }

    fun applyAutoCrossfadeJoin(
        clips: List<PcmAudioBuffer>,
        crossfadeMs: Int = 200
    ): PcmAudioBuffer {
        if (clips.isEmpty()) return PcmAudioBuffer(FloatArray(0), FloatArray(0), 44100, 2)
        val baseRate = clips.first().sampleRate
        val aligned = clips.map { if (it.sampleRate != baseRate) resampleBuffer(it, baseRate) else it }
        if (aligned.size == 1) return aligned.first().copyBuffer()

        val fadeFramesTarget = ((crossfadeMs.coerceIn(0, 5_000) * baseRate) / 1000L).toInt()
        var accL = aligned[0].left.copyOf()
        var accR = aligned[0].right.copyOf()

        for (idx in 1 until aligned.size) {
            val next = aligned[idx]
            val fadeFrames = minOf(fadeFramesTarget, accL.size / 3, next.frameCount / 3).coerceAtLeast(0)
            val newLen = accL.size + next.frameCount - fadeFrames
            val outL = FloatArray(newLen)
            val outR = FloatArray(newLen)

            val nonOverlapPrefix = accL.size - fadeFrames
            accL.copyInto(outL, 0, 0, nonOverlapPrefix)
            accR.copyInto(outR, 0, 0, nonOverlapPrefix)

            for (k in 0 until fadeFrames) {
                val t = if (fadeFrames <= 1) 0.5f else k.toFloat() / (fadeFrames - 1).toFloat()
                val gOut = cos(t * PI * 0.5).toFloat()
                val gIn = sin(t * PI * 0.5).toFloat()
                outL[nonOverlapPrefix + k] = accL[nonOverlapPrefix + k] * gOut + next.left[k] * gIn
                outR[nonOverlapPrefix + k] = accR[nonOverlapPrefix + k] * gOut + next.right[k] * gIn
            }

            next.left.copyInto(outL, nonOverlapPrefix + fadeFrames, fadeFrames, next.frameCount)
            next.right.copyInto(outR, nonOverlapPrefix + fadeFrames, fadeFrames, next.frameCount)
            accL = outL
            accR = outR
        }

        return PcmAudioBuffer(accL, accR, baseRate, 2)
    }

    fun extendSeamlessLoop(
        source: PcmAudioBuffer,
        targetDurationMs: Long,
        crossfadeMs: Int = 450
    ): PcmAudioBuffer {
        if (source.frameCount <= 16) return source
        val targetFrames = ((targetDurationMs.coerceAtLeast(source.durationMs) * source.sampleRate) / 1000L).toInt()
        if (targetFrames <= source.frameCount) {
            return PcmAudioBuffer(
                left = source.left.copyOfRange(0, targetFrames),
                right = source.right.copyOfRange(0, targetFrames),
                sampleRate = source.sampleRate,
                channels = source.channels
            )
        }
        val repeats = ((targetFrames.toFloat() / (source.frameCount * 0.8f)).toInt() + 2).coerceIn(2, 64)
        val joined = applyAutoCrossfadeJoin(List(repeats) { source }, crossfadeMs = crossfadeMs)
        val clampedLen = min(targetFrames, joined.frameCount)
        val res = PcmAudioBuffer(
            left = joined.left.copyOfRange(0, clampedLen),
            right = joined.right.copyOfRange(0, clampedLen),
            sampleRate = joined.sampleRate,
            channels = joined.channels
        )
        return AudioDspFilters.applyFadeInOut(res, fadeInMs = 30, fadeOutMs = 250)
    }

    fun applyWsolaTimeStretch(
        buffer: PcmAudioBuffer,
        speedRatio: Float
    ): PcmAudioBuffer {
        val ratio = speedRatio.coerceIn(0.5f, 2.0f)
        if (abs(ratio - 1.0f) < 0.015f || buffer.frameCount < 1024) return buffer
        val n = buffer.frameCount
        val sr = buffer.sampleRate
        val winSize = (sr * 0.024).toInt().coerceIn(256, 2048)
        val synHop = winSize / 2
        val anaHop = (synHop * ratio).roundToInt().coerceAtLeast(32)
        val searchRadius = (winSize / 3).coerceIn(32, 320)
        val win = AudioFftAndAnalysisEngine.hannWindow(winSize)

        val estOutLen = ((n / ratio).toInt() + winSize * 2).coerceAtLeast(winSize)
        val outL = FloatArray(estOutLen)
        val outR = FloatArray(estOutLen)
        val norm = FloatArray(estOutLen)

        val firstCopy = min(winSize, n)
        for (i in 0 until firstCopy) {
            outL[i] += buffer.left[i] * win[i]
            outR[i] += buffer.right[i] * win[i]
            norm[i] += win[i]
        }

        var outPos = synHop
        var idealAnaPos = anaHop

        while (idealAnaPos + winSize < n && outPos + winSize < estOutLen) {
            val minOff = max(0, idealAnaPos - searchRadius)
            val maxOff = min(n - winSize, idealAnaPos + searchRadius)
            var bestOff = idealAnaPos.coerceIn(minOff, maxOff)
            var bestScore = -1e18

            for (cand in minOff..maxOff) {
                var dot = 0.0
                var eA = 0.0
                var eB = 0.0
                var k = 0
                while (k < synHop) {
                    val refSample = outL[outPos + k]
                    val candSample = buffer.left[cand + k]
                    dot += refSample * candSample
                    eA += refSample * refSample
                    eB += candSample * candSample
                    k += 2
                }
                val denom = sqrt(eA * eB) + 1e-6
                val score = dot / denom
                if (score > bestScore) {
                    bestScore = score
                    bestOff = cand
                }
            }

            for (i in 0 until winSize) {
                outL[outPos + i] += buffer.left[bestOff + i] * win[i]
                outR[outPos + i] += buffer.right[bestOff + i] * win[i]
                norm[outPos + i] += win[i]
            }

            outPos += synHop
            idealAnaPos += anaHop
        }

        val finalLen = outPos.coerceIn(1, estOutLen)
        val finalL = FloatArray(finalLen)
        val finalR = FloatArray(finalLen)
        for (i in 0 until finalLen) {
            val w = norm[i]
            if (w > 1e-4f) {
                finalL[i] = (outL[i] / w).coerceIn(-1.5f, 1.5f)
                finalR[i] = (outR[i] / w).coerceIn(-1.5f, 1.5f)
            }
        }
        return PcmAudioBuffer(finalL, finalR, sr, buffer.channels)
    }

    fun applyPitchShift(
        buffer: PcmAudioBuffer,
        semitones: Float
    ): PcmAudioBuffer {
        val clamped = semitones.coerceIn(-12f, 12f)
        if (abs(clamped) < 0.08f || buffer.frameCount < 512) return buffer
        val pitchFactor = 2.0.pow(clamped / 12.0).toFloat()
        val stretched = applyWsolaTimeStretch(buffer, 1.0f / pitchFactor)
        val targetLen = buffer.frameCount
        val outL = FloatArray(targetLen)
        val outR = FloatArray(targetLen)
        val step = (stretched.frameCount - 1).toFloat() / max(1, targetLen - 1).toFloat()
        for (i in 0 until targetLen) {
            val pos = i * step
            val idx0 = floor(pos).toInt().coerceIn(0, stretched.frameCount - 1)
            val idx1 = min(stretched.frameCount - 1, idx0 + 1)
            val frac = pos - idx0
            outL[i] = stretched.left[idx0] + (stretched.left[idx1] - stretched.left[idx0]) * frac
            outR[i] = stretched.right[idx0] + (stretched.right[idx1] - stretched.right[idx0]) * frac
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, buffer.channels)
    }
}
