package com.example.data.local.stage10

import android.content.Context
import android.graphics.Bitmap
import com.example.data.model.AudioInputDeviceOption
import com.example.data.model.HorizonTiltState
import com.example.data.model.LiveCameraTelemetry
import com.example.data.model.VoiceTriggerResult
import kotlinx.coroutines.flow.Flow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure DSP + ImageAnalysis + Hardware Sensor + 1kHz Slate Beep Engine for Stage 10.
 * Core image, audio DSP, and beep synthesis methods are pure Kotlin and directly unit-testable.
 */
object CameraAndSensorTelemetryEngine {

    /**
     * Computes:
     * 1. Exact 256-bin Luma histogram over [yPlane].
     * 2. Overexposure Zebra ratio (pixels >= 245).
     * 3. 3x3 Sobel gradient edge magnitude map for Focus Peaking.
     * 4. Downsampled RGBA ARGB_8888 overlay Bitmap combining Zebra stripes & Sobel Peaking edges.
     */
    fun analyzeLumaHistogramZebraAndSobelFocus(
        yPlane: ByteArray,
        width: Int,
        height: Int,
        enableZebra: Boolean = true,
        enableFocusPeaking: Boolean = true,
        zebraThreshold: Int = 245,
        sobelEdgeThreshold: Int = 110,
        generateOverlayBitmap: Boolean = true
    ): LiveCameraTelemetry {
        if (width <= 2 || height <= 2 || yPlane.size < width * height) {
            return LiveCameraTelemetry()
        }

        val histogram = IntArray(256)
        var overexposedCount = 0
        var lumaSum = 0L
        val totalPixels = width * height

        for (i in 0 until totalPixels) {
            val luma = yPlane[i].toInt() and 0xFF
            histogram[luma]++
            lumaSum += luma
            if (luma >= zebraThreshold) overexposedCount++
        }

        val step = if (width >= 480) 2 else 1
        val outW = (width / step).coerceAtLeast(3)
        val outH = (height / step).coerceAtLeast(3)
        val overlayPixels = if (generateOverlayBitmap && (enableZebra || enableFocusPeaking)) {
            IntArray(outW * outH)
        } else {
            null
        }

        var edgeEnergySum = 0L
        var edgeSamples = 0

        for (oy in 1 until outH - 1) {
            val y = oy * step
            val rowAbove = (y - 1) * width
            val rowCurr = y * width
            val rowBelow = (y + 1) * width
            for (ox in 1 until outW - 1) {
                val x = ox * step
                val centerY = yPlane[rowCurr + x].toInt() and 0xFF

                val tl = yPlane[rowAbove + x - 1].toInt() and 0xFF
                val tc = yPlane[rowAbove + x].toInt() and 0xFF
                val tr = yPlane[rowAbove + x + 1].toInt() and 0xFF
                val ml = yPlane[rowCurr + x - 1].toInt() and 0xFF
                val mr = yPlane[rowCurr + x + 1].toInt() and 0xFF
                val bl = yPlane[rowBelow + x - 1].toInt() and 0xFF
                val bc = yPlane[rowBelow + x].toInt() and 0xFF
                val br = yPlane[rowBelow + x + 1].toInt() and 0xFF

                val gx = -tl + tr - 2 * ml + 2 * mr - bl + br
                val gy = -tl - 2 * tc - tr + bl + 2 * bc + br
                val mag = sqrt((gx * gx + gy * gy).toFloat()).toInt()

                edgeEnergySum += mag
                edgeSamples++

                if (overlayPixels != null) {
                    val outIdx = oy * outW + ox
                    val isZebra = enableZebra && centerY >= zebraThreshold && ((ox + oy) % 4 < 2)
                    val isPeaking = enableFocusPeaking && mag >= sobelEdgeThreshold
                    overlayPixels[outIdx] = when {
                        isZebra -> 0xCCFF3B30.toInt()
                        isPeaking -> 0xD800F5D4.toInt()
                        else -> 0x00000000
                    }
                }
            }
        }

        val bitmap = if (overlayPixels != null) {
            runCatching {
                Bitmap.createBitmap(overlayPixels, outW, outH, Bitmap.Config.ARGB_8888)
            }.getOrNull()
        } else {
            null
        }

        return LiveCameraTelemetry(
            histogramBins = histogram,
            overexposedPercent = (overexposedCount * 100f) / totalPixels.toFloat(),
            averageLuma = lumaSum.toFloat() / totalPixels.toFloat(),
            meanEdgeEnergy = if (edgeSamples > 0) edgeEnergySum.toFloat() / edgeSamples else 0f,
            overlayBitmap = bitmap
        )
    }

