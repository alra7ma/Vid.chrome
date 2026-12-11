package com.example.data.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object AudioFftAndAnalysisEngine {

    /**
     * In-place Radix-2 Cooley-Tukey FFT. [real] and [imag] must have power-of-2 length.
     */
    fun fft(real: FloatArray, imag: FloatArray, inverse: Boolean = false) {
        val n = real.size
        if (n <= 1 || (n and (n - 1)) != 0) return

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val angle = (if (inverse) 2.0 else -2.0) * PI / len
            val wLenRe = cos(angle).toFloat()
            val wLenIm = sin(angle).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                val half = len shr 1
                for (k in 0 until half) {
                    val uRe = real[i + k]
                    val uIm = imag[i + k]
                    val vRe = real[i + k + half] * wRe - imag[i + k + half] * wIm
                    val vIm = real[i + k + half] * wIm + imag[i + k + half] * wRe
                    real[i + k] = uRe + vRe
                    imag[i + k] = uIm + vIm
                    real[i + k + half] = uRe - vRe
                    imag[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1f / n.toFloat()
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    fun hannWindow(size: Int): FloatArray {
        if (size <= 1) return floatArrayOf(1f)
        return FloatArray(size) { i ->
            (0.5 * (1.0 - cos((2.0 * PI * i) / (size - 1)))).toFloat()
        }
    }

    /**
     * Computes a real 32-band logarithmic FFT spectrum (30Hz..16kHz, values in 0f..1f)
     * starting at [startFrame] inside [buffer].
     */
    fun compute32BandSpectrum(
        buffer: PcmAudioBuffer,
        startFrame: Int = 0,
        fftSize: Int = 1024
    ): List<Float> {
        val n = fftSize.takeHighestOneBit().coerceIn(256, 4096)
        val total = buffer.frameCount
        if (total <= 0) return List(32) { 0f }

        val win = hannWindow(n)
        val re = FloatArray(n)
        val im = FloatArray(n)
        val safeStart = startFrame.coerceIn(0, max(0, total - 1))
        for (i in 0 until n) {
            val idx = safeStart + i
            val sample = if (idx < total) 0.5f * (buffer.left[idx] + buffer.right[idx]) else 0f
            re[i] = sample * win[i]
        }
        fft(re, im, inverse = false)

        return extract32LogBandsFromSpectrum(re, im, n, buffer.sampleRate)
    }

    fun compute32BandFromRawPcm(
        monoWindow: FloatArray,
        sampleRate: Int
    ): List<Float> {
        val n = monoWindow.size.takeHighestOneBit().coerceIn(256, 2048)
        if (monoWindow.isEmpty()) return List(32) { 0f }
        val win = hannWindow(n)
        val re = FloatArray(n)
        val im = FloatArray(n)
        val copyLen = min(n, monoWindow.size)
        for (i in 0 until copyLen) {
            re[i] = monoWindow[i] * win[i]
        }
        fft(re, im, inverse = false)
        return extract32LogBandsFromSpectrum(re, im, n, sampleRate)
    }

    private fun extract32LogBandsFromSpectrum(
        re: FloatArray,
        im: FloatArray,
        n: Int,
        sampleRate: Int
    ): List<Float> {
        val nyquistBins = n / 2
        val binHz = sampleRate.toFloat() / n.toFloat()
        val fMin = 35f
        val fMax = min(16_000f, sampleRate * 0.48f).coerceAtLeast(1_000f)
        val ratio = (fMax / fMin).toDouble()

        val bands = ArrayList<Float>(32)
        for (b in 0 until 32) {
            val lowFreq = fMin * ratio.pow(b / 32.0).toFloat()
            val highFreq = fMin * ratio.pow((b + 1) / 32.0).toFloat()
            val startBin = (lowFreq / binHz).toInt().coerceIn(1, nyquistBins - 1)
            val endBin = max(startBin, (highFreq / binHz).toInt().coerceIn(startBin, nyquistBins - 1))

            var magSum = 0f
            var count = 0
            for (k in startBin..endBin) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) / (n * 0.25f)
                magSum += mag
                count++
            }
            val avgMag = if (count > 0) magSum / count else 0f
            val db = 20f * log10(max(avgMag, 1e-5f))
            // Map [-65dB .. 0dB] cleanly into [0f .. 1f]
            val norm = ((db + 65f) / 65f).coerceIn(0f, 1f)
            bands += norm
        }
        return bands
    }

    fun computeWaveformEnvelope(buffer: PcmAudioBuffer, bars: Int = 100): List<Float> {
        val total = buffer.frameCount
        if (total <= 0 || bars <= 0) return List(max(1, bars)) { 0f }
        val step = max(1, total / bars)
        val out = ArrayList<Float>(bars)
        for (b in 0 until bars) {
            val from = b * step
            val to = min(total, from + step)
            if (from >= to) {
                out += 0f
                continue
            }
            var sumSq = 0.0
            var peak = 0f
            for (i in from until to) {
                val mono = 0.5f * (buffer.left[i] + buffer.right[i])
                val a = abs(mono)
                if (a > peak) peak = a
                sumSq += mono * mono
            }
            val rms = sqrt(sumSq / (to - from)).toFloat()
            out += (rms * 0.65f + peak * 0.35f).coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Detects digital full-scale clipping (>= 0.999f linear ~ 0 dBFS).
     */
    fun detectClipping(buffer: PcmAudioBuffer, thresholdLinear: Float = 0.995f): AudioClippingReport {
        val total = buffer.frameCount
        if (total <= 0) {
            return AudioClippingReport(0, 0f, -96f, false, emptyList())
        }
        var clippedCount = 0
        var peak = 0f
        val timestamps = mutableListOf<Long>()
        var lastMarkedFrame = -buffer.sampleRate

        for (i in 0 until total) {
            val al = abs(buffer.left[i])
            val ar = abs(buffer.right[i])
            val m = max(al, ar)
            if (m > peak) peak = m
            if (m >= thresholdLinear) {
                clippedCount++
                if (i - lastMarkedFrame >= buffer.sampleRate / 4 && timestamps.size < 25) {
                    timestamps += (i.toLong() * 1000L) / buffer.sampleRate.coerceAtLeast(1)
                    lastMarkedFrame = i
                }
            }
        }
        val peakDb = if (peak > 1e-6f) 20f * log10(peak) else -96f
        return AudioClippingReport(
            clippedSamplesCount = clippedCount,
            peakLinear = peak,
            peakDbfs = peakDb,
            hasClipping = clippedCount >= 2,
            clippedTimestampMsList = timestamps
        )
    }

    /**
     * ITU-R BS.1770-4 K-Weighted Integrated Loudness (LUFS).
     * Stage 1: +4 dB high-shelf pre-filter around 1681 Hz.
     * Stage 2: RLB high-pass filter at 38 Hz.
     */
    fun measureKWeightedLufs(buffer: PcmAudioBuffer): Float {
        val n = buffer.frameCount
        if (n <= 0) return -70f
        val fs = buffer.sampleRate.toDouble().coerceAtLeast(8000.0)

        // Compute K-weighting coefficients for arbitrary sample rate via bilinear transform
        val shelf = designPreFilterShelf(fs)
        val hpf = designRlbHighPass(fs)

        val lFiltered = applyBiquadCopy(buffer.left, n, shelf)
        applyBiquadInPlace(lFiltered, n, hpf)

        val rFiltered = applyBiquadCopy(buffer.right, n, shelf)
        applyBiquadInPlace(rFiltered, n, hpf)

        // 400ms gating blocks with 75% overlap (100ms hop)
        val blockLen = (fs * 0.4).toInt().coerceIn(64, n)
        val hop = (fs * 0.1).toInt().coerceIn(16, blockLen)
        val blockEnergies = mutableListOf<Double>()

        var pos = 0
        while (pos + blockLen <= n || (pos == 0 && n > 0)) {
            val end = min(n, pos + blockLen)
            var sumL = 0.0
            var sumR = 0.0
            for (i in pos until end) {
                sumL += lFiltered[i] * lFiltered[i]
                sumR += rFiltered[i] * rFiltered[i]
            }
            val count = (end - pos).coerceAtLeast(1)
            val meanSq = if (buffer.channels >= 2) {
                (sumL + sumR) / count
            } else {
                // Mono / dual-mono power contribution equals 1 channel energy
                sumL / count
            }
            blockEnergies += meanSq
            if (end >= n) break
            pos += hop
        }

        if (blockEnergies.isEmpty()) return -70f

        // Absolute gate: -70 LUFS -> meanSq > 10^((-70 + 0.691)/10)
        val absThresh = 10.0.pow((-70.0 + 0.691) / 10.0)
        val absGated = blockEnergies.filter { it > absThresh }
        if (absGated.isEmpty()) return -70f

        val ungatedAvg = absGated.average()
        val relThresh = ungatedAvg * 10.0.pow(-10.0 / 10.0) // -10 LU relative gate
        val finalBlocks = absGated.filter { it >= relThresh }
        val finalPower = if (finalBlocks.isNotEmpty()) finalBlocks.average() else ungatedAvg
        if (finalPower <= 1e-12) return -70f
        return (-0.691 + 10.0 * ln(finalPower) / ln(10.0)).toFloat().coerceIn(-70f, 3f)
    }

    fun analyzeBuffer(buffer: PcmAudioBuffer): AudioAnalysisSummary {
        val clipReport = detectClipping(buffer)
        val lufs = measureKWeightedLufs(buffer)
        val waveform = computeWaveformEnvelope(buffer, 100)

        // Compute average spectrum over up to 8 distributed chunks
        val n = buffer.frameCount
        val avgSpec = FloatArray(32)
        val chunks = 6
        for (c in 0 until chunks) {
            val start = ((n - 1024).coerceAtLeast(0) * c) / max(1, chunks - 1)
            val s = compute32BandSpectrum(buffer, start, 1024)
            for (b in 0 until 32) avgSpec[b] += s[b] / chunks.toFloat()
        }

        // Estimate % of 20ms frames below -45 dBFS
        val win = (buffer.sampleRate / 50).coerceAtLeast(64)
        var silentFrames = 0
        var totalFrames = 0
        var idx = 0
        val threshLin = 10f.pow(-45f / 20f)
        while (idx < n) {
            val end = min(n, idx + win)
            var sq = 0.0
            for (i in idx until end) {
                val m = 0.5f * (buffer.left[i] + buffer.right[i])
                sq += m * m
            }
            val rms = sqrt(sq / (end - idx).coerceAtLeast(1)).toFloat()
            if (rms < threshLin) silentFrames++
            totalFrames++
            idx = end
        }
        val silencePct = if (totalFrames > 0) (silentFrames * 100f) / totalFrames else 0f

        return AudioAnalysisSummary(
            durationMs = buffer.durationMs,
            sampleRate = buffer.sampleRate,
            channels = buffer.channels,
            integratedLufs = lufs,
            peakDbfs = clipReport.peakDbfs,
            silencePercent = silencePct,
            clippingReport = clipReport,
            waveformEnvelope = waveform,
            averageSpectrum32 = avgSpec.toList()
        )
    }

    internal data class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    private fun designPreFilterShelf(fs: Double): BiquadCoeffs {
        val db = 3.999843853973347
        val f0 = 1681.974450955533
        val q = 0.7071752369554196
        val k = kotlin.math.tan(PI * f0 / fs)
        val vh = 10.0.pow(db / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1.0 + k / q + k * k
        return BiquadCoeffs(
            b0 = (vh + vb * k / q + k * k) / a0,
            b1 = 2.0 * (k * k - vh) / a0,
            b2 = (vh - vb * k / q + k * k) / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0
        )
    }

    private fun designRlbHighPass(fs: Double): BiquadCoeffs {
        val f0 = 38.13547087602444
        val q = 0.5003270373238773
        val k = kotlin.math.tan(PI * f0 / fs)
        val a0 = 1.0 + k / q + k * k
        return BiquadCoeffs(
            b0 = 1.0 / a0,
            b1 = -2.0 / a0,
            b2 = 1.0 / a0,
            a1 = 2.0 * (k * k - 1.0) / a0,
            a2 = (1.0 - k / q + k * k) / a0
        )
    }

    internal fun applyBiquadCopy(input: FloatArray, len: Int, c: BiquadCoeffs): FloatArray {
        val out = FloatArray(len)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in 0 until len) {
            val x0 = input[i].toDouble()
            val y0 = c.b0 * x0 + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
            out[i] = y0.toFloat()
        }
        return out
    }

    internal fun applyBiquadInPlace(buf: FloatArray, len: Int, c: BiquadCoeffs) {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in 0 until len) {
            val x0 = buf[i].toDouble()
            val y0 = c.b0 * x0 + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
            buf[i] = y0.toFloat()
        }
    }
}
