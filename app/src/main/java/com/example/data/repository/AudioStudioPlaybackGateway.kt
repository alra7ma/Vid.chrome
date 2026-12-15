package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.ArabicTtsSynthesizer
import com.example.data.local.audio.StudioVoiceRecorder
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.RecorderTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

class AudioStudioPlaybackGateway(context: Context) {
    private val appContext = context.applicationContext

    private val voiceRecorder = StudioVoiceRecorder(appContext)
    private val ttsSynthesizer = ArabicTtsSynthesizer(appContext)
    private var previewWavFile: File? = null

    val recorderTelemetry: StateFlow<RecorderTelemetry> = voiceRecorder.telemetry

    fun createPreviewPlayer(): ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            true
        )
        .build()

    fun createVoiceoverPlayer(): ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            false
        )
        .build()

    suspend fun writePreviewWavUri(buffer: PcmAudioBuffer): Uri {
        val wavFile = withContext(Dispatchers.IO) {
            previewWavFile?.delete()
            val f = File(appContext.cacheDir, "studio_preview_${System.currentTimeMillis()}.wav")
            AudioCodecAndTagEngine.writeWavPcm16(buffer, f)
            f
        }
        previewWavFile = wavFile
        return Uri.fromFile(wavFile)
    }

    fun startRecording(scope: CoroutineScope, cleanMode: Boolean): Result<Unit> =
        voiceRecorder.startRecording(scope, cleanMode)

    fun pauseRecording() = voiceRecorder.pauseRecording()
    fun resumeRecording() = voiceRecorder.resumeRecording()
    fun setLiveCleanEnabled(enabled: Boolean) = voiceRecorder.setLiveCleanEnabled(enabled)
    fun stopAndBuildBuffer(): PcmAudioBuffer? = voiceRecorder.stopAndBuildBuffer()

    suspend fun speakTtsPreview(text: String, rate: Float, pitch: Float): Boolean =
        ttsSynthesizer.speakPreview(text, rate, pitch)

    suspend fun synthesizeTtsToBuffer(text: String, rate: Float, pitch: Float): Result<PcmAudioBuffer> =
        ttsSynthesizer.synthesizeToBuffer(text, rate, pitch)

    fun release() {
        voiceRecorder.release()
        ttsSynthesizer.release()
        previewWavFile?.delete()
        previewWavFile = null
    }
}
