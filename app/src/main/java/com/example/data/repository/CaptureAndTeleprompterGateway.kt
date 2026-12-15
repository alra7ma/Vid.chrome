package com.example.data.repository

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.local.stage10.CameraAndSensorTelemetryEngine
import com.example.data.model.AudioInputDeviceOption
import com.example.data.model.HorizonTiltState
import com.example.data.model.ScreenRecordConfig
import com.example.data.model.VoiceTriggerResult
import com.example.service.ScreenRecordService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class CaptureAndTeleprompterGateway(context: Context) {
    private val appContext = context.applicationContext
    private val voiceMonitor = CameraAndSensorTelemetryEngine.createVoiceMonitor(appContext)
    private var speechRecognizer: SpeechRecognizer? = null

    fun createPrompterTakeFile(): File {
        val outDir = File(appContext.filesDir, "prompter_raw_takes").apply { mkdirs() }
        return File(outDir, "Take_${System.currentTimeMillis()}.mp4")
    }

    fun createReactionCameraFile(): File =
        File(appContext.cacheDir, "ReactionCam_${System.currentTimeMillis()}.mp4")

    suspend fun publishMp4ToMediaStore(file: File): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Teleprompter")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { inp -> inp.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        }.getOrNull()
    }

    fun startScreenRecording(resultCode: Int, data: Intent?, cfg: ScreenRecordConfig): Boolean {
        if (resultCode != Activity.RESULT_OK || data == null) return false
        val svcIntent = Intent(appContext, ScreenRecordService::class.java).apply {
            action = ScreenRecordService.ACTION_START
            putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenRecordService.EXTRA_RES_ORDINAL, cfg.resolution.ordinal)
            putExtra(ScreenRecordService.EXTRA_FPS, cfg.fps)
            putExtra(ScreenRecordService.EXTRA_AUDIO_ORDINAL, cfg.audioSource.ordinal)
            putExtra(ScreenRecordService.EXTRA_SHOW_HUD, cfg.showFloatingHud)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(svcIntent)
        } else {
            appContext.startService(svcIntent)
        }
        return true
    }

    fun pauseScreenRecording() = ScreenRecordService.sendCommand(appContext, ScreenRecordService.ACTION_PAUSE)
    fun resumeScreenRecording() = ScreenRecordService.sendCommand(appContext, ScreenRecordService.ACTION_RESUME)
    fun stopScreenRecording() = ScreenRecordService.sendCommand(appContext, ScreenRecordService.ACTION_STOP)

    fun listInputAudioDevices(): List<AudioInputDeviceOption> =
        CameraAndSensorTelemetryEngine.listInputAudioDevices(appContext)

    fun observeHorizonTilt(): Flow<HorizonTiltState> =
        CameraAndSensorTelemetryEngine.observeHorizonTilt(appContext)

    suspend fun playClapperboard1KhzBeep() {
        CameraAndSensorTelemetryEngine.playClapperboard1KhzBeep()
    }

    fun startVoiceMonitor(
        scope: CoroutineScope,
        preferredDeviceId: Int?,
        onResult: (VoiceTriggerResult) -> Unit,
        onClapDetected: () -> Unit
    ) {
        voiceMonitor.start(scope, preferredDeviceId, onResult, onClapDetected)
    }

    fun stopVoiceMonitor() {
        voiceMonitor.stop()
    }

    fun startArabicDictation(
        onReady: () -> Unit,
        onEnd: () -> Unit,
        onError: (Int) -> Unit,
        onResult: (String) -> Unit
    ): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) return false
        runCatching { speechRecognizer?.destroy() }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onReady()
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = onEnd()
            override fun onError(error: Int) = onError(error)
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                onResult(spoken)
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
        }
        recognizer.startListening(intent)
        return true
    }

    fun stopArabicDictation() {
        runCatching { speechRecognizer?.stopListening() }
    }

    fun release() {
        voiceMonitor.stop()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }
}