    /**
     * Pure frame motion metric: Normalized mean absolute difference in luminance (0f..1f).
     */
    fun computeFrameMotionDelta(prevSampledY: ByteArray?, currentY: ByteArray, stride: Int = 8): Pair<Float, ByteArray> {
        val sampleCount = (currentY.size / stride).coerceAtLeast(1)
        val sampled = ByteArray(sampleCount)
        var diffSum = 0L
        for (i in 0 until sampleCount) {
            val idx = i * stride
            val cur = currentY[idx]
            sampled[i] = cur
            if (prevSampledY != null && i < prevSampledY.size) {
                diffSum += abs((cur.toInt() and 0xFF) - (prevSampledY[i].toInt() and 0xFF))
            }
        }
        val normalized = if (prevSampledY != null) diffSum.toFloat() / (sampleCount * 255f) else 0f
        return normalized to sampled
    }

    /**
     * Pure PCM audio analyzer for Voice-Activated Auto-Scroll and Clap-to-Record impulse trigger.
     */
    fun detectClapOrVoiceActivity(
        pcmSamples: ShortArray,
        voiceRmsThreshold: Float = 0.045f,
        clapPeakThreshold: Float = 0.58f,
        minCrestFactor: Float = 3.2f
    ): VoiceTriggerResult {
        if (pcmSamples.isEmpty()) {
            return VoiceTriggerResult(0f, 0f, 0f, isVoiceActive = false, isClapImpulse = false)
        }
        var sumSq = 0.0
        var maxAbs = 0
        for (s in pcmSamples) {
            val a = abs(s.toInt())
            if (a > maxAbs) maxAbs = a
            val norm = s / 32768.0
            sumSq += norm * norm
        }
        val rms = sqrt(sumSq / pcmSamples.size).toFloat()
        val peak = (maxAbs / 32768f).coerceIn(0f, 1f)
        val crest = if (rms > 1e-4f) peak / rms else 0f

        val isVoice = rms >= voiceRmsThreshold
        val isClap = peak >= clapPeakThreshold && crest >= minCrestFactor
        return VoiceTriggerResult(
            rmsNormalized = rms,
            peakNormalized = peak,
            crestFactor = crest,
            isVoiceActive = isVoice,
            isClapImpulse = isClap
        )
    }

    fun listInputAudioDevices(context: Context): List<AudioInputDeviceOption> =
        listInputAudioDevicesImpl(context)

    fun observeHorizonTilt(context: Context): Flow<HorizonTiltState> =
        observeHorizonTiltImpl(context)

    /**
     * Synthesizes a clean 1kHz sine-wave sync beep PCM buffer with raised-cosine envelope.
     */
    fun synthesize1KhzTone(
        sampleRateHz: Int = 44100,
        durationMs: Int = 140,
        frequencyHz: Double = 1000.0,
        amplitude: Double = 0.85
    ): ShortArray {
        val totalSamples = ((sampleRateHz * durationMs) / 1000).coerceAtLeast(64)
        val fadeSamples = ((sampleRateHz * 8) / 1000).coerceAtMost(totalSamples / 4)
        val out = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRateHz
            val env = when {
                i < fadeSamples -> 0.5 * (1.0 - cos(PI * i / fadeSamples))
                i > totalSamples - fadeSamples -> 0.5 * (1.0 - cos(PI * (totalSamples - 1 - i) / fadeSamples))
                else -> 1.0
            }
            val sample = (sin(2.0 * PI * frequencyHz * t) * amplitude * env * 32767.0)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = sample.toShort()
        }
        return out
    }

    suspend fun playClapperboard1KhzBeep() = playClapperboard1KhzBeepImpl()

    fun createVoiceMonitor(context: Context): LiveVoiceMonitor = LiveVoiceMonitor(context)
}
