package com.example.service

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.stage10.ScreenRecordAudioSource
import com.example.data.stage10.ScreenRecordConfig
import com.example.data.stage10.ScreenRecordResolution
import com.example.data.stage10.ScreenRecordSessionState
import com.example.data.stage10.ScreenRecordStatus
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
import kotlin.math.roundToInt

/**
 * Stage 10 Screen Recorder Foreground Service using MediaProjection + Hardware H.264 MediaCodec +
 * VirtualDisplay + AudioPlaybackCaptureConfiguration (API 29+) / Microphone + MediaMuxer.
 * Supports genuine Pause/Resume across all modes and publishes to Movies/Vidyohatek/ScreenRecords.
 */
class ScreenRecordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var videoEncoder: MediaCodec? = null
    private var videoInputSurface: Surface? = null
    private var audioEncoder: MediaCodec? = null
    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null

    private var muxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()

    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private var pauseOffsetUs = 0L
    private var pauseStartedNs = 0L
    private var baseStartNs = 0L
    private var activeOutputFile: File? = null
    private var activeConfig = ScreenRecordConfig()
    private var timerJob: Job? = null
    private var videoDrainJob: Job? = null
    private var audioCaptureJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        when (intent?.action) {
            ACTION_START -> {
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

                val cfg = ScreenRecordConfig(
                    resolution = ScreenRecordResolution.entries.getOrElse(resOrdinal) { ScreenRecordResolution.HD_720 },
                    fps = fps.coerceIn(15, 60),
                    audioSource = ScreenRecordAudioSource.entries.getOrElse(audioOrdinal) { ScreenRecordAudioSource.MICROPHONE },
                    showFloatingHud = showHud
                )

                val needsMic = cfg.audioSource == ScreenRecordAudioSource.MICROPHONE ||
                    cfg.audioSource == ScreenRecordAudioSource.MIC_AND_INTERNAL
                startForegroundCompat(buildNotification(isPaused = false, elapsedMs = 0L), needsMic)

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    _sessionState.update {
                        it.copy(status = ScreenRecordStatus.ERROR, errorMessage = "لم يتم منح إذن تصوير الشاشة")
                    }
                    stopSelfSafely()
                } else {
                    beginCapture(resultCode, resultData, cfg)
                }
            }
            ACTION_PAUSE -> pauseCapture()
            ACTION_RESUME -> resumeCapture()
            ACTION_STOP -> stopCaptureAndSave()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification, includeMicrophoneType: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (includeMicrophoneType && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFICATION_ID, notification, types)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginCapture(resultCode: Int, data: Intent, config: ScreenRecordConfig) {
        if (isRunning.get()) return
        activeConfig = config
        isPaused.set(false)
        pauseOffsetUs = 0L
        pauseStartedNs = 0L
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { projectionManager.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            _sessionState.update {
                it.copy(status = ScreenRecordStatus.ERROR, errorMessage = "تعذر تشغيل جلسة MediaProjection")
            }
            stopSelfSafely()
            return
        }
        mediaProjection = projection

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (isRunning.get()) {
                    stopCaptureAndSave()
                }
            }
        }, Handler(Looper.getMainLooper()))

        val (targetW, targetH, densityDpi) = resolveCaptureGeometry(config.resolution)
        val outDir = File(filesDir, "screen_records_staging").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(outDir, "ScreenRec_$stamp.mp4")
        activeOutputFile = outFile

        try {
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, config.resolution.bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val vEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = vEncoder.createInputSurface()
            vEncoder.start()
            videoEncoder = vEncoder
            videoInputSurface = surface

            val hasAudio = config.audioSource != ScreenRecordAudioSource.MUTE &&
                !(config.audioSource == ScreenRecordAudioSource.INTERNAL_SYSTEM && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            if (hasAudio) {
                setupAudioCapture(projection, config.audioSource)
            }

            virtualDisplay = projection.createVirtualDisplay(
                "VidyohatekScreenRec",
                targetW,
                targetH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null
            )

            baseStartNs = System.nanoTime()
            isRunning.set(true)
            _sessionState.value = ScreenRecordSessionState(
                status = ScreenRecordStatus.RECORDING,
                elapsedMs = 0L,
                config = config
            )

            startMuxerLoops(hasAudio)
            startTimerLoop()
        } catch (t: Throwable) {
            _sessionState.update {
                it.copy(
                    status = ScreenRecordStatus.ERROR,
                    errorMessage = t.localizedMessage ?: "فشل تهيئة مسجل الشاشة"
                )
            }
            cleanupResources()
            stopSelfSafely()
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioCapture(projection: MediaProjection, source: ScreenRecordAudioSource) {
        val sampleRate = 44100
        val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aEnc.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aEnc.start()
        audioEncoder = aEnc

        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        if (source == ScreenRecordAudioSource.MICROPHONE || source == ScreenRecordAudioSource.MIC_AND_INTERNAL) {
            micRecord = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                ).apply { startRecording() }
            }.getOrNull()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (source == ScreenRecordAudioSource.INTERNAL_SYSTEM || source == ScreenRecordAudioSource.MIC_AND_INTERNAL)
        ) {
            val captureCfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val fmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            internalRecord = runCatching {
                AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 2)
                    .setAudioPlaybackCaptureConfig(captureCfg)
                    .build().apply { startRecording() }
            }.getOrNull()
        }
    }

    private fun startMuxerLoops(expectAudioTrack: Boolean) {
        val vEnc = videoEncoder ?: return
        videoDrainJob = serviceScope.launch {
            val bufferInfo = MediaCodec.BufferInfo()
            while (isActive && isRunning.get()) {
                val outIdx = vEnc.dequeueOutputBuffer(bufferInfo, 12_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (videoTrackIndex == -1) {
                                videoTrackIndex = muxer?.addTrack(vEnc.outputFormat) ?: -1
                            }
                            maybeStartMuxerLocked(expectAudioTrack)
                        }
                    }
                    outIdx >= 0 -> {
                        val encodedBuf = vEnc.getOutputBuffer(outIdx)
                        if (encodedBuf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                            if (!isPaused.get()) {
                                synchronized(muxerLock) {
                                    if (muxerStarted && videoTrackIndex >= 0) {
                                        encodedBuf.position(bufferInfo.offset)
                                        encodedBuf.limit(bufferInfo.offset + bufferInfo.size)
                                        val ptsUs = ((System.nanoTime() - baseStartNs) / 1000L - pauseOffsetUs)
                                            .coerceAtLeast(0L)
                                        bufferInfo.presentationTimeUs = ptsUs
                                        muxer?.writeSampleData(videoTrackIndex, encodedBuf, bufferInfo)
                                    }
                                }
                            }
                        }
                        vEnc.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        }

        val aEnc = audioEncoder
        if (expectAudioTrack && aEnc != null) {
            audioCaptureJob = serviceScope.launch {
                val pcmChunk = ShortArray(1024)
                val internalChunk = ShortArray(1024)
                val byteChunk = ByteArray(pcmChunk.size * 2)
                val outInfo = MediaCodec.BufferInfo()
                var totalSamplesEncoded = 0L

                while (isActive && isRunning.get()) {
                    if (isPaused.get()) {
                        delay(40)
                        continue
                    }

                    val micCount = micRecord?.read(pcmChunk, 0, pcmChunk.size) ?: 0
                    val intCount = internalRecord?.read(internalChunk, 0, internalChunk.size) ?: 0
                    val count = maxOf(micCount, intCount)

                    if (count > 0) {
                        for (i in 0 until count) {
                            val m = if (i < micCount) pcmChunk[i].toInt() else 0
                            val s = if (i < intCount) internalChunk[i].toInt() else 0
                            val mixed = when {
                                micCount > 0 && intCount > 0 -> ((m + s) * 0.7f).roundToInt()
                                intCount > 0 -> s
                                else -> m
                            }.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            byteChunk[i * 2] = (mixed and 0xFF).toByte()
                            byteChunk[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
                        }

                        val inIdx = aEnc.dequeueInputBuffer(8_000L)
                        if (inIdx >= 0) {
                            val inBuf = aEnc.getInputBuffer(inIdx)
                            inBuf?.clear()
                            inBuf?.put(byteChunk, 0, count * 2)
                            val ptsUs = (totalSamplesEncoded * 1_000_000L) / 44100L
                            aEnc.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            totalSamplesEncoded += count
                        }
                    } else {
                        delay(10)
                    }

                    while (true) {
                        val outIdx = aEnc.dequeueOutputBuffer(outInfo, 0L)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                synchronized(muxerLock) {
                                    if (audioTrackIndex == -1) {
                                        audioTrackIndex = muxer?.addTrack(aEnc.outputFormat) ?: -1
                                    }
                                    maybeStartMuxerLocked(expectAudioTrack)
                                }
                            }
                            outIdx >= 0 -> {
                                val outBuf = aEnc.getOutputBuffer(outIdx)
                                if (outBuf != null && (outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && outInfo.size > 0) {
                                    synchronized(muxerLock) {
                                        if (muxerStarted && audioTrackIndex >= 0) {
                                            outBuf.position(outInfo.offset)
                                            outBuf.limit(outInfo.offset + outInfo.size)
                                            muxer?.writeSampleData(audioTrackIndex, outBuf, outInfo)
                                        }
                                    }
                                }
                                aEnc.releaseOutputBuffer(outIdx, false)
                            }
                            else -> break
                        }
                    }
                }
            }
        }
    }

    private fun maybeStartMuxerLocked(expectAudioTrack: Boolean) {
        if (muxerStarted) return
        val ready = if (expectAudioTrack) {
            videoTrackIndex >= 0 && audioTrackIndex >= 0
        } else {
            videoTrackIndex >= 0
        }
        if (ready) {
            muxer?.start()
            muxerStarted = true
        }
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive && isRunning.get()) {
                val activeMs = if (isPaused.get()) {
                    ((pauseStartedNs - baseStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
                } else {
                    ((System.nanoTime() - baseStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
                }
                _sessionState.update { it.copy(elapsedMs = activeMs) }
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification(isPaused.get(), activeMs))
                delay(500L)
            }
        }
    }

    private fun pauseCapture() {
        if (!isRunning.get() || isPaused.get()) return
        pauseStartedNs = System.nanoTime()
        isPaused.set(true)
        _sessionState.update { it.copy(status = ScreenRecordStatus.PAUSED) }
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(isPaused = true, elapsedMs = _sessionState.value.elapsedMs))
    }

    private fun resumeCapture() {
        if (!isRunning.get() || !isPaused.get()) return
        if (pauseStartedNs > 0L) {
            pauseOffsetUs += (System.nanoTime() - pauseStartedNs) / 1000L
        }
        isPaused.set(false)
        _sessionState.update { it.copy(status = ScreenRecordStatus.RECORDING) }
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(isPaused = false, elapsedMs = _sessionState.value.elapsedMs))
    }

    private fun stopCaptureAndSave() {
        if (!isRunning.getAndSet(false)) {
            stopSelfSafely()
            return
        }
        _sessionState.update { it.copy(status = ScreenRecordStatus.SAVING) }
        serviceScope.launch {
            runCatching { videoEncoder?.signalEndOfInputStream() }
            delay(250)
            timerJob?.cancel()
            videoDrainJob?.cancel()
            audioCaptureJob?.cancel()

            val savedFile = activeOutputFile
            cleanupResources()

            if (savedFile != null && savedFile.exists() && savedFile.length() > 1024L) {
                val mediaUri = publishToMediaStore(savedFile) ?: Uri.fromFile(savedFile)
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
                    it.copy(
                        status = ScreenRecordStatus.ERROR,
                        errorMessage = "التسجيل قصير جداً أو لم تُحفظ بيانات الفيديو"
                    )
                }
            }
            stopSelfSafely()
        }
    }

    private fun publishToMediaStore(file: File): Uri? {
        return runCatching {
            val resolver = contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/ScreenRecords")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { inp -> inp.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            uri
        }.getOrNull()
    }

    private fun resolveCaptureGeometry(res: ScreenRecordResolution): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.densityDpi
        val (screenW, screenH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(480) to bounds.height().coerceAtLeast(640)
        } else {
            resources.displayMetrics.widthPixels.coerceAtLeast(480) to
                resources.displayMetrics.heightPixels.coerceAtLeast(640)
        }
        val aspect = screenH.toFloat() / screenW.toFloat()
        val wRaw = when (res) {
            ScreenRecordResolution.HD_720 -> 720
            ScreenRecordResolution.FHD_1080 -> 1080
            ScreenRecordResolution.NATIVE -> screenW.coerceAtMost(1440)
        }
        val w = (wRaw / 16) * 16
        val h = (((w * aspect).roundToInt()) / 16) * 16
        return Triple(w.coerceAtLeast(360), h.coerceAtLeast(480), density)
    }

    private fun cleanupResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { micRecord?.stop() }
        runCatching { micRecord?.release() }
        micRecord = null

        runCatching { internalRecord?.stop() }
        runCatching { internalRecord?.release() }
        internalRecord = null

        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null
        runCatching { videoInputSurface?.release() }
        videoInputSurface = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
        }

        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }

    private fun stopSelfSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isRunning.set(false)
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(isPaused: Boolean, elapsedMs: Long): Notification {
        val sec = (elapsedMs / 1000L).toInt()
        val mm = sec / 60
        val ss = sec % 60
        val clock = String.format(Locale.US, "%02d:%02d", mm, ss)

        val openAppIntent = PendingIntent.getActivity(
            this,
            30,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            31,
            Intent(this, ScreenRecordService::class.java).apply {
                action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            32,
            Intent(this, ScreenRecordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shortcut_gallery)
            .setContentTitle(if (isPaused) "تسجيل الشاشة متوقف مؤقتاً ($clock)" else "جاري تسجيل الشاشة ($clock)")
            .setContentText("انقر لإدارة التسجيل أو الحفظ مباشرة في المحرر")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (isPaused) "استئناف" else "إيقاف مؤقت", toggleIntent)
            .addAction(0, "إنهاء وحفظ", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "مسجل الشاشة الاحترافي",
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(ch)
        }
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

        private const val CHANNEL_ID = "vidyohatek_screen_recorder"
        private const val NOTIFICATION_ID = 2010

        private val _sessionState = MutableStateFlow(ScreenRecordSessionState())
        val sessionState: StateFlow<ScreenRecordSessionState> = _sessionState.asStateFlow()

        fun sendCommand(context: Context, action: String) {
            val intent = Intent(context, ScreenRecordService::class.java).setAction(action)
            context.startService(intent)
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
