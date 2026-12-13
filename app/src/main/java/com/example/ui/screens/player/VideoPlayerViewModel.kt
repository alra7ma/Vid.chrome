package com.example.ui.screens.player

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.util.MediaEdgeCaseGuards
import com.example.data.local.db.AbLoopBookmarkDao
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.db.PlaybackProgressEntity
import com.example.data.local.db.VideoBookmarkDao
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.player.AudioFxController
import com.example.data.player.AudioFxState
import com.example.data.player.ClipAndGifExporter
import com.example.data.player.EqPreset
import com.example.data.player.ExtractedPaletteSwatches
import com.example.data.player.FrameColorEngine
import com.example.data.player.SubtitleCue
import com.example.data.player.SubtitleParser
import com.example.data.repository.MediaRepository
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import com.example.domain.model.VideoItem
import com.example.service.VidyohatekPlaybackService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AspectMode(val labelAr: String) {
    FIT("ملاءمة (Fit)"),
    FILL("ملء الشاشة (Fill)"),
    ZOOM("تكبير (Zoom)"),
    RATIO_16_9("16:9")
}

data class AudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

data class PlayerUiState(
    val playlist: List<VideoItem> = emptyList(),
    val currentIndex: Int = 0,
    val currentTitle: String = "",
    val currentUri: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val nightDialogueBoost: Boolean = false,
    val audioOnlyMode: Boolean = false,
    val backgroundPlaybackEnabled: Boolean = false,
    val sleepTimerRemainingSec: Int = 0,
    val aspectMode: AspectMode = AspectMode.FIT,
    val isFlippedHorizontal: Boolean = false,
    val isLandscapePreferred: Boolean = false,
    val isTouchLocked: Boolean = false,
    val isKidsLocked: Boolean = false,
    val ambientLightingEnabled: Boolean = false,
    val nightEyeComfortEnabled: Boolean = false,
    val colorBrightness: Float = 0f, // -0.35..0.35
    val colorContrast: Float = 1f, // 0.7..1.5
    val colorSaturation: Float = 1f, // 0..1.8
    val abLoopStartMs: Long? = null,
    val abLoopEndMs: Long? = null,
    val isAbLoopEnabled: Boolean = false,
    val savedAbBookmarks: List<AbLoopBookmarkEntity> = emptyList(),
    val savedBookmarks: List<VideoBookmarkEntity> = emptyList(),
    val primarySubtitles: List<SubtitleCue> = emptyList(),
    val secondarySubtitles: List<SubtitleCue> = emptyList(),
    val subtitleOffsetMs: Long = 0L,
    val activePrimaryText: String? = null,
    val activeSecondaryText: String? = null,
    val transcriptSearchQuery: String = "",
    val studyModeEnabled: Boolean = false,
    val audioTracks: List<AudioTrackOption> = emptyList(),
    val audioFxState: AudioFxState = AudioFxState(),
    val paletteSwatches: ExtractedPaletteSwatches? = null,
    val scrubPreviewBitmap: Bitmap? = null,
    val scrubPreviewMs: Long? = null,
    val eyedropperBitmap: Bitmap? = null,
    val eyedropperHex: String? = null,
    val eyedropperColorInt: Int? = null,
    val isExportingClip: Boolean = false,
    val statusMessage: String? = null
)

