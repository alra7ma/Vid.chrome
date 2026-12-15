package com.example.feature.capturestudio

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.example.data.model.ClapperboardSlateState
import com.example.data.model.ReactionLayoutMode
import com.example.data.model.ScreenRecordConfig
import com.example.data.model.SelfieSegMode

@Immutable
data class CaptureStudioUiState(
    val screenConfig: ScreenRecordConfig = ScreenRecordConfig(),

    val sourceReactionVideoUri: String = "",
    val recordedReactionCameraPath: String = "",
    val reactionLayout: ReactionLayoutMode = ReactionLayoutMode.PIP_TOP_END,
    val isRecordingReaction: Boolean = false,
    val isMergingReaction: Boolean = false,
    val reactionMergeProgress: Int = 0,
    val reactionOutputUri: String = "",

    val slate: ClapperboardSlateState = ClapperboardSlateState(),
    val slateClapClosed: Boolean = false,
    val slateFlashActive: Boolean = false,
    val slateClockText: String = "00:00:00:00",

    val segTargetUri: String = "",
    val segIsVideo: Boolean = false,
    val segCustomBgUri: String = "",
    val segMode: SelfieSegMode = SelfieSegMode.BLUR_BACKGROUND,
    val segBlurRadius: Int = 14,
    val isSegmenting: Boolean = false,
    val segProgress: Int = 0,
    val segPreviewBitmap: Bitmap? = null,
    val segOutputUri: String = "",

    val statusMessage: String? = null
)
