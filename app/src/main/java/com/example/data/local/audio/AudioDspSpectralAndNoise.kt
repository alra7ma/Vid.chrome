package com.example.data.local.audio

import com.example.data.model.HumNotchMode
import com.example.data.model.PcmAudioBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

internal object AudioDspSpectralAndNoise {

    fun removeSilence(
        buffer: PcmAudioBuffer,
        thresholdDb: Float = -42f,
        minSilenceMs: Int = 320
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= buffer.sampleRate / 10) return buffer
        val sr = buffer.sampleRate
        val frameSize = (sr / 50).coerceAtLeast(64)
        val threshLin = 10f.pow(thresholdDb / 20f)
        val numFrames = (n + frameSize - 1) / frameSize
        val isActive = BooleanArray(numFrames)

        for (f in 0 until numFrames) {
            val from = f * frameSize
            val to = min(n, from + frameSize)
            var sq = 0.0
            for (i in from until to) {
                val m = 0.5f * (buffer.left[i] + buffer.right[i])
                sq += m * m
            }
            val rms = sqrt(sq / (to - from).coerceAtLeast(1)).toFloat()
            isActive[f] = rms >= threshLin
        }

        val minSilFrames = (minSilenceMs / 20).coerceAtLeast(2)
        var i = 0
        while (i < numFrames) {
            if (!isActive[i]) {
                val start = i
                while (i < numFrames && !isActive[i]) i++
                val gapLen = i - start
                if (gapLen < minSilFrames) {
                    for (k in start until i) isActive[k] = true
                }
            } else {
                i++
            }
        }

        val keep = isActive.copyOf()
        for (f in 0 until numFrames) {
            if (isActive[f]) {
                if (f > 0) keep[f - 1] = true
                if (f + 1 < numFrames) keep[f + 1] = true
            }
        }

        val keptIndices = ArrayList<IntRange>()
        var f = 0
        while (f < numFrames) {
            if (keep[f]) {
                val sSample = f * frameSize
                while (f < numFrames && keep[f]) f++
                val eSample = min(n, f * frameSize)
                keptIndices += (sSample until eSample)
            } else {
                f++
            }
        }
        if (keptIndices.isEmpty()) return buffer

