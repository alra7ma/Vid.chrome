package com.example.data.stage10

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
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

        // Compute Sobel edge energy on sampled grid for speed and accuracy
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
                        isZebra -> 0xCCFF3B30.toInt() // crisp red-white diagonal warning
                        isPeaking -> 0xD800F5D4.toInt() // glowing neon cyan focus peak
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
     * - Voice active when sustained RMS exceeds [voiceRmsThreshold] (e.g. 0.045).
     * - Clap detected when peak transient exceeds [clapPeakThreshold] AND crest factor (peak/RMS) >= [minCrestFactor].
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

    /**
     * Enumerates available audio capture devices (Built-in, Bluetooth SCO/BLE, USB-C Mic).
     */
    fun listInputAudioDevices(context: Context): List<AudioInputDeviceOption> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return devices.map { info ->
            val typeName = when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "ميكروفون الهاتف الداخلي"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "ميكروفون بلوتوث (SCO)"
                AudioDeviceInfo.TYPE_BLE_HEADSET -> "ميكروفون بلوتوث (LE Audio)"
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET -> "ميكروفون USB-C خارجي"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "سماعة سلكية 3.5mm"
                else -> "مدخل صوت (${info.type})"
            }
            val isExt = info.type != AudioDeviceInfo.TYPE_BUILTIN_MIC
            AudioInputDeviceOption(
                id = info.id,
                name = info.productName?.toString()?.takeIf { it.isNotBlank() } ?: typeName,
                typeLabel = typeName,
                isExternal = isExt,
                deviceType = info.type
            )
        }.distinctBy { "${it.typeLabel}_${it.id}" }
    }

    /**
     * Observes device horizon roll/pitch angle using Rotation Vector (or Accelerometer fallback).
     */
    fun observeHorizonTilt(context: Context): Flow<HorizonTiltState> = callbackFlow {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        var smoothedRoll = 0f
        var smoothedPitch = 0f
        val alpha = 0.22f
        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (rawRoll, rawPitch) = when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                        SensorManager.getOrientation(rotMatrix, orientation)
                        val pitchDeg = Math.toDegrees(orientation[1].toDouble()).toFloat()
                        val rollDeg = Math.toDegrees(orientation[2].toDouble()).toFloat()
                        rollDeg to pitchDeg
                    }
                    else -> {
                        val ax = event.values[0]
                        val ay = event.values[1]
                        val az = event.values[2]
                        val norm = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(0.01f)
                        val rollDeg = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                        val pitchDeg = Math.toDegrees(asin((-az / norm).coerceIn(-1f, 1f).toDouble())).toFloat()
                        rollDeg to pitchDeg
                    }
                }
                smoothedRoll += alpha * (rawRoll - smoothedRoll)
                smoothedPitch += alpha * (rawPitch - smoothedPitch)
                trySend(
                    HorizonTiltState(
                        rollDegrees = smoothedRoll,
                        pitchDegrees = smoothedPitch,
                        isLevel = abs(smoothedRoll) <= 1.6f
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val activeSensor = rotationSensor ?: accelSensor
        if (activeSensor != null) {
            sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            trySend(HorizonTiltState(0f, 0f, isLevel = true))
        }

        awaitClose {
            sensorManager.unregisterListener(listener)
        }
    }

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

    /**
     * Plays synthesized 1kHz sync beep immediately via AudioTrack.
     */
    suspend fun playClapperboard1KhzBeep() = withContext(Dispatchers.IO) {
        runCatching {
            val sampleRate = 44100
            val pcm = synthesize1KhzTone(sampleRateHz = sampleRate, durationMs = 150, frequencyHz = 1000.0)
            val byteSize = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            kotlinx.coroutines.delay(180)
            track.stop()
            track.release()
        }
    }

    /**
     * Background live mic monitor for Voice-Activated Scroll and Clap-to-Record hands-free trigger.
     */
    class LiveVoiceMonitor(private val context: Context) {
        private var monitorJob: Job? = null
        private var lastClapTimeMs = 0L

        @SuppressLint("MissingPermission")
        fun start(
            scope: CoroutineScope,
            preferredDeviceId: Int? = null,
            onResult: (VoiceTriggerResult) -> Unit,
            onClapDetected: () -> Unit
        ) {
            stop()
            monitorJob = scope.launch(Dispatchers.IO) {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(2048)

                val recorder = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }.getOrNull() ?: return@launch

                if (preferredDeviceId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    audioMgr.getDevices(AudioManager.GET_DEVICES_INPUTS)
                        .firstOrNull { it.id == preferredDeviceId }
                        ?.let { recorder.setPreferredDevice(it) }
                }

                val buffer = ShortArray(minBuf / 2)
                val mainHandler = Handler(Looper.getMainLooper())

                runCatching {
                    recorder.startRecording()
                    while (isActive) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                            val analysis = detectClapOrVoiceActivity(slice)
                            mainHandler.post { onResult(analysis) }
                            val now = System.currentTimeMillis()
                            if (analysis.isClapImpulse && now - lastClapTimeMs > 1200L) {
                                lastClapTimeMs = now
                                mainHandler.post { onClapDetected() }
                            }
                        }
                    }
                }

                runCatching {
                    recorder.stop()
                    recorder.release()
                }
            }
        }

        fun stop() {
            monitorJob?.cancel()
            monitorJob = null
        }
    }
}
