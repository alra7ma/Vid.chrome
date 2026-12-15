package com.example.data.model

import android.graphics.Bitmap
import kotlinx.serialization.Serializable

@Serializable
data class TrackedBoxFrame(
    val timeOffsetMs: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

@Serializable
data class FaceTrackGroup(
    val faceId: Int,
    val labelAr: String,
    val excludedFromBlur: Boolean = false,
    val frames: List<TrackedBoxFrame> = emptyList()
)

enum class ObjectAttachMode(val labelAr: String) {
    BLUR("تغبيش متحرك"),
    ARROW("سهم توضيحي"),
    TEXT_LABEL("وسم نصي فوق الجسم")
}

@Serializable
data class TrackedObjectAttachment(
    val id: String,
    val label: String,
    val mode: ObjectAttachMode = ObjectAttachMode.BLUR,
    val overlayText: String = "عنصر متتبع",
    val colorArgb: Long = 0xFFFFD166L,
    val frames: List<TrackedBoxFrame> = emptyList()
)

@Serializable
data class ManualBlurZone(
    val id: String,
    val title: String = "منطقة طمس",
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val width: Float = 0.28f,
    val height: Float = 0.22f,
    val blurStrength: Float = 0.85f,
    val keyframes: List<Keyframe> = emptyList()
)

@Serializable
data class SmartReframePoint(
    val timeOffsetMs: Long,
    val focalCenterX: Float
)

@Serializable
data class SmartReframeConfig(
    val enabled: Boolean = false,
    val points: List<SmartReframePoint> = emptyList()
)

data class SmilingFrameCandidate(
    val timestampMs: Long,
    val smileScore: Float,
    val eyesOpenScore: Float,
    val combinedScore: Float,
    val thumbnail: Bitmap
)

enum class EditorFontChoice(val labelAr: String) {
    CAIRO("خط القاهرة (Cairo)"),
    TAJAWAL("خط تجوال (Tajawal)"),
    JETBRAINS_MONO("خط تقني (Mono)")
}

enum class TextAnimationStyle(val labelAr: String) {
    NONE("ظهور ثابت"),
    TYPEWRITER("الآلة الكاتبة"),
    FADE_IN("تلاشي ناعم"),
    SLIDE_UP("انزلاق سينمائي"),
    CURVED_ARC("نص منحني مقوس")
}

@Serializable
data class RichTextOverlay(
    val id: String,
    val text: String,
    val font: EditorFontChoice = EditorFontChoice.CAIRO,
    val animation: TextAnimationStyle = TextAnimationStyle.TYPEWRITER,
    val colorArgb: Long = 0xFFFFFFFFL,
    val strokeColorArgb: Long = 0xFF0A0D14L,
    val strokeWidth: Float = 4f,
    val shadowEnabled: Boolean = true,
    val glowEnabled: Boolean = false,
    val glowColorArgb: Long = 0xFF00E5A3L,
    val posX: Float = 0.5f,
    val posY: Float = 0.78f,
    val fontSizeSp: Float = 36f,
    val startMs: Long = 0L,
    val endMs: Long = 4_000L,
    val isVideoInsideTextMatte: Boolean = false
)

enum class MotionTemplateType(val labelAr: String) {
    INTRO_CINEMA("شاشة بداية احترافية (Intro)"),
    OUTRO_THANKS("شاشة ختام واشتراك (Outro)"),
    LOWER_THIRD_NAME("شريط تعريفي سفلي (Lower Third)"),
    FOLLOW_SUBSCRIBE_POPUP("رسوم متابعة وإعجاب متحركة"),
    STAT_COUNTER_CARD("بطاقة إحصائيات وأرقام متحركة"),
    ANIMATED_QUOTE_CARD("بطاقة اقتباس سينمائية"),
    DYNAMIC_QR_CODE("رمز QR ديناميكي تفاعلي")
}

@Serializable
data class MotionGraphicItem(
    val id: String,
    val type: MotionTemplateType,
    val primaryText: String,
    val secondaryText: String = "",
    val qrPayload: String = "",
    val accentColorArgb: Long = 0xFF00E5A3L,
    val startMs: Long = 0L,
    val endMs: Long = 4_500L,
    val posX: Float = 0.5f,
    val posY: Float = 0.80f
)

@Serializable
data class ChapterMarker(
    val id: String,
    val title: String,
    val startMs: Long
)

@Serializable
data class NormalizedPathPoint(
    val x: Float,
    val y: Float
)

@Serializable
data class AnimatedPathOverlay(
    val id: String,
    val title: String = "رسم توضيحي",
    val points: List<NormalizedPathPoint> = emptyList(),
    val colorArgb: Long = 0xFFFF4D6DL,
    val strokeWidthPx: Float = 8f,
    val startMs: Long = 0L,
    val endMs: Long = 5_000L,
    val animateReveal: Boolean = true
)

enum class WatermarkMotionMode(val labelAr: String) {
    NONE("بدون علامة مائية"),
    STATIC("علامة ثابتة"),
    BOUNCING_ANTI_PIRACY("حماية متحركة ارتدادية (Anti-Piracy)")
}

@Serializable
data class StampAndWatermarkConfig(
    val burnedTimecodeEnabled: Boolean = false,
    val includeDateStamp: Boolean = false,
    val watermarkText: String = "",
    val watermarkMode: WatermarkMotionMode = WatermarkMotionMode.NONE,
    val watermarkOpacity: Float = 0.45f,
    val watermarkCornerIndex: Int = 1
)

@Serializable
data class EditableSubtitleCue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Serializable
data class SubtitleConfig(
    val burnInEnabled: Boolean = false,
    val karaokeEnabled: Boolean = false,
    val font: EditorFontChoice = EditorFontChoice.CAIRO,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val highlightColorArgb: Long = 0xFFFFD166L,
    val fontSizeSp: Float = 26f
)

data class FaceScanResult(
    val tracks: List<FaceTrackGroup>,
    val faceThumbnails: Map<Int, Bitmap>
)

data class Stage6RenderedFrame(
    val hasOverlay: Boolean,
    val hasTextMatte: Boolean
)