        val chunks = keptIndices.map { range ->
            PcmAudioBuffer(
                left = buffer.left.copyOfRange(range.first, range.last + 1),
                right = buffer.right.copyOfRange(range.first, range.last + 1),
                sampleRate = sr,
                channels = buffer.channels
            )
        }
        return AudioDspTimePitchAndLufs.applyAutoCrossfadeJoin(chunks, crossfadeMs = 10)
    }

    fun applySpectralNoiseSubtraction(
        buffer: PcmAudioBuffer,
        strength: Float = 0.55f
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n < 1024) return buffer
        val fftSize = 1024
        val hop = fftSize / 2
        val win = AudioFftAndAnalysisEngine.hannWindow(fftSize)
        val alpha = 1.0f + strength.coerceIn(0f, 1f) * 2.2f
        val spectralFloor = 0.08f

        fun cleanChannel(channel: FloatArray): FloatArray {
            val frameCount = max(1, (n - fftSize) / hop + 1)
            val energies = DoubleArray(frameCount)
            val re = FloatArray(fftSize)
            val im = FloatArray(fftSize)

            for (f in 0 until frameCount) {
                val offset = f * hop
                var e = 0.0
                for (i in 0 until fftSize) {
                    val s = if (offset + i < n) channel[offset + i] else 0f
                    e += s * s
                }
                energies[f] = e
            }
            val sortedIdx = energies.indices.sortedBy { energies[it] }
            val noiseFrames = max(1, (frameCount * 0.15f).toInt()).coerceAtMost(24)
            val noiseMag = FloatArray(fftSize / 2 + 1)

            for (kIdx in 0 until noiseFrames) {
                val offset = sortedIdx[kIdx] * hop
                for (i in 0 until fftSize) {
                    re[i] = (if (offset + i < n) channel[offset + i] else 0f) * win[i]
                    im[i] = 0f
                }
                AudioFftAndAnalysisEngine.fft(re, im, inverse = false)
                for (b in 0..fftSize / 2) {
                    noiseMag[b] += sqrt(re[b] * re[b] + im[b] * im[b]) / noiseFrames.toFloat()
                }
            }

            val out = FloatArray(n)
            val winSum = FloatArray(n)
            var pos = 0
            while (pos < n) {
                for (i in 0 until fftSize) {
                    re[i] = (if (pos + i < n) channel[pos + i] else 0f) * win[i]
                    im[i] = 0f
                }
                AudioFftAndAnalysisEngine.fft(re, im, inverse = false)

                for (b in 0..fftSize / 2) {
                    val mag = sqrt(re[b] * re[b] + im[b] * im[b])
                    if (mag > 1e-7f) {
                        val cleanMag = max(mag - alpha * noiseMag[b], spectralFloor * mag)
                        val gain = cleanMag / mag
                        re[b] *= gain
                        im[b] *= gain
                        if (b in 1 until fftSize / 2) {
                            val mirror = fftSize - b
                            re[mirror] *= gain
                            im[mirror] *= gain
                        }
                    }
                }
                AudioFftAndAnalysisEngine.fft(re, im, inverse = true)
                for (i in 0 until fftSize) {
                    if (pos + i < n) {
                        out[pos + i] += re[i] * win[i]
                        winSum[pos + i] += win[i] * win[i]
                    }
                }
                pos += hop
            }
            for (i in 0 until n) {
                if (winSum[i] > 1e-4f) out[i] /= winSum[i]
            }
            return out
        }

        val outL = cleanChannel(buffer.left)
        val outR = if (buffer.channels >= 2) cleanChannel(buffer.right) else outL.copyOf()
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, buffer.channels)
    }

    fun applyIirHumNotch(
        buffer: PcmAudioBuffer,
        mode: HumNotchMode
    ): PcmAudioBuffer {
        if (mode == HumNotchMode.OFF) return buffer
        val freqs = when (mode) {
            HumNotchMode.HZ_50 -> listOf(50.0, 100.0)
            HumNotchMode.HZ_60 -> listOf(60.0, 120.0)
            HumNotchMode.BOTH_50_60 -> listOf(50.0, 60.0, 100.0, 120.0)
            HumNotchMode.OFF -> emptyList()
        }
        val out = buffer.copyBuffer()
        val fs = out.sampleRate.toDouble()
        for (f0 in freqs) {
            if (f0 >= fs * 0.45) continue
            val c = AudioDspFilters.designNotch(fs, f0, q = 16.0)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.left, out.frameCount, c)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.right, out.frameCount, c)
        }
        return out
    }

    fun applyDeEsser(
        buffer: PcmAudioBuffer,
        strength: Float = 0.55f
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0 || buffer.sampleRate < 18_000) return buffer
        val fs = buffer.sampleRate.toDouble()
        val bp = AudioDspFilters.designBandpass(fs, centerHz = 6500.0, q = 2.2)

        fun deEssChannel(src: FloatArray): FloatArray {
            val sibilance = AudioFftAndAnalysisEngine.applyBiquadCopy(src, n, bp)
            val out = FloatArray(n)
            var env = 0f
            val attack = 1f - exp(-1f / (0.002f * buffer.sampleRate))
            val release = 1f - exp(-1f / (0.045f * buffer.sampleRate))
            val thresh = 10f.pow((-28f + (1f - strength) * 14f) / 20f)
            val maxReduce = 0.75f * strength.coerceIn(0f, 1f)

            for (i in 0 until n) {
                val absSib = abs(sibilance[i])
                env = if (absSib > env) env + attack * (absSib - env) else env + release * (absSib - env)
                val reduction = if (env > thresh) {
                    val over = (env - thresh) / env.coerceAtLeast(1e-5f)
                    (over * maxReduce).coerceIn(0f, 0.85f)
                } else 0f
                out[i] = src[i] - sibilance[i] * reduction
            }
            return out
        }

        val outL = deEssChannel(buffer.left)
        val outR = if (buffer.channels >= 2) deEssChannel(buffer.right) else outL.copyOf()
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, buffer.channels)
    }

    fun applyDeClickDePop(
        buffer: PcmAudioBuffer,
        strength: Float = 0.5f
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n < 32) return buffer
        val factor = 5.5f - strength.coerceIn(0f, 1f) * 2.5f

        fun repairChannel(src: FloatArray): FloatArray {
            val out = src.copyOf()
            val window = 16
            var i = window + 1
            while (i < n - window - 3) {
                var diffSum = 0f
                for (k in -window..-2) {
                    diffSum += abs(out[i + k] - out[i + k - 1])
                }
                val localAvgDiff = (diffSum / (window - 1)).coerceAtLeast(0.001f)
                val d = abs(out[i] - out[i - 1])
                if (d > localAvgDiff * factor && abs(out[i]) > 0.05f) {
                    val anchorStart = out[i - 1]
                    val anchorEnd = out[i + 2]
                    out[i] = anchorStart + (anchorEnd - anchorStart) * 0.33f
                    out[i + 1] = anchorStart + (anchorEnd - anchorStart) * 0.67f
                    i += 2
                } else {
                    i++
                }
            }
            return out
        }

        return PcmAudioBuffer(
            left = repairChannel(buffer.left),
            right = if (buffer.channels >= 2) repairChannel(buffer.right) else repairChannel(buffer.left),
            sampleRate = buffer.sampleRate,
            channels = buffer.channels
        )
    }
}
