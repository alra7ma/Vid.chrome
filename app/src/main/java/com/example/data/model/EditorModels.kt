package com.example.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class EditorAspectRatio(
    val labelAr: String,
    val ratioFloat: Float,
    val exportWidth: Int,
    val exportHeight: Int
) {
    RATIO_16_9("16:9 أفقي", 16f / 9f, 1920, 1080),
    RATIO_9_16("9:16 ريلز", 9f / 16f, 1080, 1920),
    RATIO_1_1("1:1 مربع", 1f, 1080, 1080),
    RATIO_4_5("4:5 إنستغرام", 4f / 5f, 1080, 1350),
    RATIO_2_35_1("2.35:1 سينما", 2.35f, 1920, 816),
    FREE("حر (الأصل)", 0f, 0, 0)
}

enum class SafeZoneOverlayMode(val labelAr: String) {
    NONE("بدون شبكة"),
    RULE_OF_THIRDS("قاعدة الأثلاث"),
    GOLDEN_RATIO("النسبة الذهبية"),
    REELS_SAFE_ZONE("مناطق أمان الريلز")
}

enum class TimelineEditMode(val labelAr: String) {
    RIPPLE("مغناطيسي (Ripple)"),
    OVERWRITE("ثابت (Overwrite)")
}

enum class SpeedRampPreset(val labelAr: String) {
    NONE("ثابت"),
    HERO_DIP("تباطؤ بطولي وسط اللقطة"),
    MONTAGE_BUILD("تسارع تدريجي للمونتاج"),
    FAST_IN_SLOW_OUT("دخول سريع ← تباطؤ ناعم"),
    SLOW_IN_FAST_OUT("دخول بطيء ← انطلاق سريع")
}

enum class CameraMotionPreset(val labelAr: String) {
    NONE("ثابت"),
    KEN_BURNS_ZOOM_IN("تقريب سينمائي (Ken Burns)"),
    KEN_BURNS_PAN_RIGHT("تحريك أفقي ناعم (Pan)"),
    JUMP_PUNCH_IN("تقريب قافز للشروحات (Punch-In)")
}

@Serializable
data class EditorClip(
    val id: String,
    val title: String,
    val sourceUri: String,
    val proxyUri: String = "",
    val isCompound: Boolean = false,
    val compoundChildren: List<EditorClip> = emptyList(),
    val isFreezeFrame: Boolean = false,
    val freezeImageUri: String = "",
    val isReversed: Boolean = false,
    val isBoomerang: Boolean = false,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 5_000L,
    val sourceDurationMs: Long = 5_000L,
    val timelineStartMs: Long = 0L,
    val speed: Float = 1.0f,
    val frameBlendingSlowMo: Boolean = false,
    val speedRampPreset: SpeedRampPreset = SpeedRampPreset.NONE,
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val eisSmoothingStrength: Float = 0f,
    val cameraMotion: CameraMotionPreset = CameraMotionPreset.NONE,
    val punchInScale: Float = 1.25f,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val width: Int = 1920,
    val height: Int = 1080,
    val sizeBytes: Long = 0L,
    val keyframes: List<Keyframe> = emptyList(),
    val transitionOut: ClipTransition = ClipTransition(),
    val colorGrading: ColorGradingConfig = ColorGradingConfig(),
    val shaderEffects: List<ShaderLayerConfig> = emptyList(),
    val isProcedural: Boolean = false,
    val proceduralType: ProceduralGeneratorType = ProceduralGeneratorType.NONE,
    val faceBlurEnabled: Boolean = false,
    val faceTracks: List<FaceTrackGroup> = emptyList(),
    val trackedObjects: List<TrackedObjectAttachment> = emptyList(),
    val manualBlurZones: List<ManualBlurZone> = emptyList(),
    val smartReframe: SmartReframeConfig = SmartReframeConfig()
) {
    val sourceSpanMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(250L)

    val effectiveDurationMs: Long
        get() {
            if (isCompound && compoundChildren.isNotEmpty()) {
                return compoundChildren.sumOf { it.effectiveDurationMs }
            }
            if (isFreezeFrame || isProcedural) return sourceSpanMs
            val baseSpan = if (isBoomerang) sourceSpanMs * 2L else sourceSpanMs
            val effectiveSpeed = when (speedRampPreset) {
                SpeedRampPreset.NONE -> speed.coerceIn(0.25f, 8.0f)
                SpeedRampPreset.HERO_DIP -> 0.85f
                SpeedRampPreset.MONTAGE_BUILD -> 1.45f
                SpeedRampPreset.FAST_IN_SLOW_OUT, SpeedRampPreset.SLOW_IN_FAST_OUT -> 1.15f
            }
            return (baseSpan / effectiveSpeed).toLong().coerceAtLeast(250L)
        }
}

