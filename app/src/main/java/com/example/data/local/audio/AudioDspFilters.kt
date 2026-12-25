package com.example.data.local.audio

import com.example.data.model.AcousticSpacePreset
import com.example.data.model.FiveBandEqConfig
import com.example.data.model.MonoFixMode
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.StereoProcessMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

internal object AudioDspFilters {

    fun applyMidSideStereo(buffer: PcmAudioBuffer, mode: StereoProcessMode): PcmAudioBuffer {
        if (mode == StereoProcessMode.OFF) return buffer
        val n = buffer.frameCount
        val outL = FloatArray(n)
        val outR = FloatArray(n)

        val bassFilter = designLowPass(buffer.sampleRate.toDouble(), cutoffHz = 140.0)
        val midRaw = FloatArray(n) { i -> 0.5f * (buffer.left[i] + buffer.right[i]) }
        val midBass = if (mode == StereoProcessMode.KARAOKE_VOCAL_REMOVE) {
            AudioFftAndAnalysisEngine.applyBiquadCopy(midRaw, n, bassFilter)
        } else null

        for (i in 0 until n) {
            val mid = midRaw[i]
            val side = 0.5f * (buffer.left[i] - buffer.right[i])
            when (mode) {
                StereoProcessMode.KARAOKE_VOCAL_REMOVE -> {
                    val bassKeep = midBass?.get(i) ?: 0f
                    val residual = (mid - bassKeep) * 0.12f + bassKeep + side * 1.15f
                    val rightRes = (mid - bassKeep) * 0.12f + bassKeep - side * 1.15f
                    outL[i] = residual.coerceIn(-1f, 1f)
                    outR[i] = rightRes.coerceIn(-1f, 1f)
                }
                StereoProcessMode.CENTER_VOCAL_BOOST -> {
                    val boostedMid = mid * 1.45f
                    val softenedSide = side * 0.55f
                    outL[i] = (boostedMid + softenedSide).coerceIn(-1f, 1f)
                    outR[i] = (boostedMid - softenedSide).coerceIn(-1f, 1f)
                }
                StereoProcessMode.OFF -> {
                    outL[i] = buffer.left[i]
                    outR[i] = buffer.right[i]
                }
            }
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, 2)
    }

    fun applyDualMonoFix(buffer: PcmAudioBuffer, mode: MonoFixMode): PcmAudioBuffer {
        if (mode == MonoFixMode.OFF || buffer.frameCount <= 0) return buffer
        val n = buffer.frameCount
        val resolvedMode = if (mode == MonoFixMode.AUTO_DETECT) {
            var sumL = 0.0
            var sumR = 0.0
            for (i in 0 until n) {
                sumL += buffer.left[i] * buffer.left[i]
                sumR += buffer.right[i] * buffer.right[i]
            }
            val rmsL = sqrt(sumL / n)
            val rmsR = sqrt(sumR / n)
            when {
                rmsL > rmsR * 8.0 && rmsL > 1e-4 -> MonoFixMode.LEFT_TO_DUAL_MONO
                rmsR > rmsL * 8.0 && rmsR > 1e-4 -> MonoFixMode.RIGHT_TO_DUAL_MONO
                else -> return buffer
            }
        } else mode

        return when (resolvedMode) {
            MonoFixMode.LEFT_TO_DUAL_MONO -> PcmAudioBuffer(buffer.left.copyOf(), buffer.left.copyOf(), buffer.sampleRate, 2)
            MonoFixMode.RIGHT_TO_DUAL_MONO -> PcmAudioBuffer(buffer.right.copyOf(), buffer.right.copyOf(), buffer.sampleRate, 2)
            else -> buffer
        }
    }

