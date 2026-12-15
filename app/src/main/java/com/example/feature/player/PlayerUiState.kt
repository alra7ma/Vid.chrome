package com.example.feature.player

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.model.AudioFxState
import com.example.data.model.ExtractedPaletteSwatches
import com.example.data.model.SubtitleCue
import com.example.data.model.VideoItem

enum class AspectMode(val labelAr: String) {
    FIT("ملاءمة (Fit)"),
    FILL("ملء الشاشة (Fill)"),
    ZOOM("تكبير (Zoom)"),
    RATIO_16_9("16:9")
}

enum class PlayerSheetType {
    NONE,
    AUDIO_EQ,
    COLORS_PALETTE,
    SUBTITLES_TRANSCRIPT,
    PLAYLIST_SLEEP,
    STUDY_AB_EXPORT
}

@Immutable
data class AudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

@Immutable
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
    val colorBrightness: Float = 0f,
    val colorContrast: Float = 1f,
    val colorSaturation: Float = 1f,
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