@Serializable
data class EditorAudioLayer(
    val id: String,
    val title: String,
    val sourceUri: String,
    val timelineStartMs: Long = 0L,
    val durationMs: Long = 10_000L,
    val volume: Float = 0.8f,
    val isBeatTrack: Boolean = false
)

@Serializable
data class EditorOverlayLayer(
    val id: String,
    val label: String,
    val timelineStartMs: Long = 0L,
    val durationMs: Long = 3_000L,
    val linkedClipId: String = ""
)

@Serializable
data class CopiedClipAttributes(
    val speed: Float,
    val frameBlendingSlowMo: Boolean,
    val speedRampPreset: SpeedRampPreset,
    val rotationDegrees: Float,
    val flipHorizontal: Boolean,
    val flipVertical: Boolean,
    val eisSmoothingStrength: Float,
    val cameraMotion: CameraMotionPreset,
    val cropLeft: Float,
    val cropTop: Float,
    val cropRight: Float,
    val cropBottom: Float,
    val volume: Float,
    val isMuted: Boolean
)

@Serializable
data class EditorProjectState(
    val projectId: Long = 0L,
    val title: String = "مشروع مونتاج جديد",
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_16_9,
    val targetFps: Int = 30,
    val hdrToSdr: Boolean = true,
    val bpm: Int = 120,
    val beatOffsetMs: Long = 0L,
    val useProxyEditing: Boolean = false,
    val editMode: TimelineEditMode = TimelineEditMode.RIPPLE,
    val clips: List<EditorClip> = emptyList(),
    val audioLayers: List<EditorAudioLayer> = emptyList(),
    val overlayLayers: List<EditorOverlayLayer> = emptyList(),
    val pipLayers: List<EditorPipLayer> = emptyList(),
    val textOverlays: List<RichTextOverlay> = emptyList(),
    val motionGraphics: List<MotionGraphicItem> = emptyList(),
    val chapterMarkers: List<ChapterMarker> = emptyList(),
    val showChapterProgressBar: Boolean = false,
    val pathOverlays: List<AnimatedPathOverlay> = emptyList(),
    val stampWatermark: StampAndWatermarkConfig = StampAndWatermarkConfig(),
    val subtitleCues: List<EditableSubtitleCue> = emptyList(),
    val subtitleConfig: SubtitleConfig = SubtitleConfig(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val totalTimelineDurationMs: Long
        get() {
            val clipEnd = clips.maxOfOrNull { it.timelineStartMs + it.effectiveDurationMs } ?: 0L
            val overlayEnd = overlayLayers.maxOfOrNull { it.timelineStartMs + it.durationMs } ?: 0L
            val pipEnd = pipLayers.maxOfOrNull { it.timelineStartMs + it.durationMs } ?: 0L
            val textEnd = textOverlays.maxOfOrNull { it.endMs } ?: 0L
            val graphicEnd = motionGraphics.maxOfOrNull { it.endMs } ?: 0L
            val pathEnd = pathOverlays.maxOfOrNull { it.endMs } ?: 0L
            val subEnd = subtitleCues.maxOfOrNull { it.endMs } ?: 0L
            return maxOf(clipEnd, overlayEnd, pipEnd, textEnd, graphicEnd, pathEnd, subEnd)
        }
}

@Serializable
data class PortableProjectBundle(
    val formatVersion: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val appName: String = "Vidyohatek",
    val project: EditorProjectState
)

data class RenderEstimate(
    val estimatedDurationMs: Long,
    val estimatedSizeBytes: Long,
    val estimatedRenderSeconds: Int,
    val videoBitrateBps: Long,
    val resolutionLabel: String,
    val codecSummary: String
)

data class BlackOrFrozenSegment(
    val startMs: Long,
    val endMs: Long,
    val reasonAr: String
)

data class SceneAnalysisResult(
    val sceneCutTimestampsMs: List<Long>,
    val badSegments: List<BlackOrFrozenSegment>,
    val suggestedActiveStartMs: Long,
    val suggestedActiveEndMs: Long
)

object EditorJsonCodec {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encodeProject(project: EditorProjectState): String = json.encodeToString(project)

    fun decodeProject(raw: String): EditorProjectState? =
        runCatching { json.decodeFromString<EditorProjectState>(raw) }.getOrNull()

    fun encodePortableBundle(project: EditorProjectState): String =
        json.encodeToString(PortableProjectBundle(project = project))

    fun decodePortableBundle(raw: String): PortableProjectBundle? =
        runCatching { json.decodeFromString<PortableProjectBundle>(raw) }.getOrNull()
}

data class AudioSyncResult(
    val offsetMs: Long,
    val confidence: Float
)

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
)

data class MotionOffsetSample(
    val timeUs: Long,
    val shiftXNorm: Float,
    val shiftYNorm: Float
)
