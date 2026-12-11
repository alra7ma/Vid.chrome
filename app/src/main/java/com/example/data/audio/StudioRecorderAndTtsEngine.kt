package com.example.data.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class RecorderTelemetry(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val liveDbfs: Float = -60f,
    val peakDbfs: Float = -60f,
    val liveSpectrum32: List<Float> = List(32) { 0f },
    val liveWaveformSamples: List<Float> = emptyList(),
    val liveCleanEnabled: Boolean = true
)

class StudioVoiceRecorder(private val context: Context) {

    private val _telemetry = MutableStateFlow(RecorderTelemetry())
    val telemetry: StateFlow<RecorderTelemetry> = _telemetry.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private var pcmAccumulator = ByteArrayOutputStream()
    private val sampleRate = 44100
    @Volatile
    private var paused = false
    @Volatile
    private var liveClean = true

    fun setLiveCleanEnabled(enabled: Boolean) {
        liveClean = enabled
        _telemetry.value = _telemetry.value.copy(liveCleanEnabled = enabled)
    }

    @SuppressLint("MissingPermission")
    fun startRecording(scope: CoroutineScope, cleanMode: Boolean): Result<Unit> {
        stopInternal()
        liveClean = cleanMode
        paused = false
        pcmAccumulator = ByteArrayOutputStream()

        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        return runCatching {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                throw IllegalStateException("تعذر تهيئة الميكروفون — تحقق من صلاحية التسجيل")
            }
            audioRecord = rec
            rec.startRecording()
            _telemetry.value = RecorderTelemetry(
                isRecording = true,
                isPaused = false,
                liveCleanEnabled = cleanMode
            )

            captureJob = scope.launch(Dispatchers.IO) {
                val readShorts = ShortArray(1024)
                val byteChunk = ByteBuffer.allocate(readShorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                val rollingWave = ArrayList<Float>(80)
                var prevX = 0f
                var prevY = 0f
                var peakHeldDb = -60f
                var totalFrames = 0L

                while (isActive && audioRecord != null) {
                    val count = rec.read(readShorts, 0, readShorts.size)
                    if (count > 0 && !paused) {
                        val floatWin = FloatArray(count)
                        var sqSum = 0.0
                        byteChunk.clear()
                        for (i in 0 until count) {
                            var s = readShorts[i] / 32768f
                            if (liveClean) {
                                // Lightweight 85Hz DC/rumble high-pass + soft noise gate
                                val y = 0.988f * (prevY + s - prevX)
                                prevX = s
                                prevY = y
                                s = if (abs(y) < 0.008f) y * 0.25f else y
                            }
                            floatWin[i] = s.coerceIn(-1f, 1f)
                            sqSum += floatWin[i] * floatWin[i]
                            val outShort = (floatWin[i] * 32767f).toInt().toShort()
                            byteChunk.putShort(outShort)
                        }
                        synchronized(pcmAccumulator) {
                            pcmAccumulator.write(byteChunk.array(), 0, byteChunk.position())
                        }

                        totalFrames += count
                        val rms = sqrt(sqSum / count.coerceAtLeast(1)).toFloat()
                        val db = if (rms > 1e-5f) (20f * log10(rms)).coerceIn(-60f, 0f) else -60f
                        peakHeldDb = max(peakHeldDb * 0.96f + db * 0.04f, db)
                        val spec = AudioFftAndAnalysisEngine.compute32BandFromRawPcm(floatWin, sampleRate)
                        if (rollingWave.size >= 70) rollingWave.removeAt(0)
                        rollingWave += (rms * 3.2f).coerceIn(0.03f, 1f)

                        _telemetry.value = RecorderTelemetry(
                            isRecording = true,
                            isPaused = false,
                            elapsedMs = (totalFrames * 1000L) / sampleRate,
                            liveDbfs = db,
                            peakDbfs = peakHeldDb,
                            liveSpectrum32 = spec,
                            liveWaveformSamples = rollingWave.toList(),
                            liveCleanEnabled = liveClean
                        )
                    }
                }
            }
        }
    }

    fun togglePause() {
        paused = !paused
        _telemetry.value = _telemetry.value.copy(isPaused = paused)
    }

    fun stopAndBuildBuffer(): PcmAudioBuffer? {
        stopInternal()
        val raw = synchronized(pcmAccumulator) { pcmAccumulator.toByteArray() }
        if (raw.size < 200) return null
        val sb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val n = sb.remaining()
        val left = FloatArray(n)
        for (i in 0 until n) {
            left[i] = sb.get() / 32768f
        }
        return PcmAudioBuffer(left, left.copyOf(), sampleRate, 2)
    }

    fun release() {
        stopInternal()
    }

    private fun stopInternal() {
        captureJob?.cancel()
        captureJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        _telemetry.value = RecorderTelemetry(liveCleanEnabled = liveClean)
    }
}

class ArabicTtsSynthesizer(private val context: Context) {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    suspend fun ensureInitialized(): Boolean = suspendCancellableCoroutine { cont ->
        if (ready && tts != null) {
            if (cont.isActive) cont.resume(true)
            return@suspendCancellableCoroutine
        }
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                val res = instance?.setLanguage(Locale("ar", "SA"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    instance?.setLanguage(Locale.US)
                }
            }
            ready = ok
            if (cont.isActive) cont.resume(ok)
        }
        tts = instance
    }

    suspend fun speakPreview(text: String, rate: Float = 1.0f, pitch: Float = 1.0f): Boolean {
        if (text.isBlank()) return false
        if (!ensureInitialized()) return false
        tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        tts?.setPitch(pitch.coerceIn(0.6f, 1.5f))
        val id = "prev_${UUID.randomUUID()}"
        return tts?.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    /**
     * Synthesizes [text] into a WAV file and decodes it to [PcmAudioBuffer] for direct studio editing.
     */
    suspend fun synthesizeToBuffer(
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f
    ): Result<PcmAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = text.trim()
            require(cleaned.isNotBlank()) { "يرجى كتابة النص لتحويله إلى صوت" }
            if (!ensureInitialized()) {
                throw IllegalStateException("محرك القارئ الآلي (TTS) غير متاح على الجهاز")
            }
            val engine = tts ?: throw IllegalStateException("TTS غير مهيأ")
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            engine.setPitch(pitch.coerceIn(0.6f, 1.5f))

            val outWav = File(context.cacheDir, "tts_${System.currentTimeMillis()}.wav")
            val uttId = "tts_${UUID.randomUUID()}"

            val ok = suspendCancellableCoroutine<Boolean> { cont ->
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == uttId && cont.isActive) cont.resume(true)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == uttId && cont.isActive) cont.resume(false)
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == uttId && cont.isActive) cont.resume(false)
                    }
                })
                val res = engine.synthesizeToFile(cleaned, Bundle(), outWav, uttId)
                if (res != TextToSpeech.SUCCESS && cont.isActive) {
                    cont.resume(false)
                }
            }

            if (!ok || !outWav.exists() || outWav.length() < 44L) {
                outWav.delete()
                throw IllegalStateException("تعذر توليد الصوت عبر القارئ الآلي")
            }
            val buf = AudioCodecAndTagEngine.readWavPcm16(outWav)
            outWav.delete()
            buf
        }
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
    }
}
