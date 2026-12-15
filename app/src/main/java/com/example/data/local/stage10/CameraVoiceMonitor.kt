package com.example.data.local.stage10

import android.annotation.SuppressLint
import android.content.Context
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
import android.os.Handler
import android.os.Looper
import com.example.core.util.suspendRunCatching
import com.example.data.model.AudioInputDeviceOption
import com.example.data.model.HorizonTiltState
import com.example.data.model.VoiceTriggerResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

internal fun listInputAudioDevicesImpl(context: Context): List<AudioInputDeviceOption> {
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

internal fun observeHorizonTiltImpl(context: Context): Flow<HorizonTiltState> = callbackFlow {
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

internal suspend fun playClapperboard1KhzBeepImpl() = withContext(Dispatchers.IO) {
    suspendRunCatching {
        val sampleRate = 44100
        val pcm = CameraAndSensorTelemetryEngine.synthesize1KhzTone(
            sampleRateHz = sampleRate,
            durationMs = 150,
            frequencyHz = 1000.0
        )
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
        delay(180)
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

            if (preferredDeviceId != null) {
                val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audioMgr.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.id == preferredDeviceId }
                    ?.let { recorder.setPreferredDevice(it) }
            }

            val buffer = ShortArray(minBuf / 2)
            val mainHandler = Handler(Looper.getMainLooper())

            suspendRunCatching {
                recorder.startRecording()
                while (isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                        val analysis = CameraAndSensorTelemetryEngine.detectClapOrVoiceActivity(slice)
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
