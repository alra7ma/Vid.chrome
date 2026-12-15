package com.example.feature.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.AbLoopBookmarkDao
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.db.VideoBookmarkDao
import com.example.data.local.player.AudioFxController
import com.example.data.local.player.ClipAndGifExporter
import com.example.data.local.player.FrameColorEngine
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.EqPreset
import com.example.data.repository.MediaRepository
import com.example.data.repository.PlayerMediaGateway
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class VideoPlayerViewModel(
    val exoPlayer: ExoPlayer,
    mediaRepository: MediaRepository,
    private val playerMediaGateway: PlayerMediaGateway,
    private val playbackProgressDao: PlaybackProgressDao,
    private val abLoopBookmarkDao: AbLoopBookmarkDao,
    private val videoBookmarkDao: VideoBookmarkDao,
    private val frameColorEngine: FrameColorEngine,
    clipAndGifExporter: ClipAndGifExporter,
    taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val audioFxController = AudioFxController()
    private val opsHelper = PlayerBookmarksAndExportHelper(
        playbackProgressDao, abLoopBookmarkDao, videoBookmarkDao, clipAndGifExporter, taskCenterManager
    )
    private val subtitleColorDelegate = PlayerSubtitleAndColorDelegate(
        exoPlayer, playerMediaGateway, playbackProgressDao, frameColorEngine, _uiState
    )
    private var sleepTimerJob: Job? = null
    private var scrubJob: Job? = null
    private var bookmarkObserverJob: Job? = null

    private val playbackCoordinator = PlayerPlaybackCoordinator(
        exoPlayer = exoPlayer,
        mediaRepository = mediaRepository,
        playerMediaGateway = playerMediaGateway,
        playbackProgressDao = playbackProgressDao,
        audioFxController = audioFxController,
        opsHelper = opsHelper,
        subtitleColorDelegate = subtitleColorDelegate,
        uiState = _uiState,
        scope = viewModelScope,
        observeBookmarksFor = ::observeBookmarksFor
    )

    init {
        exoPlayer.addListener(playbackCoordinator.playerListener)
        playbackCoordinator.startPositionTicker()
    }

    fun loadVideo(initialUri: String, initialTitle: String) =
        playbackCoordinator.loadVideo(initialUri, initialTitle)

    private fun observeBookmarksFor(videoUri: String) {
        bookmarkObserverJob?.cancel()
        bookmarkObserverJob = viewModelScope.launch {
            launch { abLoopBookmarkDao.observeForVideo(videoUri).collect { list -> _uiState.update { it.copy(savedAbBookmarks = list) } } }
            launch { videoBookmarkDao.observeForVideo(videoUri).collect { list -> _uiState.update { it.copy(savedBookmarks = list) } } }
        }
    }

    fun togglePlayPause() = if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()

    fun seekTo(positionMs: Long) {
        val safe = positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(safe)
        _uiState.update { it.copy(positionMs = safe, scrubPreviewMs = null) }
    }

    fun seekBy(deltaMs: Long) =
        exoPlayer.seekTo((exoPlayer.currentPosition + deltaMs).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L)))

    fun playNext() { if (exoPlayer.hasNextMediaItem()) exoPlayer.seekToNextMediaItem() }
    fun playPrevious() { if (exoPlayer.hasPreviousMediaItem()) exoPlayer.seekToPreviousMediaItem() }
    fun playPlaylistIndex(index: Int) { if (index in _uiState.value.playlist.indices) { exoPlayer.seekTo(index, 0L); exoPlayer.play() } }

    fun setPlaybackSpeed(speed: Float) {
        val safe = speed.coerceIn(0.25f, 3.0f)
        exoPlayer.playbackParameters = PlaybackParameters(safe)
        _uiState.update { it.copy(playbackSpeed = safe) }
    }

    @OptIn(UnstableApi::class)
    fun toggleSkipSilence() {
        val next = !_uiState.value.skipSilenceEnabled
        exoPlayer.skipSilenceEnabled = next
        _uiState.update { it.copy(skipSilenceEnabled = next, statusMessage = if (next) "تم تفعيل تخطي الصمت لحظياً" else "تم إيقاف تخطي الصمت") }
    }

    fun toggleNightDialogueBoost() {
        val next = !_uiState.value.nightDialogueBoost
        val fx = audioFxController.applyNightDialogueBoost(next, _uiState.value.audioFxState.loudnessGainMb)
        _uiState.update { it.copy(nightDialogueBoost = next, audioFxState = fx, statusMessage = if (next) "تم تفعيل تعزيز الحوارات الليلية" else "تمت إعادة الصوت للوضع الطبيعي") }
    }

    fun setLoudnessGain(gainMb: Int) {
        audioFxController.setLoudnessGain(gainMb)
        _uiState.update { it.copy(audioFxState = it.audioFxState.copy(loudnessGainMb = gainMb)) }
    }

    fun applyEqPreset(preset: EqPreset) =
        _uiState.update { it.copy(audioFxState = audioFxController.applyPreset(preset, it.audioFxState.loudnessGainMb)) }

    fun setEqBand(bandIndex: Int, levelMb: Int) = _uiState.update { s ->
        s.copy(audioFxState = audioFxController.setBandLevel(bandIndex, levelMb, s.audioFxState.activePreset, s.audioFxState.loudnessGainMb))
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex)).build()
        _uiState.update { it.copy(statusMessage = "تم تبديل المسار الصوتي: ${option.label}") }
    }

    fun toggleAudioOnlyMode() {
        val next = !_uiState.value.audioOnlyMode
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, next).build()
        if (next) playerMediaGateway.startBackgroundPlaybackService()
        _uiState.update {
            it.copy(
                audioOnlyMode = next,
                backgroundPlaybackEnabled = if (next) true else it.backgroundPlaybackEnabled,
                statusMessage = if (next) "وضع الصوت فقط لتوفير البطارية" else "تمت استعادة عرض الفيديو"
            )
        }
    }

    fun toggleBackgroundPlayback() {
        val next = !_uiState.value.backgroundPlaybackEnabled
        if (next) playerMediaGateway.startBackgroundPlaybackService() else playerMediaGateway.stopBackgroundPlaybackService()
        _uiState.update { it.copy(backgroundPlaybackEnabled = next) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) { _uiState.update { it.copy(sleepTimerRemainingSec = 0) }; return }
        val totalSec = minutes * 60
        _uiState.update { it.copy(sleepTimerRemainingSec = totalSec, statusMessage = "تم ضبط مؤقت النوم على $minutes دقيقة") }
        sleepTimerJob = viewModelScope.launch {
            var remaining = totalSec
            while (remaining > 0) { delay(1000L); remaining--; _uiState.update { it.copy(sleepTimerRemainingSec = remaining) } }
            exoPlayer.pause()
            _uiState.update { it.copy(statusMessage = "انتهى مؤقت النوم وتم إيقاف التشغيل") }
        }
    }

    fun cycleAspectMode() = _uiState.update { it.copy(aspectMode = AspectMode.entries[(it.aspectMode.ordinal + 1) % AspectMode.entries.size]) }
    fun toggleFlipHorizontal() = _uiState.update { it.copy(isFlippedHorizontal = !it.isFlippedHorizontal) }
    fun toggleLandscapePreferred() = _uiState.update { it.copy(isLandscapePreferred = !it.isLandscapePreferred) }
    fun toggleTouchLock() = _uiState.update { it.copy(isTouchLocked = !it.isTouchLocked) }
    fun setKidsLock(locked: Boolean) = _uiState.update { it.copy(isKidsLocked = locked, isTouchLocked = locked) }

    fun toggleAmbientLighting() {
        val next = !_uiState.value.ambientLightingEnabled
        _uiState.update { it.copy(ambientLightingEnabled = next) }
        if (next && _uiState.value.currentUri.isNotBlank()) {
            viewModelScope.launch { subtitleColorDelegate.refreshPaletteForFrame(_uiState.value.currentUri, exoPlayer.currentPosition) }
        }
    }

    fun toggleNightEyeComfort() = _uiState.update { it.copy(nightEyeComfortEnabled = !it.nightEyeComfortEnabled) }
    fun updateColorAdjustments(b: Float, c: Float, s: Float) = _uiState.update { it.copy(colorBrightness = b, colorContrast = c, colorSaturation = s) }
    fun setAbPointA() = _uiState.update { it.copy(abLoopStartMs = exoPlayer.currentPosition.coerceAtLeast(0L), statusMessage = "تم تحديد النقطة A") }

    fun setAbPointB() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (pos <= (_uiState.value.abLoopStartMs ?: 0L) + 500L) _uiState.update { it.copy(statusMessage = "يجب أن تكون النقطة B بعد النقطة A") }
        else _uiState.update { it.copy(abLoopEndMs = pos, isAbLoopEnabled = true, statusMessage = "تم تفعيل تكرار A-B") }
    }

    fun clearAbLoop() = _uiState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null, isAbLoopEnabled = false) }
    fun saveCurrentAbBookmark(label: String) = viewModelScope.launch {
        val msg = opsHelper.saveAbBookmark(_uiState.value, label)
        _uiState.update { it.copy(statusMessage = msg) }
    }
    fun jumpToAbBookmark(item: AbLoopBookmarkEntity) {
        _uiState.update { it.copy(abLoopStartMs = item.startMs, abLoopEndMs = item.endMs, isAbLoopEnabled = true) }
        seekTo(item.startMs)
    }

    fun requestScrubPreview(positionMs: Long) {
        _uiState.update { it.copy(scrubPreviewMs = positionMs) }
        scrubJob?.cancel()
        scrubJob = viewModelScope.launch {
            delay(80L)
            val uri = _uiState.value.currentUri
            if (uri.isNotBlank()) _uiState.update { it.copy(scrubPreviewBitmap = frameColorEngine.extractFrame(uri, positionMs, maxWidth = 240)) }
        }
    }

    fun clearScrubPreview() { scrubJob?.cancel(); _uiState.update { it.copy(scrubPreviewMs = null, scrubPreviewBitmap = null) } }

    fun exportInstantClip(lastSeconds: Int = 15) {
        val s = _uiState.value
        if (s.currentUri.isBlank() || s.isExportingClip) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingClip = true) }
            val msg = opsHelper.exportInstantClip(s, lastSeconds)
            _uiState.update { it.copy(isExportingClip = false, statusMessage = msg) }
        }
    }

    fun exportInstantGif() {
        val s = _uiState.value
        if (s.currentUri.isBlank() || s.isExportingClip) return
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingClip = true) }
            val msg = opsHelper.exportInstantGif(s)
            _uiState.update { it.copy(isExportingClip = false, statusMessage = msg) }
        }
    }

    fun exportAllStudyReviewClips() {
        val segments = _uiState.value.savedAbBookmarks
        if (segments.isEmpty()) { _uiState.update { it.copy(statusMessage = "احفظ نطاقات A-B أو إشارات مرجعية أولاً لتصديرها") }; return }
        viewModelScope.launch {
            _uiState.update { it.copy(isExportingClip = true) }
            val msg = opsHelper.exportAllStudyReviewClips(segments)
            _uiState.update { it.copy(isExportingClip = false, statusMessage = msg) }
        }
    }

    fun loadPrimarySubtitle(uri: Uri) = viewModelScope.launch { subtitleColorDelegate.loadPrimarySubtitle(uri) }
    fun loadSecondarySubtitle(uri: Uri) = viewModelScope.launch { subtitleColorDelegate.loadSecondarySubtitle(uri) }
    fun adjustSubtitleOffset(deltaMs: Long) = subtitleColorDelegate.adjustSubtitleOffset(deltaMs)
    fun updateTranscriptSearch(query: String) = subtitleColorDelegate.updateTranscriptSearch(query)
    fun toggleStudyMode() = subtitleColorDelegate.toggleStudyMode()
    fun openEyedropperForCurrentFrame() = viewModelScope.launch { subtitleColorDelegate.openEyedropperForCurrentFrame() }
    fun sampleEyedropperPixel(normX: Float, normY: Float) = subtitleColorDelegate.sampleEyedropperPixel(normX, normY)
    fun closeEyedropper() = subtitleColorDelegate.closeEyedropper()
    fun clearMessage() = _uiState.update { it.copy(statusMessage = null) }

    override fun onCleared() {
        val s = _uiState.value
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        if (!s.backgroundPlaybackEnabled && !s.audioOnlyMode) exoPlayer.pause()
        playerMediaGateway.persistProgressInAppScope(
            playbackProgressDao, s.currentUri, s.currentTitle, pos, dur,
            s.playbackSpeed, s.skipSilenceEnabled, s.nightDialogueBoost, s.subtitleOffsetMs
        )
        scrubJob?.cancel(); sleepTimerJob?.cancel(); bookmarkObserverJob?.cancel()
        _uiState.update { it.copy(scrubPreviewBitmap = null, eyedropperBitmap = null) }
        exoPlayer.removeListener(playbackCoordinator.playerListener)
        audioFxController.release()
        super.onCleared()
    }

    class Factory(
        private val exoPlayer: ExoPlayer,
        private val mediaRepository: MediaRepository,
        private val playerMediaGateway: PlayerMediaGateway,
        private val playbackProgressDao: PlaybackProgressDao,
        private val abLoopBookmarkDao: AbLoopBookmarkDao,
        private val videoBookmarkDao: VideoBookmarkDao,
        private val frameColorEngine: FrameColorEngine,
        private val clipAndGifExporter: ClipAndGifExporter,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = VideoPlayerViewModel(
            exoPlayer, mediaRepository, playerMediaGateway, playbackProgressDao,
            abLoopBookmarkDao, videoBookmarkDao, frameColorEngine, clipAndGifExporter, taskCenterManager
        ) as T
    }
}
