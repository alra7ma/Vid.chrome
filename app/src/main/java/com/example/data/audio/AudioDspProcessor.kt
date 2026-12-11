package com.example.data.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object AudioDspProcessor {

    /**
     * Executes full non-destructive DSP processing chain in studio-correct order:
     * 1. Mono -> Dual-Mono Fix
     * 2. De-Click / De-Pop
     * 3. IIR 50Hz / 60Hz Hum Notch
     * 4. Spectral Noise Subtraction (STFT FFT)
     * 5. Auto Silence Remover (PCM Jump-Cut)
     * 6. WSOLA Time-Stretch & Independent Pitch Shifter
     * 7. Mid-Side Stereo (Karaoke / Center Vocal Boost)
     * 8. 5-Band Biquad EQ
     * 9. De-Esser (5kHz-8kHz)
     * 10. Acoustic Space / Vocal Doubler / Spatial 8D
     * 11. Gain, Compressor & Brickwall Limiter
     * 12. K-Weighted LUFS Loudness Normalization
     * 13. Fade In / Fade Out
     */
    fun processChain(
        input: PcmAudioBuffer,
        config: DspChainConfig,
        onProgress: (Float) -> Unit = {}
    ): PcmAudioBuffer {
        var cur = input.copyBuffer()
        onProgress(0.05f)

        // 1. Dual-Mono Fix
        if (config.monoFixMode != MonoFixMode.OFF) {
            cur = applyDualMonoFix(cur, config.monoFixMode)
        }
        onProgress(0.12f)

        // 2. De-Click / De-Pop
        if (config.deClickStrength > 0.02f) {
            cur = applyDeClickDePop(cur, config.deClickStrength)
        }

        // 3. IIR 50Hz/60Hz Hum Notch
        if (config.humNotchMode != HumNotchMode.OFF) {
            cur = applyIirHumNotch(cur, config.humNotchMode)
        }
        onProgress(0.24f)

        // 4. Spectral Noise Subtraction (FFT)
        if (config.spectralNoiseStrength > 0.02f) {
            cur = applySpectralNoiseSubtraction(cur, config.spectralNoiseStrength)
        }
        onProgress(0.38f)

        // 5. Auto Silence Removal (Jump-Cut PCM)
        if (config.removeSilenceEnabled) {
            cur = removeSilence(cur, config.silenceThresholdDb, config.minSilenceMs)
        }
        onProgress(0.48f)

        // 6. Independent Pitch Shift & WSOLA Time-Stretching
        if (abs(config.pitchSemitones) > 0.08f) {
            cur = applyPitchShift(cur, config.pitchSemitones)
        }
        if (abs(config.speedRatio - 1.0f) > 0.02f) {
            cur = applyWsolaTimeStretch(cur, config.speedRatio)
        }
        onProgress(0.62f)

        // 7. Mid-Side Stereo Processing
        if (config.stereoMode != StereoProcessMode.OFF) {
            cur = applyMidSideStereo(cur, config.stereoMode)
        }

        // 8. 5-Band Biquad EQ
        if (config.eqConfig.enabled) {
            cur = applyFiveBandEq(cur, config.eqConfig)
        }

        // 9. De-Esser (5kHz - 8kHz)
        if (config.deEsserStrength > 0.02f) {
            cur = applyDeEsser(cur, config.deEsserStrength)
        }
        onProgress(0.75f)

        // 10. Acoustic Space, Vocal Doubler & 8D Spatial
        if (config.acousticPreset != AcousticSpacePreset.NONE) {
            cur = applyAcousticSpace(cur, config.acousticPreset)
        }
        if (config.vocalDoublerAmount > 0.02f) {
            cur = applyVocalDoubler(cur, config.vocalDoublerAmount)
        }
        if (config.spatial8dEnabled) {
            cur = applySpatial8d(cur, config.spatial8dRateHz)
        }
        onProgress(0.86f)

        // 11. Manual Gain + Compressor + Limiter
        if (abs(config.gainDb) > 0.1f) {
            val g = 10f.pow(config.gainDb / 20f)
            for (i in 0 until cur.frameCount) {
                cur.left[i] *= g
                cur.right[i] *= g
            }
        }
        if (config.compressorEnabled || config.limiterCeilingDb < 0f) {
            cur = applyCompressorAndLimiter(
                buffer = cur,
                compressorEnabled = config.compressorEnabled,
                thresholdDb = config.compThresholdDb,
                ratio = config.compRatio,
                limiterCeilingDb = config.limiterCeilingDb
            )
        }

        // 12. K-Weighted LUFS Normalization
        if (config.loudnessTarget != LoudnessTargetPreset.OFF) {
            cur = normalizeLoudnessLufs(cur, config.loudnessTarget.targetLufs, config.limiterCeilingDb)
        }

        // 13. Fade In / Fade Out
        if (config.fadeInMs > 0 || config.fadeOutMs > 0) {
            cur = applyFadeInOut(cur, config.fadeInMs, config.fadeOutMs)
        }
        onProgress(1f)
        return cur
    }

    /**
     * Resamples [buffer] linearly/cubic to [targetSampleRate] while keeping exact duration.
     */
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

    /**
     * Auto Audio Crossfade Joiner (default 200ms equal-power sin/cos crossfade between merged clips).
     */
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

    /**
     * Seamless Audio Loop Extender: loops [source] with equal-power overlap crossfade to reach [targetDurationMs].
     */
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
        return applyFadeInOut(res, fadeInMs = 30, fadeOutMs = 250)
    }

    /**
     * Auto Silence Remover (PCM Jump-Cut): drops contiguous silent segments below [thresholdDb]
     * longer than [minSilenceMs], keeping 18ms breath padding and 8ms splice micro-fades.
     */
    fun removeSilence(
        buffer: PcmAudioBuffer,
        thresholdDb: Float = -42f,
        minSilenceMs: Int = 320
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= buffer.sampleRate / 10) return buffer
        val sr = buffer.sampleRate
        val frameSize = (sr / 50).coerceAtLeast(64) // 20ms analysis frames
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

        // Fill short gaps (< minSilenceFrames) so natural word pauses stay intact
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

        // Expand active segments by 1 frame (~20ms) margin before & after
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
        return applyAutoCrossfadeJoin(chunks, crossfadeMs = 10)
    }

    /**
     * Spectral Noise Subtraction via STFT Overlap-Add (Radix-2 FFT, N=1024, 50% overlap).
     */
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
            // 1. Gather frame magnitude spectra to estimate quietest 15% frames as noise floor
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

            // 2. Overlap-Add spectral subtraction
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

    /**
     * 2nd-Order IIR Biquad Notch Filter for 50Hz / 60Hz Electrical Mains Hum (+ 2nd harmonic).
     */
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
            val c = designNotch(fs, f0, q = 16.0)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.left, out.frameCount, c)
            AudioFftAndAnalysisEngine.applyBiquadInPlace(out.right, out.frameCount, c)
        }
        return out
    }

    /**
     * De-Esser targeting 5kHz - 8kHz sibilance band via Biquad Bandpass sidechain detector.
     */
    fun applyDeEsser(
        buffer: PcmAudioBuffer,
        strength: Float = 0.55f
    ): PcmAudioBuffer {
        val n = buffer.frameCount
        if (n <= 0 || buffer.sampleRate < 18_000) return buffer
        val fs = buffer.sampleRate.toDouble()
        val bp = designBandpass(fs, centerHz = 6500.0, q = 2.2)

        fun deEssChannel(src: FloatArray): FloatArray {
            val sibilance = AudioFftAndAnalysisEngine.applyBiquadCopy(src, n, bp)
            val out = FloatArray(n)
            var env = 0f
            val attack = 1f - exp(-1f / (0.002f * buffer.sampleRate))
            val release = 1f - exp(-1f / (0.045f * buffer.sampleRate))
            val thresh = 10f.pow((-28f + (1f - strength) * 14f) / 20f)
            val maxReduce = (0.75f * strength.coerceIn(0f, 1f))

            for (i in 0 until n) {
                val absSib = abs(sibilance[i])
                env = if (absSib > env) env + attack * (absSib - env) else env + release * (absSib - env)
                val reduction = if (env > thresh) {
                    val over = (env - thresh) / env.coerceAtLeast(1e-5f)
                    (over * maxReduce).coerceIn(0f, 0.85f)
                } else 0f
                // Subtract attenuated sibilant excess from signal
                out[i] = src[i] - sibilance[i] * reduction
            }
            return out
        }

        val outL = deEssChannel(buffer.left)
        val outR = if (buffer.channels >= 2) deEssChannel(buffer.right) else outL.copyOf()
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, buffer.channels)
    }

    /**
     * De-Click / De-Pop impulse spike detector & linear interpolation repair.
     */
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
                    // Interpolate across brief impulse click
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

    /**
     * Mid-Side Stereo Matrix Processing:
     * - KARAOKE_VOCAL_REMOVE: Attenuates center vocal (Mid = (L+R)/2) while retaining bass < 140Hz + Side=(L-R)/2
     * - CENTER_VOCAL_BOOST: Boosts Mid vocals & attenuates Side backing music
     */
    fun applyMidSideStereo(
        buffer: PcmAudioBuffer,
        mode: StereoProcessMode
    ): PcmAudioBuffer {
        if (mode == StereoProcessMode.OFF) return buffer
        val n = buffer.frameCount
        val outL = FloatArray(n)
        val outR = FloatArray(n)

        // Low-pass Mid below 140Hz to preserve center bass/kick when removing vocals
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

    /**
     * Fixes one-sided lapel mic recordings into Dual-Mono (L == R).
     */
    fun applyDualMonoFix(
        buffer: PcmAudioBuffer,
        mode: MonoFixMode
    ): PcmAudioBuffer {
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

    /**
     * WSOLA (Waveform Similarity Overlap-Add) Time-Stretching:
     * Changes playback speed by [speedRatio] (>1 = faster/shorter, <1 = slower/longer) while preserving exact pitch!
     */
    fun applyWsolaTimeStretch(
        buffer: PcmAudioBuffer,
        speedRatio: Float
    ): PcmAudioBuffer {
        val ratio = speedRatio.coerceIn(0.5f, 2.0f)
        if (abs(ratio - 1.0f) < 0.015f || buffer.frameCount < 1024) return buffer
        val n = buffer.frameCount
        val sr = buffer.sampleRate
        val winSize = ((sr * 0.024).toInt()).coerceIn(256, 2048) // ~24ms Hann window
        val synHop = winSize / 2
        val anaHop = (synHop * ratio).roundToInt().coerceAtLeast(32)
        val searchRadius = (winSize / 3).coerceIn(32, 320)
        val win = AudioFftAndAnalysisEngine.hannWindow(winSize)

        val estOutLen = ((n / ratio).toInt() + winSize * 2).coerceAtLeast(winSize)
        val outL = FloatArray(estOutLen)
        val outR = FloatArray(estOutLen)
        val norm = FloatArray(estOutLen)

        // First frame directly
        val firstCopy = min(winSize, n)
        for (i in 0 until firstCopy) {
            outL[i] += buffer.left[i] * win[i]
            outR[i] += buffer.right[i] * win[i]
            norm[i] += win[i]
        }

        var outPos = synHop
        var idealAnaPos = anaHop

        while (idealAnaPos + winSize < n && outPos + winSize < estOutLen) {
            // Find best offset in [idealAnaPos - searchRadius .. idealAnaPos + searchRadius]
            // matching overlap tail of outL[outPos .. outPos + synHop]
            val minOff = max(0, idealAnaPos - searchRadius)
            val maxOff = min(n - winSize, idealAnaPos + searchRadius)
            var bestOff = idealAnaPos.coerceIn(minOff, maxOff)
            var bestScore = -1e18

            // Subsample cross-correlation step by 2 for fast accurate phase alignment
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

    /**
     * Independent Pitch Shifter (-12..+12 semitones) preserving exact duration:
     * Combines WSOLA stretch by pitchFactor followed by resampling back to original frame count.
     */
    fun applyPitchShift(
        buffer: PcmAudioBuffer,
        semitones: Float
    ): PcmAudioBuffer {
        val clamped = semitones.coerceIn(-12f, 12f)
        if (abs(clamped) < 0.08f || buffer.frameCount < 512) return buffer
        val pitchFactor = 2.0.pow(clamped / 12.0).toFloat()
        // Stretch duration by 1 / pitchFactor via WSOLA (so speedRatio = 1 / pitchFactor -> output length ~ N * pitchFactor)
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

    /**
     * 5-Band Biquad Graphic EQ (60Hz, 230Hz, 910Hz, 3600Hz, 12000Hz).
     */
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

    /**
     * Algorithmic Acoustic Space Presets (Schroeder Multi-Tap Early Reflections + Feedback Comb Reverb / Vintage Bandpass).
     */
    fun applyAcousticSpace(
        buffer: PcmAudioBuffer,
        preset: AcousticSpacePreset
    ): PcmAudioBuffer {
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
                l[i] = kotlin.math.tanh(l[i] * 1.45f)
                r[i] = kotlin.math.tanh(r[i] * 1.45f)
            }
            return PcmAudioBuffer(l, r, sr, buffer.channels)
        }

        val (wetMix, tapsMs, decay) = when (preset) {
            AcousticSpacePreset.SMALL_ROOM -> Triple(0.22f, intArrayOf(17, 29, 43, 61), 0.35f)
            AcousticSpacePreset.STUDIO_BOOTH -> Triple(0.10f, intArrayOf(9, 15, 23), 0.20f)
            AcousticSpacePreset.CONCERT_HALL -> Triple(0.38f, intArrayOf(31, 53, 83, 127, 179), 0.56f)
            AcousticSpacePreset.MOSQUE_CATHEDRAL -> Triple(0.46f, intArrayOf(41, 79, 131, 197, 271), 0.65f)
            AcousticSpacePreset.CAR_CABIN -> Triple(0.16f, intArrayOf(6, 11, 18), 0.25f)
            else -> return buffer
        }

        val wetL = FloatArray(n)
        val wetR = FloatArray(n)
        tapsMs.forEachIndexed { idx, ms ->
            val delaySamples = (ms * sr) / 1000
            val tapGain = decay.pow(idx + 1) / tapsMs.size.toFloat() * 1.8f
            val delayR = delaySamples + ((idx + 1) * 7) // slight stereo decorrelation
            for (i in 0 until n) {
                if (i >= delaySamples) wetL[i] += buffer.left[i - delaySamples] * tapGain
                if (i >= delayR) wetR[i] += buffer.right[i - delayR] * tapGain
            }
        }
        // Subtle 1-stage feedback tail
        val fbDelay = (tapsMs.last() * sr) / 1000
        for (i in fbDelay until n) {
            wetL[i] += wetL[i - fbDelay] * (decay * 0.42f)
            wetR[i] += wetR[i - fbDelay] * (decay * 0.42f)
        }

        val outL = FloatArray(n) { i -> ((1f - wetMix * 0.35f) * buffer.left[i] + wetMix * wetL[i]).coerceIn(-1f, 1f) }
        val outR = FloatArray(n) { i -> ((1f - wetMix * 0.35f) * buffer.right[i] + wetMix * wetR[i]).coerceIn(-1f, 1f) }
        return PcmAudioBuffer(outL, outR, sr, 2)
    }

    /**
     * Vocal Doubler: Modulated Haas stereo delay (16ms L, 26ms R) creating thick wide studio vocals.
     */
    fun applyVocalDoubler(
        buffer: PcmAudioBuffer,
        amount: Float = 0.5f
    ): PcmAudioBuffer {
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

    /**
     * Spatial 8D Audio: Constant-power sinusoidal azimuth auto-panner + Stereo M/S widener.
     */
    fun applySpatial8d(
        buffer: PcmAudioBuffer,
        rateHz: Float = 0.18f,
        width: Float = 1.35f
    ): PcmAudioBuffer {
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
            val pan = (0.5 + 0.44 * sin(phase)).toFloat().coerceIn(0.05f, 0.95f) // 0=Left, 1=Right
            val gL = cos(pan * PI * 0.5).toFloat() * 1.25f
            val gR = sin(pan * PI * 0.5).toFloat() * 1.25f

            val hL = if (i >= haas && pan > 0.5f) buffer.left[i - haas] * 0.15f else 0f
            val hR = if (i >= haas && pan <= 0.5f) buffer.right[i - haas] * 0.15f else 0f
            outL[i] = (wideL * gL + hL).coerceIn(-1f, 1f)
            outR[i] = (wideR * gR + hR).coerceIn(-1f, 1f)
        }
        return PcmAudioBuffer(outL, outR, buffer.sampleRate, 2)
    }

    /**
     * Dynamic Compressor + Brickwall Peak Limiter.
     */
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

        // Smooth Peak Limiter protecting against > ceilingDb clipping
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

    /**
     * ITU-R BS.1770-4 Loudness Normalizer targeting -14 LUFS (YouTube), -12 LUFS (TikTok), -16 LUFS (Podcast).
     */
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
        return applyCompressorAndLimiter(
            buffer = out,
            compressorEnabled = false,
            limiterCeilingDb = limiterCeilingDb
        )
    }

    /**
     * Auto Audio Ducking Mixer: mixes foreground voice + background bed while ducking music smoothly
     * whenever voice energy exceeds threshold.
     */
    fun mixWithAutoDucking(
        voice: PcmAudioBuffer,
        background: PcmAudioBuffer,
        duckAmountDb: Float = -14f,
        voiceVolume: Float = 1.0f,
        bgBaseVolume: Float = 0.65f
    ): PcmAudioBuffer {
        val sr = voice.sampleRate
        val alignedBg = if (background.sampleRate != sr) resampleBuffer(background, sr) else background
        val targetDurationMs = max(voice.durationMs, alignedBg.durationMs).coerceAtLeast(500L)
        val totalFrames = ((targetDurationMs * sr) / 1000L).toInt().coerceAtLeast(1)

        // Extend background seamlessly if shorter than voice
        val bgFull = if (alignedBg.frameCount < totalFrames && alignedBg.frameCount > 32) {
            extendSeamlessLoop(alignedBg, targetDurationMs, crossfadeMs = 350)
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
            duckGain = if (targetDuck < duckGain) {
                duckGain + attack * (targetDuck - duckGain)
            } else {
                duckGain + release * (targetDuck - duckGain)
            }

            val bL = if (i < bgFull.frameCount) bgFull.left[i] * bgBaseVolume * duckGain else 0f
            val bR = if (i < bgFull.frameCount) bgFull.right[i] * bgBaseVolume * duckGain else 0f

            outL[i] = (vL + bL).coerceIn(-1f, 1f)
            outR[i] = (vR + bR).coerceIn(-1f, 1f)
        }
        return applyCompressorAndLimiter(
            PcmAudioBuffer(outL, outR, sr, 2),
            compressorEnabled = false,
            limiterCeilingDb = -0.8f
        )
    }

    fun applyFadeInOut(
        buffer: PcmAudioBuffer,
        fadeInMs: Int,
        fadeOutMs: Int
    ): PcmAudioBuffer {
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

    private fun designNotch(fs: Double, f0: Double, q: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * f0 / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = 1.0 / a0,
            b1 = (-2.0 * cosW0) / a0,
            b2 = 1.0 / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha) / a0
        )
    }

    private fun designBandpass(fs: Double, centerHz: Double, q: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * centerHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = alpha / a0,
            b1 = 0.0,
            b2 = -alpha / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha) / a0
        )
    }

    private fun designLowPass(fs: Double, cutoffHz: Double, q: Double = 0.7071): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * cutoffHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val oneMinusCos = 1.0 - cosW0
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (oneMinusCos * 0.5) / a0,
            b1 = oneMinusCos / a0,
            b2 = (oneMinusCos * 0.5) / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha) / a0
        )
    }

    private fun designHighPass(fs: Double, cutoffHz: Double, q: Double = 0.7071): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val w0 = 2.0 * PI * cutoffHz / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val onePlusCos = 1.0 + cosW0
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (onePlusCos * 0.5) / a0,
            b1 = (-onePlusCos) / a0,
            b2 = (onePlusCos * 0.5) / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha) / a0
        )
    }

    private fun designPeakingEq(fs: Double, f0: Double, q: Double, gainDb: Double): AudioFftAndAnalysisEngine.BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha / a
        return AudioFftAndAnalysisEngine.BiquadCoeffs(
            b0 = (1.0 + alpha * a) / a0,
            b1 = (-2.0 * cosW0) / a0,
            b2 = (1.0 - alpha * a) / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha / a) / a0
        )
    }
}
