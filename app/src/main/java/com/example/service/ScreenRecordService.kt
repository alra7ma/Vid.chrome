package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.model.ScreenRecordAudioSource
import com.example.data.model.ScreenRecordConfig
import com.example.data.model.ScreenRecordResolution
import com.example.data.model.ScreenRecordSessionState
import com.example.data.model.ScreenRecordStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class ScreenRecordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val encoderSession = ScreenRecordEncoderSession(serviceScope, isRunning, isPaused)

    private var activeOutputFile: File? = null
    private var activeConfig = ScreenRecordConfig()
    private var timerJob: Job? = null
    private var activeProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ScreenRecordHelpers.createNotificationChannel(this)
        when (intent?.action) {
            ACTION_START -> handleStartIntent(intent)
            ACTION_PAUSE -> pauseCapture()
            ACTION_RESUME -> resumeCapture()
            ACTION_STOP -> stopCaptureAndSave()
        }
        return START_NOT_STICKY
    }

    private fun handleStartIntent(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val resOrdinal = intent.getIntExtra(EXTRA_RES_ORDINAL, ScreenRecordResolution.HD_720.ordinal)
        val fps = intent.getIntExtra(EXTRA_FPS, 30)
        val audioOrdinal = intent.getIntExtra(EXTRA_AUDIO_ORDINAL, ScreenRecordAudioSource.MICROPHONE.ordinal)
        val showHud = intent.getBooleanExtra(EXTRA_SHOW_HUD, true)

        val rawCfg = ScreenRecordConfig(
            resolution = ScreenRecordResolution.entries.getOrElse(resOrdinal) { ScreenRecordResolution.HD_720 },
            fps = fps.coerceIn(15, 60),
            audioSource = ScreenRecordAudioSource.entries.getOrElse(audioOrdinal) { ScreenRecordAudioSource.MICROPHONE },
            showFloatingHud = showHud
        )

        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val wantsMic = rawCfg.audioSource == ScreenRecordAudioSource.MICROPHONE ||
            rawCfg.audioSource == ScreenRecordAudioSource.MIC_AND_INTERNAL
        val cfg = if (wantsMic && !hasMicPerm) {
            rawCfg.copy(
                audioSource = if (rawCfg.audioSource == ScreenRecordAudioSource.MIC_AND_INTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ScreenRecordAudioSource.INTERNAL_SYSTEM
                } else {
                    ScreenRecordAudioSource.MUTE
                }
            )
        } else {
            rawCfg
        }

        val includeMicFgs = wantsMic && hasMicPerm
        startForegroundCompat(ScreenRecordHelpers.buildNotification(this, isPaused = false, elapsedMs = 0L), includeMicFgs)

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            _sessionState.update { it.copy(status = ScreenRecordStatus.ERROR, errorMessage = "لم يتم منح إذن تصوير الشاشة") }
            stopSelfSafely()
        } else {
            beginCapture(resultCode, resultData, cfg)
        }
    }

    private fun startForegroundCompat(notification: Notification, includeMicrophoneType: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (includeMicrophoneType && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(ScreenRecordHelpers.NOTIFICATION_ID, notification, types)
        } else {
            startForeground(ScreenRecordHelpers.NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginCapture(resultCode: Int, data: Intent, config: ScreenRecordConfig) {
        if (isRunning.get()) return
        activeConfig = config
        isPaused.set(false)

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { projectionManager.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            _sessionState.update { it.copy(status = ScreenRecordStatus.ERROR, errorMessage = "تعذر تشغيل جلسة MediaProjection") }
            stopSelfSafely()
            return
        }

        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                if (isRunning.get()) stopCaptureAndSave()
            }
        }
        activeProjection = projection
        projectionCallback = cb
        projection.registerCallback(cb, Handler(Looper.getMainLooper()))

        val (targetW, targetH, densityDpi) = ScreenRecordHelpers.resolveCaptureGeometry(this, config.resolution)
        val outDir = File(filesDir, "screen_records_staging").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(outDir, "ScreenRec_$stamp.mp4")
        activeOutputFile = outFile

        try {
            encoderSession.start(projection, targetW, targetH, densityDpi, config, outFile)
            _sessionState.value = ScreenRecordSessionState(status = ScreenRecordStatus.RECORDING, elapsedMs = 0L, config = config)
            startTimerLoop()
        } catch (t: Throwable) {
            _sessionState.update { it.copy(status = ScreenRecordStatus.ERROR, errorMessage = t.localizedMessage ?: "فشل تهيئة مسجل الشاشة") }
            unregisterProjectionCallback()
            encoderSession.cleanup()
            stopSelfSafely()
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive && isRunning.get()) {
                val activeMs = encoderSession.currentElapsedMs()
                _sessionState.update { it.copy(elapsedMs = activeMs) }
                getSystemService(NotificationManager::class.java)
                    .notify(ScreenRecordHelpers.NOTIFICATION_ID, ScreenRecordHelpers.buildNotification(this@ScreenRecordService, isPaused.get(), activeMs))
                delay(500L)
            }
        }
    }

    private fun pauseCapture() {
        if (!isRunning.get() || isPaused.get()) return
        encoderSession.markPaused()
        isPaused.set(true)
        _sessionState.update { it.copy(status = ScreenRecordStatus.PAUSED) }
        getSystemService(NotificationManager::class.java)
            .notify(ScreenRecordHelpers.NOTIFICATION_ID, ScreenRecordHelpers.buildNotification(this, isPaused = true, elapsedMs = _sessionState.value.elapsedMs))
    }

    private fun resumeCapture() {
        if (!isRunning.get() || !isPaused.get()) return
        encoderSession.markResumed()
        isPaused.set(false)
        _sessionState.update { it.copy(status = ScreenRecordStatus.RECORDING) }
        getSystemService(NotificationManager::class.java)
            .notify(ScreenRecordHelpers.NOTIFICATION_ID, ScreenRecordHelpers.buildNotification(this, isPaused = false, elapsedMs = _sessionState.value.elapsedMs))
    }

    private fun stopCaptureAndSave() {
        if (!isRunning.getAndSet(false)) {
            stopSelfSafely()
            return
        }
        _sessionState.update { it.copy(status = ScreenRecordStatus.SAVING) }
        serviceScope.launch {
            timerJob?.cancel()
            val savedFile = activeOutputFile
            unregisterProjectionCallback()
            encoderSession.signalStopAndCleanup()

            if (savedFile != null && savedFile.exists() && savedFile.length() > 1024L) {
                val mediaUri = ScreenRecordHelpers.publishToMediaStore(this@ScreenRecordService, savedFile)
                    ?: FileProvider.getUriForFile(this@ScreenRecordService, "${packageName}.fileprovider", savedFile)
                _sessionState.update {
                    it.copy(
                        status = ScreenRecordStatus.COMPLETED,
                        outputPath = savedFile.absolutePath,
                        outputUriString = mediaUri.toString(),
                        errorMessage = null
                    )
                }
            } else {
                _sessionState.update {
                    it.copy(status = ScreenRecordStatus.ERROR, errorMessage = "التسجيل قصير جداً أو لم تُحفظ بيانات الفيديو")
                }
            }
            stopSelfSafely()
        }
    }

    private fun unregisterProjectionCallback() {
        val proj = activeProjection
        val cb = projectionCallback
        if (proj != null && cb != null) {
            runCatching { proj.unregisterCallback(cb) }
        }
        projectionCallback = null
        activeProjection = null
    }

    private fun stopSelfSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isRunning.set(false)
        unregisterProjectionCallback()
        encoderSession.cleanup()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.aistudio.vidyohatek.SCREEN_REC_START"
        const val ACTION_PAUSE = "com.aistudio.vidyohatek.SCREEN_REC_PAUSE"
        const val ACTION_RESUME = "com.aistudio.vidyohatek.SCREEN_REC_RESUME"
        const val ACTION_STOP = "com.aistudio.vidyohatek.SCREEN_REC_STOP"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_RES_ORDINAL = "res_ordinal"
        const val EXTRA_FPS = "fps"
        const val EXTRA_AUDIO_ORDINAL = "audio_ordinal"
        const val EXTRA_SHOW_HUD = "show_hud"

        private val _sessionState = MutableStateFlow(ScreenRecordSessionState())
        val sessionState: StateFlow<ScreenRecordSessionState> = _sessionState.asStateFlow()

        fun sendCommand(context: Context, action: String) {
            val cur = _sessionState.value.status
            if (cur != ScreenRecordStatus.RECORDING && cur != ScreenRecordStatus.PAUSED) return
            val intent = Intent(context, ScreenRecordService::class.java).setAction(action)
            runCatching { context.startService(intent) }
        }

        fun resetCompletedState() {
            _sessionState.update {
                if (it.status == ScreenRecordStatus.COMPLETED || it.status == ScreenRecordStatus.ERROR) {
                    ScreenRecordSessionState(config = it.config)
                } else it
            }
        }
    }
}