class VideoPlayerViewModel(
    private val context: Context,
    val exoPlayer: ExoPlayer,
    private val mediaRepository: MediaRepository,
    private val playbackProgressDao: PlaybackProgressDao,
    private val abLoopBookmarkDao: AbLoopBookmarkDao,
    private val videoBookmarkDao: VideoBookmarkDao,
    private val frameColorEngine: FrameColorEngine,
    private val clipAndGifExporter: ClipAndGifExporter,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val audioFxController = AudioFxController()
    private var lastSavedProgressMs = 0L
    private var sleepTimerJob: Job? = null
    private var scrubJob: Job? = null
    private var lastAmbientSampleMs = -10_000L
    private var bookmarkObserverJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val idx = exoPlayer.currentMediaItemIndex
            val item = _uiState.value.playlist.getOrNull(idx)
            if (item != null) {
                onActiveVideoChanged(item, idx)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val options = mutableListOf<AudioTrackOption>()
            tracks.groups.forEachIndexed { gIdx, group ->
                if (group.type == C.TRACK_TYPE_AUDIO) {
                    for (tIdx in 0 until group.length) {
                        val format = group.getTrackFormat(tIdx)
                        val lang = format.language ?: "غير محدد"
                        val ch = if (format.channelCount > 0) "${format.channelCount}ch" else ""
                        options += AudioTrackOption(
                            groupIndex = gIdx,
                            trackIndex = tIdx,
                            label = format.label ?: "$lang $ch".trim(),
                            isSelected = group.isTrackSelected(tIdx)
                        )
                    }
                }
            }
            _uiState.update { it.copy(audioTracks = options) }
        }

        @OptIn(UnstableApi::class)
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            val fx = audioFxController.attachToSession(audioSessionId)
            _uiState.update { it.copy(audioFxState = fx) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val msg = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    "تعذر التشغيل بسبب انقطاع الاتصال بالشبكة"
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "تعذر العثور على ملف الفيديو أو مصدره غير متاح"
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                    "تعذر فك ترميز الفيديو — قد يكون الملف تالفاً أو غير مدعوم"
                else -> "تعذر تشغيل الفيديو: ${error.localizedMessage ?: "خطأ غير متوقع"}"
            }
            _uiState.update { it.copy(isPlaying = false, statusMessage = msg) }
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        startPositionTicker()
    }

    @OptIn(UnstableApi::class)
    fun loadVideo(initialUri: String, initialTitle: String) {
        if (initialUri.isBlank()) {
            _uiState.update { it.copy(statusMessage = "لم يتم تحديد مسار فيديو للتشغيل") }
            return
        }
        val scheme = Uri.parse(initialUri).scheme.orEmpty().lowercase()
        if (scheme == "file" || scheme == "content" || scheme.isEmpty()) {
            val check = MediaEdgeCaseGuards.validateReadableMediaUri(context, initialUri)
            if (check.isFailure) {
                _uiState.update {
                    it.copy(statusMessage = check.exceptionOrNull()?.message ?: "تعذر قراءة ملف الفيديو")
                }
                return
            }
        }
        viewModelScope.launch {
            val library = mediaRepository.indexedVideos.first()
            val playlist = if (library.any { it.uriString == initialUri }) {
                library
            } else {
                listOf(
                    VideoItem(
                        id = initialUri.hashCode().toLong(),
                        uriString = initialUri,
                        title = initialTitle.ifBlank { "تشغيل فيديو" },
                        folderName = "ملف",
                        durationMs = 0L,
                        width = 0,
                        height = 0,
                        sizeBytes = 0L,
                        mimeType = "video/mp4",
                        formatLabel = "MP4",
                        dateModifiedSec = 0L
                    )
                ) + library
            }

            val startIdx = playlist.indexOfFirst { it.uriString == initialUri }.coerceAtLeast(0)
            val mediaItems = playlist.map { video ->
                MediaItem.Builder()
                    .setUri(Uri.parse(video.uriString))
                    .setMediaId(video.uriString)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(video.title)
                            .setArtist(video.folderName)
                            .build()
                    )
                    .build()
            }

            val currentItem = playlist[startIdx]
            val saved = playbackProgressDao.getByUri(currentItem.uriString)
            val resumePos = saved?.positionMs?.takeIf { it > 2_000L && (saved.durationMs == 0L || it < saved.durationMs - 3_000L) } ?: 0L

            exoPlayer.setMediaItems(mediaItems, startIdx, resumePos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true

            if (saved != null) {
                exoPlayer.setPlaybackSpeed(saved.playbackSpeed)
                exoPlayer.skipSilenceEnabled = saved.skipSilenceEnabled
                if (saved.primarySubtitleUri.isNotBlank()) {
                    loadPrimarySubtitle(Uri.parse(saved.primarySubtitleUri))
                }
                if (saved.secondarySubtitleUri.isNotBlank()) {
                    loadSecondarySubtitle(Uri.parse(saved.secondarySubtitleUri))
                }
            }

            val fx = audioFxController.attachToSession(exoPlayer.audioSessionId)
            _uiState.update {
                it.copy(
                    playlist = playlist,
                    currentIndex = startIdx,
                    currentTitle = currentItem.title,
                    currentUri = currentItem.uriString,
                    playbackSpeed = saved?.playbackSpeed ?: 1.0f,
                    skipSilenceEnabled = saved?.skipSilenceEnabled ?: false,
                    nightDialogueBoost = saved?.nightDialogueBoost ?: false,
                    subtitleOffsetMs = saved?.subtitleOffsetMs ?: 0L,
                    audioFxState = fx,
                    statusMessage = if (resumePos > 0L) "تم الاستئناف من الموضع المحفوظ" else null
                )
            }
            observeBookmarksFor(currentItem.uriString)
            refreshPaletteForFrame(currentItem.uriString, resumePos)
        }
    }

    private fun onActiveVideoChanged(item: VideoItem, index: Int) {
        _uiState.update {
            it.copy(
                currentIndex = index,
                currentTitle = item.title,
                currentUri = item.uriString,
                abLoopStartMs = null,
                abLoopEndMs = null,
                isAbLoopEnabled = false
            )
        }
        observeBookmarksFor(item.uriString)
        viewModelScope.launch { refreshPaletteForFrame(item.uriString, 0L) }
    }

    private fun observeBookmarksFor(videoUri: String) {
        bookmarkObserverJob?.cancel()
        bookmarkObserverJob = viewModelScope.launch {
            launch {
                abLoopBookmarkDao.observeForVideo(videoUri).collect { list ->
                    _uiState.update { it.copy(savedAbBookmarks = list) }
                }
            }
            launch {
                videoBookmarkDao.observeForVideo(videoUri).collect { list ->
                    _uiState.update { it.copy(savedBookmarks = list) }
                }
            }
        }
    }

    private fun startPositionTicker() {
        viewModelScope.launch {
            while (true) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                val state = _uiState.value

                // A-B Loop enforcement
                if (state.isAbLoopEnabled && state.abLoopStartMs != null && state.abLoopEndMs != null) {
                    if (pos >= state.abLoopEndMs && state.abLoopEndMs > state.abLoopStartMs) {
                        exoPlayer.seekTo(state.abLoopStartMs)
                    }
                }

                // Dual subtitles update
                val primaryCue = SubtitleParser.findActiveCue(state.primarySubtitles, pos, state.subtitleOffsetMs)
                val secondaryCue = SubtitleParser.findActiveCue(state.secondarySubtitles, pos, state.subtitleOffsetMs)

                _uiState.update {
                    it.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = exoPlayer.isPlaying,
                        activePrimaryText = primaryCue?.text,
                        activeSecondaryText = secondaryCue?.text
                    )
                }

                // Ambient lighting color update every ~4 seconds if enabled
                if (state.ambientLightingEnabled && kotlin.math.abs(pos - lastAmbientSampleMs) >= 4_000L && state.currentUri.isNotBlank()) {
                    lastAmbientSampleMs = pos
                    refreshPaletteForFrame(state.currentUri, pos)
                }

                // Persist Resume Playback every ~4 seconds
                if (state.currentUri.isNotBlank() && kotlin.math.abs(pos - lastSavedProgressMs) >= 4_000L) {
                    lastSavedProgressMs = pos
                    persistProgress()
                }

                delay(250L)
            }
        }
    }

    private suspend fun persistProgress() {
        val s = _uiState.value
        if (s.currentUri.isBlank()) return
        val existing = playbackProgressDao.getByUri(s.currentUri)
        playbackProgressDao.upsert(
            (existing ?: PlaybackProgressEntity(videoUri = s.currentUri, videoTitle = s.currentTitle)).copy(
                videoTitle = s.currentTitle,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = exoPlayer.duration.coerceAtLeast(0L),
                playbackSpeed = s.playbackSpeed,
                skipSilenceEnabled = s.skipSilenceEnabled,
                nightDialogueBoost = s.nightDialogueBoost,
                subtitleOffsetMs = s.subtitleOffsetMs,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _uiState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L), scrubPreviewMs = null) }
    }

    fun seekBy(deltaMs: Long) {
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
        exoPlayer.seekTo(target)
    }

    fun playNext() {
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
        }
    }

    fun playPrevious() {
        if (exoPlayer.hasPreviousMediaItem()) {
            exoPlayer.seekToPreviousMediaItem()
        }
    }

    fun playPlaylistIndex(index: Int) {
        if (index in _uiState.value.playlist.indices) {
            exoPlayer.seekTo(index, 0L)
            exoPlayer.play()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safe = speed.coerceIn(0.25f, 3.0f)
        exoPlayer.playbackParameters = PlaybackParameters(safe)
        _uiState.update { it.copy(playbackSpeed = safe) }
    }

    @OptIn(UnstableApi::class)
    fun toggleSkipSilence() {
        val next = !_uiState.value.skipSilenceEnabled
        exoPlayer.skipSilenceEnabled = next
        _uiState.update {
            it.copy(
                skipSilenceEnabled = next,
                statusMessage = if (next) "تم تفعيل تخطي الصمت لحظياً" else "تم إيقاف تخطي الصمت"
            )
        }
    }

    fun toggleNightDialogueBoost() {
        val next = !_uiState.value.nightDialogueBoost
        val fx = audioFxController.applyNightDialogueBoost(next, _uiState.value.audioFxState.loudnessGainMb)
        _uiState.update {
            it.copy(
                nightDialogueBoost = next,
                audioFxState = fx,
                statusMessage = if (next) "تم تفعيل تعزيز الحوارات الليلية" else "تمت إعادة الصوت للوضع الطبيعي"
            )
        }
    }

    fun setLoudnessGain(gainMb: Int) {
        audioFxController.setLoudnessGain(gainMb)
        _uiState.update { it.copy(audioFxState = it.audioFxState.copy(loudnessGainMb = gainMb)) }
    }

    fun applyEqPreset(preset: EqPreset) {
        val fx = audioFxController.applyPreset(preset, _uiState.value.audioFxState.loudnessGainMb)
        _uiState.update { it.copy(audioFxState = fx) }
    }

    fun setEqBand(bandIndex: Int, levelMb: Int) {
        val s = _uiState.value
        val fx = audioFxController.setBandLevel(bandIndex, levelMb, s.audioFxState.activePreset, s.audioFxState.loudnessGainMb)
        _uiState.update { it.copy(audioFxState = fx) }
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val trackGroups = exoPlayer.currentTracks.groups
        val group = trackGroups.getOrNull(option.groupIndex) ?: return
        val params = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        exoPlayer.trackSelectionParameters = params
        _uiState.update { it.copy(statusMessage = "تم تبديل المسار الصوتي: ${option.label}") }
    }

    fun toggleAudioOnlyMode() {
        val next = !_uiState.value.audioOnlyMode
        val params = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, next)
            .build()
        exoPlayer.trackSelectionParameters = params
        if (next) startBackgroundPlaybackService()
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
        if (next) {
            startBackgroundPlaybackService()
        } else {
            context.stopService(Intent(context, VidyohatekPlaybackService::class.java))
        }
        _uiState.update { it.copy(backgroundPlaybackEnabled = next) }
    }

    private fun startBackgroundPlaybackService() {
        val intent = Intent(context, VidyohatekPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingSec = 0) }
            return
        }
        val totalSec = minutes * 60
        _uiState.update {
            it.copy(
                sleepTimerRemainingSec = totalSec,
                statusMessage = "تم ضبط مؤقت النوم على $minutes دقيقة"
            )
        }
        sleepTimerJob = viewModelScope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            exoPlayer.pause()
            _uiState.update { it.copy(statusMessage = "انتهى مؤقت النوم وتم إيقاف التشغيل") }
        }
    }

    fun cycleAspectMode() {
        val modes = AspectMode.entries
        val next = modes[(_uiState.value.aspectMode.ordinal + 1) % modes.size]
        _uiState.update { it.copy(aspectMode = next) }
    }

    fun toggleFlipHorizontal() {
        _uiState.update { it.copy(isFlippedHorizontal = !it.isFlippedHorizontal) }
    }

    fun toggleLandscapePreferred() {
        _uiState.update { it.copy(isLandscapePreferred = !it.isLandscapePreferred) }
    }

    fun toggleTouchLock() {
        _uiState.update { it.copy(isTouchLocked = !it.isTouchLocked) }
    }

    fun setKidsLock(locked: Boolean) {
        _uiState.update { it.copy(isKidsLocked = locked, isTouchLocked = locked) }
    }

    fun toggleAmbientLighting() {
        val next = !_uiState.value.ambientLightingEnabled
        _uiState.update { it.copy(ambientLightingEnabled = next) }
        if (next && _uiState.value.currentUri.isNotBlank()) {
            viewModelScope.launch {
                refreshPaletteForFrame(_uiState.value.currentUri, exoPlayer.currentPosition)
            }
        }
    }

    fun toggleNightEyeComfort() {
        _uiState.update { it.copy(nightEyeComfortEnabled = !it.nightEyeComfortEnabled) }
    }

    fun updateColorAdjustments(brightness: Float, contrast: Float, saturation: Float) {
        _uiState.update {
            it.copy(
                colorBrightness = brightness,
                colorContrast = contrast,
                colorSaturation = saturation
            )
        }
    }

    fun setAbPointA() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        _uiState.update { it.copy(abLoopStartMs = pos, statusMessage = "تم تحديد النقطة A") }
    }

    fun setAbPointB() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val a = _uiState.value.abLoopStartMs ?: 0L
        if (pos <= a + 500L) {
            _uiState.update { it.copy(statusMessage = "يجب أن تكون النقطة B بعد النقطة A") }
            return
        }
        _uiState.update { it.copy(abLoopEndMs = pos, isAbLoopEnabled = true, statusMessage = "تم تفعيل تكرار A-B") }
    }

    fun clearAbLoop() {
        _uiState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null, isAbLoopEnabled = false) }
    }

    fun saveCurrentAbBookmark(label: String) {
        val s = _uiState.value
        val start = s.abLoopStartMs ?: (s.positionMs - 10_000L).coerceAtLeast(0L)
        val end = s.abLoopEndMs ?: s.positionMs.coerceAtLeast(start + 2_000L)
        viewModelScope.launch {
            abLoopBookmarkDao.insert(
                AbLoopBookmarkEntity(
                    videoUri = s.currentUri,
                    videoTitle = s.currentTitle,
                    startMs = start,
                    endMs = end,
                    label = label.ifBlank { "نقطة مراجعة" }
                )
            )
            videoBookmarkDao.insert(
                VideoBookmarkEntity(
                    videoUri = s.currentUri,
                    videoTitle = s.currentTitle,
                    positionMs = start,
                    label = label.ifBlank { "علامة A-B" }
                )
            )
            _uiState.update { it.copy(statusMessage = "تم حفظ المقطع للمراجعة والمذاكرة") }
        }
    }

    fun jumpToAbBookmark(item: AbLoopBookmarkEntity) {
        _uiState.update {
            it.copy(abLoopStartMs = item.startMs, abLoopEndMs = item.endMs, isAbLoopEnabled = true)
        }
        seekTo(item.startMs)
    }

    fun requestScrubPreview(positionMs: Long) {
        _uiState.update { it.copy(scrubPreviewMs = positionMs) }
        scrubJob?.cancel()
        scrubJob = viewModelScope.launch {
            delay(80L)
            val uri = _uiState.value.currentUri
            if (uri.isNotBlank()) {
                val bmp = frameColorEngine.extractFrame(uri, positionMs, maxWidth = 240)
                _uiState.update { it.copy(scrubPreviewBitmap = bmp) }
            }
        }
    }

    fun clearScrubPreview() {
        scrubJob?.cancel()
        _uiState.update { it.copy(scrubPreviewMs = null, scrubPreviewBitmap = null) }
    }

    fun exportInstantClip(lastSeconds: Int = 15) {
        val s = _uiState.value
        if (s.currentUri.isBlank() || s.isExportingClip) return
        val end = s.abLoopEndMs ?: s.positionMs.coerceAtLeast(2_000L)
        val start = s.abLoopStartMs ?: (end - lastSeconds * 1000L).coerceAtLeast(0L)

        viewModelScope.launch {
            val taskId = "clip_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isExportingClip = true) }
            taskCenterManager.startTask(
                id = taskId,
                title = "قص مقطع فوري (${s.currentTitle})",
                detail = "جاري تصدير MP4 عبر Media3 Transformer...",
                category = TaskCategory.CLIP_EXPORT
            )
            val res = clipAndGifExporter.exportVideoClip(s.currentUri, start, end, "Vidyohatek_Clip")
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "CLIP_EXPORT",
                title = "قص مقطع: ${s.currentTitle}",
                detail = if (res.success) "تم الحفظ: ${res.outputName}" else (res.errorMessage ?: "فشل"),
                success = res.success
            )
            _uiState.update {
                it.copy(
                    isExportingClip = false,
                    statusMessage = if (res.success) "تم تصدير المقطع: ${res.outputName}" else res.errorMessage
                )
            }
        }
    }

    fun exportInstantGif() {
        val s = _uiState.value
        if (s.currentUri.isBlank() || s.isExportingClip) return
        val end = s.abLoopEndMs ?: s.positionMs.coerceAtLeast(2_000L)
        val start = s.abLoopStartMs ?: (end - 6_000L).coerceAtLeast(0L)

        viewModelScope.launch {
            val taskId = "gif_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isExportingClip = true) }
            taskCenterManager.startTask(
                id = taskId,
                title = "التقاط GIF متحركة",
                detail = "جاري ترميز الإطارات إلى GIF89a...",
                category = TaskCategory.GIF_CAPTURE
            )
            val res = clipAndGifExporter.exportAnimatedGif(s.currentUri, start, end, "Vidyohatek_GIF")
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "GIF_CAPTURE",
                title = "التقاط GIF: ${s.currentTitle}",
                detail = if (res.success) "تم الحفظ: ${res.outputName}" else (res.errorMessage ?: "فشل"),
                success = res.success
            )
            _uiState.update {
                it.copy(
                    isExportingClip = false,
                    statusMessage = if (res.success) "تم حفظ GIF في الصور: ${res.outputName}" else res.errorMessage
                )
            }
        }
    }

    fun exportAllStudyReviewClips() {
        val s = _uiState.value
        val segments = s.savedAbBookmarks
        if (segments.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "احفظ نطاقات A-B أو إشارات مرجعية أولاً لتصديرها") }
            return
        }
        viewModelScope.launch {
            val taskId = "study_export_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isExportingClip = true) }
            taskCenterManager.startTask(
                id = taskId,
                title = "تصدير مقاطع المراجعة (${segments.size})",
                detail = "جاري تجهيز المقاطع القصيرة للمذاكرة...",
                category = TaskCategory.CLIP_EXPORT,
                indeterminate = false
            )
            var exportedCount = 0
            segments.forEachIndexed { idx, seg ->
                taskCenterManager.updateTask(
                    taskId,
                    (idx + 1).toFloat() / segments.size.toFloat(),
                    "تصدير (${idx + 1}/${segments.size}): ${seg.label}"
                )
                val res = clipAndGifExporter.exportVideoClip(
                    seg.videoUri,
                    seg.startMs,
                    seg.endMs,
                    "Study_${idx + 1}"
                )
                if (res.success) exportedCount++
            }
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "STUDY_EXPORT",
                title = "تصدير مقاطع المراجعة",
                detail = "تم تصدير $exportedCount من أصل ${segments.size} مقطع بنجاح.",
                success = exportedCount > 0
            )
            _uiState.update {
                it.copy(
                    isExportingClip = false,
                    statusMessage = "تم تصدير $exportedCount مقاطع مراجعة إلى مجلد الأفلام"
                )
            }
        }
    }

    fun loadPrimarySubtitle(uri: Uri) {
        viewModelScope.launch {
            val cues = SubtitleParser.loadFromUri(context, uri)
            _uiState.update {
                it.copy(
                    primarySubtitles = cues,
                    statusMessage = if (cues.isNotEmpty()) "تم تحميل الترجمة الأساسية (${cues.size} سطر)" else "ملف الترجمة فارغ"
                )
            }
            val currentUri = _uiState.value.currentUri
            if (currentUri.isNotBlank()) {
                val existing = playbackProgressDao.getByUri(currentUri)
                playbackProgressDao.upsert(
                    (existing ?: PlaybackProgressEntity(videoUri = currentUri, videoTitle = _uiState.value.currentTitle))
                        .copy(primarySubtitleUri = uri.toString())
                )
            }
        }
    }

    fun loadSecondarySubtitle(uri: Uri) {
        viewModelScope.launch {
            val cues = SubtitleParser.loadFromUri(context, uri)
            _uiState.update {
                it.copy(
                    secondarySubtitles = cues,
                    statusMessage = if (cues.isNotEmpty()) "تم تحميل الترجمة الثانية (${cues.size} سطر)" else "ملف الترجمة الثانية فارغ"
                )
            }
            val currentUri = _uiState.value.currentUri
            if (currentUri.isNotBlank()) {
                val existing = playbackProgressDao.getByUri(currentUri)
                playbackProgressDao.upsert(
                    (existing ?: PlaybackProgressEntity(videoUri = currentUri, videoTitle = _uiState.value.currentTitle))
                        .copy(secondarySubtitleUri = uri.toString())
                )
            }
        }
    }

    fun adjustSubtitleOffset(deltaMs: Long) {
        _uiState.update { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)) }
    }

    fun updateTranscriptSearch(query: String) {
        _uiState.update { it.copy(transcriptSearchQuery = query) }
    }

    fun toggleStudyMode() {
        val next = !_uiState.value.studyModeEnabled
        val newSpeed = if (next) 0.8f else 1.0f
        exoPlayer.playbackParameters = PlaybackParameters(newSpeed)
        _uiState.update {
            it.copy(
                studyModeEnabled = next,
                playbackSpeed = newSpeed,
                statusMessage = if (next) "تم تفعيل وضع المذاكرة (0.8x + أدوات A-B)" else "تم إيقاف وضع المذاكرة"
            )
        }
    }

    fun openEyedropperForCurrentFrame() {
        val uri = _uiState.value.currentUri
        val pos = exoPlayer.currentPosition
        if (uri.isBlank()) return
        viewModelScope.launch {
            val frame = frameColorEngine.extractFrame(uri, pos, maxWidth = 720)
            if (frame != null) {
                val palette = frameColorEngine.extractPalette(frame)
                _uiState.update {
                    it.copy(
                        eyedropperBitmap = frame,
                        paletteSwatches = palette
                    )
                }
            }
        }
    }

    fun sampleEyedropperPixel(normX: Float, normY: Float) {
        val bmp = _uiState.value.eyedropperBitmap ?: return
        val (colorInt, hex) = frameColorEngine.samplePixelHex(bmp, normX, normY)
        _uiState.update { it.copy(eyedropperColorInt = colorInt, eyedropperHex = hex) }
    }

    fun closeEyedropper() {
        _uiState.update { it.copy(eyedropperBitmap = null) }
    }

    private suspend fun refreshPaletteForFrame(uri: String, posMs: Long) {
        val frame = frameColorEngine.extractFrame(uri, posMs, maxWidth = 220) ?: return
        val palette = frameColorEngine.extractPalette(frame)
        _uiState.update { it.copy(paletteSwatches = palette) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        val stateSnapshot = _uiState.value
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        if (!stateSnapshot.backgroundPlaybackEnabled && !stateSnapshot.audioOnlyMode) {
            exoPlayer.pause()
        }
        if (stateSnapshot.currentUri.isNotBlank()) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                val existing = playbackProgressDao.getByUri(stateSnapshot.currentUri)
                playbackProgressDao.upsert(
                    (existing ?: PlaybackProgressEntity(
                        videoUri = stateSnapshot.currentUri,
                        videoTitle = stateSnapshot.currentTitle
                    )).copy(
                        videoTitle = stateSnapshot.currentTitle,
                        positionMs = pos,
                        durationMs = dur,
                        playbackSpeed = stateSnapshot.playbackSpeed,
                        skipSilenceEnabled = stateSnapshot.skipSilenceEnabled,
                        nightDialogueBoost = stateSnapshot.nightDialogueBoost,
                        subtitleOffsetMs = stateSnapshot.subtitleOffsetMs,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        scrubJob?.cancel()
        sleepTimerJob?.cancel()
        bookmarkObserverJob?.cancel()
        _uiState.update { it.copy(scrubPreviewBitmap = null, eyedropperBitmap = null) }
        exoPlayer.removeListener(playerListener)
        audioFxController.release()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val exoPlayer: ExoPlayer,
        private val mediaRepository: MediaRepository,
        private val playbackProgressDao: PlaybackProgressDao,
        private val abLoopBookmarkDao: AbLoopBookmarkDao,
        private val videoBookmarkDao: VideoBookmarkDao,
        private val frameColorEngine: FrameColorEngine,
        private val clipAndGifExporter: ClipAndGifExporter,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VideoPlayerViewModel(
                context = context,
                exoPlayer = exoPlayer,
                mediaRepository = mediaRepository,
                playbackProgressDao = playbackProgressDao,
                abLoopBookmarkDao = abLoopBookmarkDao,
                videoBookmarkDao = videoBookmarkDao,
                frameColorEngine = frameColorEngine,
                clipAndGifExporter = clipAndGifExporter,
                taskCenterManager = taskCenterManager
            ) as T
        }
    }
}
