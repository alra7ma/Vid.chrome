package com.example.feature.editor

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.example.data.local.editor.RenderEstimator
import com.example.data.model.AudioSyncResult
import com.example.data.model.CameraMotionPreset
import com.example.data.model.CopiedClipAttributes
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.ObjectAttachMode
import com.example.data.model.RenderEstimate
import com.example.data.model.SafeZoneOverlayMode
import com.example.data.model.SceneAnalysisResult
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.VideoScopeData
import kotlinx.serialization.Serializable

enum class EditorToolTab(val labelAr: String) {
    TIMELINE_CUT("قص وإيقاع"),
    AI_PRIVACY_SYNC("ذكاء ومزامنة"),
    TEXT_GRAPHICS("نصوص وقوالب"),
    SUBTITLES_SRT("الترجمة وSRT"),
    COLOR_LAB("مختبر الألوان"),
    GLSL_SHADERS("فلاتر Shaders"),
    PIP_CHROMA("PIP وكروما"),
    KEYFRAMES_TRANSITIONS("حركة وانتقالات"),
    PROCEDURAL_BG("خلفيات 3-2-1"),
    SPEED_MOTION("السرعة والعكس"),
    FRAME_STABILIZE("الأبعاد والتثبيت"),
    SMART_PROXY("ذكاء وبروكسي"),
    PROJECT_TEMPLATES("قوالب وحفظ")
}

@Serializable
data class EditorTemplatePayload(
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_16_9,
    val targetFps: Int = 30,
    val hdrToSdr: Boolean = true,
    val bpm: Int = 120,
    val speed: Float = 1.0f,
    val cameraMotion: CameraMotionPreset = CameraMotionPreset.NONE,
    val eisSmoothingStrength: Float = 0f
)

@Immutable
data class EditorUiState(
    val project: EditorProjectState = EditorProjectState(),
    val selectedClipId: String? = null,
    val selectedPipId: String? = null,
    val multiSelectedClipIds: Set<String> = emptySet(),
    val copiedAttributes: CopiedClipAttributes? = null,
    val safeZoneMode: SafeZoneOverlayMode = SafeZoneOverlayMode.NONE,
    val activeTab: EditorToolTab = EditorToolTab.TIMELINE_CUT,
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val timelinePxPerSec: Float = 56f,
    val beatSnapEnabled: Boolean = true,
    val splitCompareEnabled: Boolean = false,
    val splitCompareX: Float = 0.5f,
    val zebraWarningEnabled: Boolean = false,
    val showVideoScopes: Boolean = false,
    val liveScopes: VideoScopeData = VideoScopeData(),
    val isEyedropperActive: Boolean = false,
    val isCornerWarpEditActive: Boolean = false,
    val faceScanThumbnails: Map<Int, Bitmap> = emptyMap(),
    val smilingCandidates: List<SmilingFrameCandidate> = emptyList(),
    val isObjectTrackPickMode: Boolean = false,
    val pendingObjectAttachMode: ObjectAttachMode = ObjectAttachMode.BLUR,
    val pendingObjectOverlayText: String = "عنصر متتبع",
    val isFreehandDrawMode: Boolean = false,
    val freehandPendingPoints: List<NormalizedPathPoint> = emptyList(),
    val freehandDrawColorArgb: Long = 0xFFFF4D6DL,
    val isListeningDictation: Boolean = false,
    val lastAudioSyncInfo: AudioSyncResult? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val thumbnailsByClipId: Map<String, List<Bitmap>> = emptyMap(),
    val fullExportEstimate: RenderEstimate = RenderEstimator.estimate(EditorProjectState(), false),
    val proxyEstimate: RenderEstimate = RenderEstimator.estimate(EditorProjectState(), true),
    val sceneAnalysis: SceneAnalysisResult? = null,
    val isBusy: Boolean = false,
    val busyLabel: String = "",
    val exportProgressPercent: Int = 0,
    val lastExportedUri: String? = null,
    val statusMessage: String? = null
) {
    val selectedClip: EditorClip?
        get() = project.clips.firstOrNull { it.id == selectedClipId } ?: project.clips.firstOrNull()

    val selectedPip: EditorPipLayer?
        get() = project.pipLayers.firstOrNull { it.id == selectedPipId } ?: project.pipLayers.firstOrNull()
}
