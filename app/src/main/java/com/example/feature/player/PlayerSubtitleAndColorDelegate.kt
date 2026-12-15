package com.example.feature.player

import android.net.Uri
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.db.PlaybackProgressEntity
import com.example.data.local.player.FrameColorEngine
import com.example.data.repository.PlayerMediaGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class PlayerSubtitleAndColorDelegate(
    private val exoPlayer: ExoPlayer,
    private val playerMediaGateway: PlayerMediaGateway,
    private val playbackProgressDao: PlaybackProgressDao,
    private val frameColorEngine: FrameColorEngine,
    private val uiState: MutableStateFlow<PlayerUiState>
) {
    suspend fun loadPrimarySubtitle(uri: Uri) {
        val cues = playerMediaGateway.loadSubtitleFromUri(uri)
        uiState.update {
            it.copy(
                primarySubtitles = cues,
                statusMessage = if (cues.isNotEmpty()) "تم تحميل الترجمة الأساسية (${cues.size} سطر)" else "ملف الترجمة فارغ"
            )
        }
        persistSubtitleUri(uri.toString(), isPrimary = true)
    }

    suspend fun loadSecondarySubtitle(uri: Uri) {
        val cues = playerMediaGateway.loadSubtitleFromUri(uri)
        uiState.update {
            it.copy(
                secondarySubtitles = cues,
                statusMessage = if (cues.isNotEmpty()) "تم تحميل الترجمة الثانية (${cues.size} سطر)" else "ملف الترجمة الثانية فارغ"
            )
        }
        persistSubtitleUri(uri.toString(), isPrimary = false)
    }

    private suspend fun persistSubtitleUri(uriStr: String, isPrimary: Boolean) {
        val cur = uiState.value.currentUri
        if (cur.isBlank()) return
        val base = playbackProgressDao.getByUri(cur)
            ?: PlaybackProgressEntity(videoUri = cur, videoTitle = uiState.value.currentTitle)
        playbackProgressDao.upsert(
            if (isPrimary) base.copy(primarySubtitleUri = uriStr) else base.copy(secondarySubtitleUri = uriStr)
        )
    }

    fun adjustSubtitleOffset(deltaMs: Long) {
        uiState.update { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)) }
    }

    fun updateTranscriptSearch(query: String) {
        uiState.update { it.copy(transcriptSearchQuery = query) }
    }

    fun toggleStudyMode() {
        val next = !uiState.value.studyModeEnabled
        val newSpeed = if (next) 0.8f else 1.0f
        exoPlayer.playbackParameters = PlaybackParameters(newSpeed)
        uiState.update {
            it.copy(
                studyModeEnabled = next,
                playbackSpeed = newSpeed,
                statusMessage = if (next) "تم تفعيل وضع المذاكرة (0.8x + أدوات A-B)" else "تم إيقاف وضع المذاكرة"
            )
        }
    }

    suspend fun openEyedropperForCurrentFrame() {
        val uri = uiState.value.currentUri
        if (uri.isBlank()) return
        val pos = exoPlayer.currentPosition
        frameColorEngine.extractFrame(uri, pos, maxWidth = 720)?.let { frame ->
            val palette = frameColorEngine.extractPalette(frame)
            uiState.update { it.copy(eyedropperBitmap = frame, paletteSwatches = palette) }
        }
    }

    fun sampleEyedropperPixel(normX: Float, normY: Float) {
        val bmp = uiState.value.eyedropperBitmap ?: return
        val (colorInt, hex) = frameColorEngine.samplePixelHex(bmp, normX, normY)
        uiState.update { it.copy(eyedropperColorInt = colorInt, eyedropperHex = hex) }
    }

    fun closeEyedropper() {
        uiState.update { it.copy(eyedropperBitmap = null) }
    }

    suspend fun refreshPaletteForFrame(uri: String, posMs: Long) {
        val frame = frameColorEngine.extractFrame(uri, posMs, maxWidth = 220) ?: return
        uiState.update { it.copy(paletteSwatches = frameColorEngine.extractPalette(frame)) }
    }
}
