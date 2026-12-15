package com.example.feature.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.player.AudioFxController
import com.example.data.local.player.SubtitleParser
import com.example.data.model.VideoItem
import com.example.data.repository.MediaRepository
import com.example.data.repository.PlayerMediaGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
internal class PlayerPlaybackCoordinator(
    private val exoPlayer: ExoPlayer,
    private val mediaRepository: MediaRepository,
    private val playerMediaGateway: PlayerMediaGateway,
    private val playbackProgressDao: PlaybackProgressDao,
    private val audioFxController: AudioFxController,
    private val opsHelper: PlayerBookmarksAndExportHelper,
    private val subtitleColorDelegate: PlayerSubtitleAndColorDelegate,
    private val uiState: MutableStateFlow<PlayerUiState>,
    private val scope: CoroutineScope,
    private val observeBookmarksFor: (String) -> Unit
) {
    private var lastSavedProgressMs = 0L
    private var lastAmbientSampleMs = -10_000L

    val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val idx = exoPlayer.currentMediaItemIndex
            uiState.value.playlist.getOrNull(idx)?.let { onActiveVideoChanged(it, idx) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val options = tracks.groups.flatMapIndexed { gIdx, group ->
                if (group.type != C.TRACK_TYPE_AUDIO) emptyList()
                else (0 until group.length).map { tIdx ->
                    val format = group.getTrackFormat(tIdx)
                    val ch = if (format.channelCount > 0) "${format.channelCount}ch" else ""
                    AudioTrackOption(
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = format.label ?: "${format.language ?: "غير محدد"} $ch".trim(),
                        isSelected = group.isTrackSelected(tIdx)
                    )
                }
            }
            uiState.update { it.copy(audioTracks = options) }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            uiState.update { it.copy(audioFxState = audioFxController.attachToSession(audioSessionId)) }
        }

        override fun onPlayerError(error: PlaybackException) {
            val msg = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "تعذر التشغيل بسبب انقطاع الاتصال بالشبكة"
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "تعذر العثور على ملف الفيديو أو مصدره غير متاح"
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "تعذر فك ترميز الفيديو — قد يكون الملف تالفاً أو غير مدعوم"
                else -> "تعذر تشغيل الفيديو: ${error.localizedMessage ?: "خطأ غير متوقع"}"
            }
            uiState.update { it.copy(isPlaying = false, statusMessage = msg) }
        }
    }

    fun loadVideo(initialUri: String, initialTitle: String) {
        if (initialUri.isBlank()) {
            uiState.update { it.copy(statusMessage = "لم يتم تحديد مسار فيديو للتشغيل") }
            return
        }
        val scheme = Uri.parse(initialUri).scheme.orEmpty().lowercase()
        if (scheme == "file" || scheme == "content" || scheme.isEmpty()) {
            val check = playerMediaGateway.validateReadableMediaUri(initialUri)
            if (check.isFailure) {
                uiState.update { it.copy(statusMessage = check.exceptionOrNull()?.message ?: "تعذر قراءة ملف الفيديو") }
                return
            }
        }
        scope.launch {
            val library = mediaRepository.indexedVideos.first()
            val playlist = if (library.any { it.uriString == initialUri }) library else {
                listOf(
                    VideoItem(
                        id = initialUri.hashCode().toLong(), uriString = initialUri,
                        title = initialTitle.ifBlank { "تشغيل فيديو" }, folderName = "ملف",
                        durationMs = 0L, width = 0, height = 0, sizeBytes = 0L,
                        mimeType = "video/mp4", formatLabel = "MP4", dateModifiedSec = 0L
                    )
                ) + library
            }
            val startIdx = playlist.indexOfFirst { it.uriString == initialUri }.coerceAtLeast(0)
            val mediaItems = playlist.map { v ->
                MediaItem.Builder().setUri(Uri.parse(v.uriString)).setMediaId(v.uriString)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(v.title).setArtist(v.folderName).build())
                    .build()
            }
            val currentItem = playlist[startIdx]
            val saved = playbackProgressDao.getByUri(currentItem.uriString)
            val resumePos = saved?.positionMs?.takeIf {
                it > 2_000L && (saved.durationMs == 0L || it < saved.durationMs - 3_000L)
            } ?: 0L

            exoPlayer.setMediaItems(mediaItems, startIdx, resumePos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            saved?.let {
                exoPlayer.setPlaybackSpeed(it.playbackSpeed)
                exoPlayer.skipSilenceEnabled = it.skipSilenceEnabled
                if (it.primarySubtitleUri.isNotBlank()) subtitleColorDelegate.loadPrimarySubtitle(Uri.parse(it.primarySubtitleUri))
                if (it.secondarySubtitleUri.isNotBlank()) subtitleColorDelegate.loadSecondarySubtitle(Uri.parse(it.secondarySubtitleUri))
            }
            val fx = audioFxController.attachToSession(exoPlayer.audioSessionId)
            uiState.update {
                it.copy(
                    playlist = playlist, currentIndex = startIdx, currentTitle = currentItem.title,
                    currentUri = currentItem.uriString, playbackSpeed = saved?.playbackSpeed ?: 1.0f,
                    skipSilenceEnabled = saved?.skipSilenceEnabled ?: false,
                    nightDialogueBoost = saved?.nightDialogueBoost ?: false,
                    subtitleOffsetMs = saved?.subtitleOffsetMs ?: 0L, audioFxState = fx,
                    statusMessage = if (resumePos > 0L) "تم الاستئناف من الموضع المحفوظ" else null
                )
            }
            observeBookmarksFor(currentItem.uriString)
            subtitleColorDelegate.refreshPaletteForFrame(currentItem.uriString, resumePos)
        }
    }

    private fun onActiveVideoChanged(item: VideoItem, index: Int) {
        uiState.update {
            it.copy(currentIndex = index, currentTitle = item.title, currentUri = item.uriString, abLoopStartMs = null, abLoopEndMs = null, isAbLoopEnabled = false)
        }
        observeBookmarksFor(item.uriString)
        scope.launch { subtitleColorDelegate.refreshPaletteForFrame(item.uriString, 0L) }
    }

    fun startPositionTicker() {
        scope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                val state = uiState.value
                val a = state.abLoopStartMs
                val b = state.abLoopEndMs
                if (state.isAbLoopEnabled && a != null && b != null && b > a && pos >= b) exoPlayer.seekTo(a)

                val pCue = SubtitleParser.findActiveCue(state.primarySubtitles, pos, state.subtitleOffsetMs)
                val sCue = SubtitleParser.findActiveCue(state.secondarySubtitles, pos, state.subtitleOffsetMs)
                uiState.update {
                    it.copy(positionMs = pos, durationMs = dur, isPlaying = exoPlayer.isPlaying, activePrimaryText = pCue?.text, activeSecondaryText = sCue?.text)
                }
                if (state.ambientLightingEnabled && kotlin.math.abs(pos - lastAmbientSampleMs) >= 4_000L && state.currentUri.isNotBlank()) {
                    lastAmbientSampleMs = pos
                    subtitleColorDelegate.refreshPaletteForFrame(state.currentUri, pos)
                }
                if (state.currentUri.isNotBlank() && kotlin.math.abs(pos - lastSavedProgressMs) >= 4_000L) {
                    lastSavedProgressMs = pos
                    opsHelper.persistProgress(uiState.value, pos, dur)
                }
                delay(250L)
            }
        }
    }
}
