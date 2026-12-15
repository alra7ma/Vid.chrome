package com.example.feature.audio

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.model.AudioAnalysisSummary
import com.example.data.model.DspChainConfig
import com.example.data.model.PcmAudioBuffer
import com.example.data.repository.AudioStudioGateway
import com.example.data.repository.AudioStudioPlaybackGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class AudioStudioPlaybackDelegate(
    private val audioGateway: AudioStudioGateway,
    private val playbackGateway: AudioStudioPlaybackGateway,
    private val dspOps: AudioDspOperationsHelper,
    private val uiState: MutableStateFlow<AudioStudioUiState>,
    private val scope: CoroutineScope,
    private val onBufferLoaded: suspend (PcmAudioBuffer, String, String, Boolean) -> Unit
) {
    private var meterJob: Job? = null

    val previewPlayer: ExoPlayer = playbackGateway.createPreviewPlayer()
    val voiceoverPlayer: ExoPlayer = playbackGateway.createVoiceoverPlayer()

    private val previewListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startLiveMeterLoop() else stopLiveMeterLoop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                uiState.update { it.copy(isPlaying = false, playbackPositionMs = 0L) }
                previewPlayer.seekTo(0L)
                previewPlayer.pause()
            }
        }
    }

    init {
        previewPlayer.addListener(previewListener)
        scope.launch {
            playbackGateway.recorderTelemetry.collect { tele ->
                uiState.update { it.copy(recorderTelemetry = tele) }
            }
        }
    }

    suspend fun preparePreviewPlayer(buffer: PcmAudioBuffer) {
        val wavUri = playbackGateway.writePreviewWavUri(buffer)
        previewPlayer.stop()
        previewPlayer.setMediaItem(MediaItem.fromUri(wavUri))
        previewPlayer.prepare()
    }

    fun togglePlayPause() {
        if (previewPlayer.isPlaying) {
            previewPlayer.pause()
        } else if (previewPlayer.mediaItemCount == 0) {
            val buf = dspOps.processedPcmBuffer ?: return
            scope.launch {
                preparePreviewPlayer(buf)
                previewPlayer.play()
            }
        } else {
            previewPlayer.play()
        }
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, uiState.value.playbackDurationMs.coerceAtLeast(1L))
        previewPlayer.seekTo(clamped)
        uiState.update { it.copy(playbackPositionMs = clamped) }
        updateSpectrumForTimestamp(clamped)
    }

    fun setRecorderLiveClean(enabled: Boolean) = playbackGateway.setLiveCleanEnabled(enabled)

    fun startStandaloneRecording() {
        playbackGateway.startRecording(scope, uiState.value.recorderTelemetry.liveCleanEnabled)
            .onFailure { err -> uiState.update { it.copy(statusMessage = err.message ?: "تعذر بدء التسجيل الصوتي") } }
    }

    fun toggleRecorderPause() {
        if (playbackGateway.recorderTelemetry.value.isPaused) playbackGateway.resumeRecording()
        else playbackGateway.pauseRecording()
    }

    fun stopRecordingAndLoadToStudio() {
        val recorded = playbackGateway.stopAndBuildBuffer() ?: run {
            uiState.update { it.copy(statusMessage = "التسجيل قصير جداً أو فارغ") }
            return
        }
        scope.launch {
            onBufferLoaded(recorded, "تسجيل_استوديو_${System.currentTimeMillis() % 10000}", "", true)
            uiState.update { it.copy(statusMessage = "تم إنهاء التسجيل وتحميله للاستوديو (${recorded.durationMs / 1000}ث)") }
        }
    }

    fun selectVoiceoverVideo(uriString: String) {
        if (uriString.isBlank()) return
        val name = audioGateway.resolveDisplayName(uriString)
        voiceoverPlayer.setMediaItem(MediaItem.fromUri(uriString))
        voiceoverPlayer.prepare()
        uiState.update {
            it.copy(
                voiceoverVideoUri = uriString,
                voiceoverVideoTitle = name,
                statusMessage = "تم تجهيز الفيديو للدبلجة المتزامنة: $name"
            )
        }
    }

    fun startSyncedVideoDubbing() {
        if (uiState.value.voiceoverVideoUri.isBlank()) {
            uiState.update { it.copy(statusMessage = "اختر فيديو للدبلجة المتزامنة أولاً") }
            return
        }
        playbackGateway.startRecording(scope, uiState.value.recorderTelemetry.liveCleanEnabled)
            .onSuccess {
                voiceoverPlayer.seekTo(0L)
                voiceoverPlayer.volume = if (uiState.value.muteVideoDuringDubbing) 0f else 0.7f
                voiceoverPlayer.play()
                uiState.update { it.copy(isDubbingRecording = true) }
            }.onFailure { err ->
                uiState.update { it.copy(statusMessage = err.message ?: "تعذر بدء الدبلجة الصوتية") }
            }
    }

    fun stopSyncedVideoDubbing() {
        voiceoverPlayer.pause()
        val voice = playbackGateway.stopAndBuildBuffer()
        val videoUri = uiState.value.voiceoverVideoUri
        val mixOrig = uiState.value.mixVideoOriginalAudio
        uiState.update { it.copy(isDubbingRecording = false) }
        if (voice == null) {
            uiState.update { it.copy(statusMessage = "لم يتم التقاط صوت دبلجة كافٍ") }
            return
        }
        scope.launch {
            uiState.update { it.copy(busyMessage = "جاري مزج التعليق الصوتي مع الفيديو...") }
            val orig = if (mixOrig && videoUri.isNotBlank()) audioGateway.decodeUriToPcm(videoUri, 180_000L).getOrNull() else null
            val finalPcm = if (orig != null) dspOps.mixDubbing(voice, orig) else voice
            onBufferLoaded(finalPcm, "دبلجة_${uiState.value.voiceoverVideoTitle.substringBeforeLast('.')}", "", true)
            uiState.update { it.copy(busyMessage = null, statusMessage = "تم إنهاء الدبلجة المتزامنة وتحميل الناتج للاستوديو!") }
        }
    }

    fun previewArabicTts() {
        val st = uiState.value
        scope.launch {
            if (!playbackGateway.speakTtsPreview(st.ttsText, st.ttsRate, st.ttsPitch)) {
                uiState.update { it.copy(statusMessage = "محرك القارئ الآلي TTS غير متاح أو النص فارغ") }
            }
        }
    }

    fun synthesizeTtsToStudio() {
        val st = uiState.value
        scope.launch {
            uiState.update { it.copy(busyMessage = "جاري تحويل النص العربي إلى ملف صوتي PCM...") }
            playbackGateway.synthesizeTtsToBuffer(st.ttsText, st.ttsRate, st.ttsPitch).onSuccess { pcm ->
                onBufferLoaded(pcm, "قراءة_آلية_TTS", "", true)
                uiState.update { it.copy(busyMessage = null, statusMessage = "تم توليد صوت القارئ الآلي وتحميله للمعالجة والتصدير!") }
            }.onFailure { err ->
                uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر توليد الصوت من النص") }
            }
        }
    }

    private fun startLiveMeterLoop() {
        meterJob?.cancel()
        meterJob = scope.launch {
            while (isActive && previewPlayer.isPlaying) {
                val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
                uiState.update { it.copy(playbackPositionMs = pos) }
                updateSpectrumForTimestamp(pos)
                delay(50L)
            }
        }
    }

    private fun stopLiveMeterLoop() {
        meterJob?.cancel()
        meterJob = null
    }

    fun updateSpectrumForTimestamp(posMs: Long) {
        val (bands, dbfs) = dspOps.computeLiveMeter(posMs) ?: return
        uiState.update { it.copy(liveSpectrum32 = bands, liveDbfs = dbfs) }
    }

    fun generateProceduralAndLoad() {
        val st = uiState.value
        scope.launch {
            uiState.update { it.copy(busyMessage = "جاري توليد ${st.proceduralType.labelAr}...") }
            val pcm = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.example.data.local.audio.AudioSynthesizerEngine.generateProceduralSound(
                    st.proceduralType, st.proceduralDurationSec * 1000L, st.proceduralBpm, 44100
                )
            }
            onBufferLoaded(pcm, st.proceduralType.labelAr, "", true)
            uiState.update { it.copy(busyMessage = null, statusMessage = "تم توليد \"${st.proceduralType.labelAr}\" بنجاح!") }
        }
    }

    fun triggerBuiltInSfx(sfx: com.example.data.model.BuiltInSfxType, addToJoinQueueToo: Boolean) {
        scope.launch {
            val sfxPcm = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.example.data.local.audio.AudioSynthesizerEngine.generateBuiltInSfx(sfx, 44100)
            }
            if (addToJoinQueueToo) {
                val item = dspOps.cacheTrackBuffer(sfxPcm, sfx.labelAr, "")
                uiState.update { it.copy(joinQueue = it.joinQueue + item, statusMessage = "تمت إضافة مؤثر \"${sfx.labelAr}\" إلى طابور الدمج") }
            } else {
                onBufferLoaded(sfxPcm, sfx.labelAr, "", true)
                previewPlayer.play()
            }
        }
    }

    fun release() {
        stopLiveMeterLoop()
        previewPlayer.removeListener(previewListener)
        previewPlayer.release()
        voiceoverPlayer.release()
        playbackGateway.release()
    }
}