    fun applyFiveBandEq(buffer: PcmAudioBuffer, eq: FiveBandEqConfig): PcmAudioBuffer {
        if (!eq.enabled) return buffer
        val bands = listOf(
            60.0 to eq.band60HzDb.toDouble(),
            230.0 to eq.band230HzDb.toDouble(),
            910.0 to eq.band910HzDb.toDouble(),
            3600.0 to eq.band3600HzDb.toDouble(),
            12000.0 to eq.band12000HzDb.toDouble()
        )
        val out = buffer.copyBuffer()
        val fs = out.sampleRate.toDouble()
        for ((freq, gainDb) in bands) {
            if (abs(gainDb) < 0.1 || freq >= fs * 0.45) continue
            val c = designPeakingEq(fs, freq, q = 1.1, gainDb = gainDb)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.left, out.frameCount, c)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.right, out.frameCount, c)
        }
        return out
    }

    fun applyAcousticSpace(buffer: PcmAudioBuffer, preset: AcousticSpacePreset): PcmAudioBuffer {
        if (preset == AcousticSpacePreset.NONE || buffer.frameCount <= 0) return buffer
        val n = buffer.frameCount
        val sr = buffer.sampleRate

        if (preset == AcousticSpacePreset.VINTAGE_RADIO) {
            val hp = designHighPass(sr.toDouble(), 320.0)
            val lp = designLowPass(sr.toDouble(), 3300.0)
            val l = AudioFftAndAnalysisEngine.applyBiquadCopy(buffer.left, n, hp)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(l, n, lp)
            val r = AudioFftAndAnalysisEngine.applyBiquadCopy(buffer.right, n, hp)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(r, n, lp)
            for (i in 0 until n) {
                l[i] = tanh(l[i] * 1.45f)
                r[i] = tanh(r[i] * 1.45f)
            }
            return PcmAudioBuffer(l, r, sr, buffer.channels)
        }

        val (wetMix, tapsMs, decay) = when (preset) {
            AcousticSpacePreset.SMALL_ROOM -> Triple(0.22f, intArrayOf(17, 29, 43, 61), 0.35f)
            AcousticSpacePreset.STUDIO_BOOTH -> Triple(0.10f, intArrayOf(9, 15, 23), 0.20f)
            AcousticSpacePreset.CONCERT_HALL -> Triple(0.38f, intArrayOf(31, 53, 83, 127, 179), 0.56f)
            AcousticSpacePreset.MOSQUE_CATHEDRAL -> Triple(0.46f, intArrayOf(41, 79, 131, 197, 271), 0.65f)
            AcousticSpacePreset.CAR_CABIN -> Triple(0.16f, intArrayOf(6, 11, 18), 0.25f)
            AcousticSpacePreset.NONE, AcousticSpacePreset.VINTAGE_RADIO -> return buffer
        }

        val wetL = FloatArray(n)
        val wetR = FloatArray(n)
        tapsMs.forEachIndexed { idx, ms ->
            val delaySamples = (ms * sr) / 1000
            val tapGain = decay.pow(idx + 1) / tapsMs.size.toFloat() * 1.8f
            val delayR = delaySamples + ((idx + 1) * 7)
            for (i in 0 until n) {
                if (i >= delaySamples) wetL[i] += buffer.left[i - delaySamples] * tapGain
                if (i >= delayR) wetR[i] += buffer.right[i - delayR] * tapGain
            }
        }
        val fbDelay = (tapsMs.last() * sr) / 1000
        for (i in fbDelay until n) {
            wetL[i] += wetL[i - fbDelay] * (decay * 0.42f)
            wetR[i] += wetR[i - fbDelay] * (decay * 0.42f)
        }

        val outL = FloatArray(n) { i -> ((1f - wetMix * 0.35f) * buffer.left[i] + wetMix * wetL[i]).coerceIn(-1f, 1f) }
        val outR = FloatArray(n) { i -> ((1f - wetMix * 0.35f) * buffer.right[i] + wetMix * wetR[i]).coerceIn(-1f, 1f) }
        return PcmAudioBuffer(outL, outR, sr, 2)
    }

    fun applyVocalDoubler(buffer: PcmAudioBuffer, amount: Float = 0.5f): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0) return buffer
        val sr = buffer.sampleRate.toFloat()
        val mix = amount.coerceIn(0f, 1f) * 0.45f
        val baseL = 0.017f * sr
        val baseR = 0.027f * sr
        val depth = 0.0025f * sr
        val outL = FloatArray(n)
        val outR = FloatArray(n)

        for (i in 0 until n) {
            val lfo = sin(2.0 * PI * 1.4 * (i / sr)).toFloat()
            val dL = (baseL + lfo * depth).toInt().coerceAtLeast(1)
            val dR = (baseR - lfo * depth).toInt().coerceAtLeast(1)
            val delayedL = if (i >= dL) buffer.right[i - dL] else 0f
            val delayedR = if (i >= dR) buffer.left[i - dR] else 0f
            outL[i] = (buffer.left[i] + delayedL * mix).coerceIn(-1f, 1f)
            outR[i] = (buffer.right[i] + delayedR * mix).coerceIn(-1f, 1f)
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, 2)
    }

    fun applySpatial8d(buffer: PcmAudioBuffer, rateHz: Float = 0.18f, width: Float = 1.35f): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0) return buffer
        val sr = buffer.sampleRate.toFloat()
        val outL = FloatArray(n)
        val outR = FloatArray(n)
        val haas = (0.006f * sr).toInt().coerceAtLeast(1)

        for (i in 0 until n) {
            val mid = 0.5f * (buffer.left[i] + buffer.right[i])
            val side = 0.5f * (buffer.left[i] - buffer.right[i]) * width
            val wideL = mid + side
            val wideR = mid - side

            val phase = 2.0 * PI * rateHz * (i / sr)
            val pan = (0.5 + 0.44 * sin(phase)).toFloat().coerceIn(0.05f, 0.95f)
            val gL = cos(pan * PI * 0.5).toFloat() * 1.25f
            val gR = sin(pan * PI * 0.5).toFloat() * 1.25f

            val hL = if (i >= haas && pan > 0.5f) buffer.left[i - haas] * 0.15f else 0f
            val hR = if (i >= haas && pan <= 0.5f) buffer.right[i - haas] * 0.15f else 0f
            outL[i] = (wideL * gL + hL).coerceIn(-1f, 1f)
            outR[i] = (wideR * gR + hR).coerceIn(-1f, 1f)
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, 2)
    }

    fun applyCompressorAndLimiter(
        buffer: PcmAudioBuffer,
        compressorEnabled: Boolean = true,
        thresholdDb: Float = -18f,
        ratio: Float = 3.5f,
        limiterCeilingDb: Float = -1.0f
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0) return buffer
        val sr = buffer.sampleRate.toFloat()
        val outL = buffer.left.copyOf()
        val outR = buffer.right.copyOf()

        if (compressorEnabled) {
            val attack = 1f - exp(-1f / (0.008f * sr))
            val release = 1f - exp(-1f / (0.120f * sr))
            val threshLin = 10f.pow(thresholdDb / 20f)
            val makeup = 10f.pow(((-thresholdDb) * (1f - 1f / ratio.coerceAtLeast(1f)) * 0.45f) / 20f)
            var env = 0f

            for (i in 0 until n) {
                val detector = max(abs(outL[i]), abs(outR[i]))
                env = if (detector > env) env + attack * (detector - env) else env + release * (detector - env)
                val gain = if (env > threshLin) {
                    val envDb = 20f * log10(env)
                    val targetDb = thresholdDb + (envDb - thresholdDb) / ratio.coerceAtLeast(1.0f)
                    10f.pow((targetDb - envDb) / 20f)
                } else 1f
                val totalGain = gain * makeup
                outL[i] *= totalGain
                outR[i] *= totalGain
            }
        }

        val ceilingLin = 10f.pow(limiterCeilingDb.coerceAtMost(-0.1f) / 20f)
        val limRelease = 1f - exp(-1f / (0.05f * sr))
        var limGain = 1f
        for (i in 0 until n) {
            val peak = max(abs(outL[i]), abs(outR[i]))
            val neededGain = if (peak > ceilingLin) ceilingLin / peak else 1f
            limGain = if (neededGain < limGain) neededGain else limGain + limRelease * (neededGain - limGain)
            outL[i] = (outL[i] * limGain).coerceIn(-ceilingLin, ceilingLin)
            outR[i] = (outR[i] * limGain).coerceIn(-ceilingLin, ceilingLin)
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, buffer.channels)
    }

    fun normalizeLoudnessLufs(
        buffer: PcmAudioBuffer,
        targetLufs: Float,
        limiterCeilingDb: Float = -1.0f
    ): PcmAudioBuffer {
        if (buffer.frameCount <= 0) return buffer
        val measured = AudioFftAndAnalysisEngine.measureKWeightedLufs(buffer)
        if (measured <= -65f) return buffer
        val diffDb = (targetLufs - measured).coerceIn(-24f, 24f)
        val gainLin = 10f.pow(diffDb / 20f)
        val out = buffer.copyBuffer()
        for (i in 0 until out.frameCount) {
            out.left[i] *= gainLin
            out.right[i] *= gainLin
        }
        return applyCompressorAndLimiter(out, compressorEnabled = false, limiterCeilingDb = limiterCeilingDb)
    }

    fun mixWithAutoDucking(
        voice: PcmAudioBuffer,
        background: PcmAudioBuffer,
        duckAmountDb: Float = -14f,
        voiceVolume: Float = 1.0f,
        bgBaseVolume: Float = 0.65f
    ): PcmAudioBuffer {
        val sr = voice.sampleRate
        val alignedBg = if (background.sampleRate != sr) AudioDspTimePitchAndLufs.resampleBuffer(background, sr) else background
        val targetDurationMs = max(voice.durationMs, alignedBg.durationMs).coerceAtLeast(500L)
        val totalFrames = ((targetDurationMs * sr) / 1000L).toInt().coerceAtLeast(1)

        val bgFull = if (alignedBg.frameCount < totalFrames && alignedBg.frameCount > 32) {
            AudioDspTimePitchAndLufs.extendSeamlessLoop(alignedBg, targetDurationMs, crossfadeMs = 350)
        } else alignedBg

        val outL = FloatArray(totalFrames)
        val outR = FloatArray(totalFrames)
        val attack = 1f - exp(-1f / (0.015f * sr))
        val release = 1f - exp(-1f / (0.280f * sr))
        val voiceThresh = 10f.pow(-32f / 20f)
        val minDuckLin = 10f.pow(duckAmountDb.coerceIn(-30f, -2f) / 20f)

        var voiceEnv = 0f
        var duckGain = 1f

        for (i in 0 until totalFrames) {
            val vL = if (i < voice.frameCount) voice.left[i] * voiceVolume else 0f
            val vR = if (i < voice.frameCount) voice.right[i] * voiceVolume else 0f
            val vAbs = max(abs(vL), abs(vR))
            voiceEnv = if (vAbs > voiceEnv) voiceEnv + attack * (vAbs - voiceEnv) else voiceEnv + release * (vAbs - voiceEnv)

            val targetDuck = if (voiceEnv > voiceThresh) minDuckLin else 1.0f
            duckGain = if (targetDuck < duckGain) duckGain + attack * (targetDuck - duckGain) else duckGain + release * (targetDuck - duckGain)

            val bL = if (i < bgFull.frameCount) bgFull.left[i] * bgBaseVolume * duckGain else 0f
            val bR = if (i < bgFull.frameCount) bgFull.right[i] * bgBaseVolume * duckGain else 0f

            outL[i] = (vL + bL).coerceIn(-1f, 1f)
            outR[i] = (vR + bR).coerceIn(-1f, 1f)
        }
        return applyCompressorAndLimiter(PcmAudioBuffer(outL, outR, sr, 2), compressorEnabled = false, limiterCeilingDb = -0.8f)
    }

    fun applyFadeInOut(buffer: PcmAudioBuffer, fadeInMs: Int, fadeOutMs: Int): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0) return buffer
        val out = buffer.copyBuffer()
        val inFrames = ((fadeInMs.coerceAtLeast(0) * buffer.sampleRate) / 1000L).toInt().coerceAtMost(n / 2)
        val outFrames = ((fadeOutMs.coerceAtLeast(0) * buffer.sampleRate) / 1000L).toInt().coerceAtMost(n / 2)

        for (i in 0 until inFrames) {
            val g = sin((i.toFloat() / max(1, inFrames)) * PI * 0.5).toFloat()
            out.left[i] *= g
            out.right[i] *= g
        }
        for (k in 0 until outFrames) {
            val idx = n - 1 - k
            val g = sin((k.toFloat() / max(1, outFrames)) * PI * 0.5).toFloat()
            out.left[idx] *= g
            out.right[idx] *= g
        }
        return out
    }

    fun designNotch(fs: Double, f0: Double, q: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * f0 / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = 1.0 / a0, b1 = (-2.0 * cosW0) / a0, b2 = 1.0 / a0,
            a1 = (-2.0 * cosW0) / a0, a2 = (1.0 - alpha) / a0
        )
    }

    fun designBandpass(fs: Double, centerHz: Double, q: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * centerHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = alpha / a0, b1 = 0.0, b2 = -alpha / a0,
            a1 = (-2.0 * cosW0) / a0, a2 = (1.0 - alpha) / a0
        )
    }

    fun designLowPass(fs: Double, cutoffHz: Double, q: Double = 0.7071): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * cutoffHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val oneMinusCos = 1.0 - cosW0
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (oneMinusCos * 0.5) / a0, b1 = oneMinusCos / a0, b2 = (oneMinusCos * 0.5) / a0,
            a1 = (-2.0 * cosW0) / a0, a2 = (1.0 - alpha) / a0
        )
    }

    fun designHighPass(fs: Double, cutoffHz: Double, q: Double = 0.7071): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * cutoffHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val onePlusCos = 1.0 + cosW0
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (onePlusCos * 0.5) / a0, b1 = (-onePlusCos) / a0, b2 = (onePlusCos * 0.5) / a0,
            a1 = (-2.0 * cosW0) / a0, a2 = (1.0 - alpha) / a0
        )
    }

    fun designPeakingEq(fs: Double, f0: Double, q: Double, gainDb: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha / a
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (1.0 + alpha * a) / a0, b1 = (-2.0 * cosW0) / a0, b2 = (1.0 - alpha * a) / a0,
            a1 = (-2.0 * cosW0) / a0, a2 = (1.0 - alpha / a) / a0
        )
    }
}
