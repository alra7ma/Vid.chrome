package com.example.data.editor

import kotlinx.serialization.Serializable

enum class KeyframeProperty(val labelAr: String, val defaultVal: Float) {
    POS_X("الموضع الأفقي X", 0f),
    POS_Y("الموضع العمودي Y", 0f),
    SCALE("الحجم Scale", 1f),
    ROTATION("الدوران Rotation", 0f),
    OPACITY("الشفافية Opacity", 1f)
}

enum class EasingCurve(val labelAr: String) {
    LINEAR("خطي (Linear)"),
    EASE_IN_OUT("ناعم (Ease-In-Out)"),
    BOUNCE("ارتداد (Bounce)"),
    SPRING("نابض (Spring)")
}

@Serializable
data class Keyframe(
    val id: String,
    val timeOffsetMs: Long,
    val property: KeyframeProperty,
    val value: Float,
    val easing: EasingCurve = EasingCurve.EASE_IN_OUT
)

enum class TransitionType(val labelAr: String) {
    NONE("بدون انتقال"),
    CROSS_DISSOLVE("تلاشي متقاطع (Dissolve)"),
    FADE_BLACK("تلاشي للأسود (Fade)"),
    WIPE_LEFT("مسح أفقي (Wipe)"),
    RADIAL_REVEAL("كشف دائري (Radial)"),
    SLIDE_LEFT("انزلاق سينمائي (Slide)"),
    ZOOM_IN("تقريب انتقالي (Zoom)"),
    DIAGONAL_WIPE("تقسيم مائل (Diagonal)")
}

@Serializable
data class ClipTransition(
    val type: TransitionType = TransitionType.NONE,
    val durationMs: Long = 800L
)

enum class ShapeMaskType(val labelAr: String) {
    NONE("بدون قناع"),
    CIRCLE("دائرة"),
    ROUNDED_RECT("مستطيل دائري"),
    STAR("نجمة خماسية"),
    SOFT_GRADIENT("تدرج خطي ناعم"),
    DIAGONAL_SPLIT("تقسيم مائل")
}

enum class BlendMode(val labelAr: String, val shaderIndex: Int) {
    NORMAL("عادي (Normal)", 0),
    SCREEN("إضاءة (Screen)", 1),
    MULTIPLY("ضرب داكن (Multiply)", 2),
    OVERLAY("تراكب (Overlay)", 3),
    ADD("جمع ضوئي (Add)", 4)
}

@Serializable
data class ChromaKeyConfig(
    val enabled: Boolean = false,
    val keyColorRgb: Long = 0xFF00D830L,
    val similarity: Float = 0.28f,
    val smoothness: Float = 0.14f,
    val spillSuppression: Float = 0.65f
)

@Serializable
data class PerspectiveWarpCorners(
    val enabled: Boolean = false,
    val topLeftX: Float = 0f,
    val topLeftY: Float = 0f,
    val topRightX: Float = 1f,
    val topRightY: Float = 0f,
    val bottomLeftX: Float = 0f,
    val bottomLeftY: Float = 1f,
    val bottomRightX: Float = 1f,
    val bottomRightY: Float = 1f
)

@Serializable
data class EditorPipLayer(
    val id: String,
    val title: String,
    val sourceUri: String,
    val timelineStartMs: Long = 0L,
    val durationMs: Long = 5_000L,
    val posX: Float = 0.52f,
    val posY: Float = 0.12f,
    val scale: Float = 0.42f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1.0f,
    val blendMode: BlendMode = BlendMode.NORMAL,
    val shapeMask: ShapeMaskType = ShapeMaskType.NONE,
    val maskFeather: Float = 0.08f,
    val maskInvert: Boolean = false,
    val chromaKey: ChromaKeyConfig = ChromaKeyConfig(),
    val perspectiveWarp: PerspectiveWarpCorners = PerspectiveWarpCorners(),
    val keyframes: List<Keyframe> = emptyList()
)

@Serializable
data class ColorWheelValue(
    val hueDeg: Float = 0f,
    val saturation: Float = 0f, // 0..1
    val lift: Float = 0f        // -0.5..0.5
)

@Serializable
data class ColorGradingConfig(
    val brightness: Float = 0f,          // -0.5..0.5
    val contrast: Float = 1f,            // 0.5..1.8
    val saturation: Float = 1f,          // 0..2
    val temperature: Float = 0f,         // -1..1 (cool..warm)
    val tint: Float = 0f,                // -1..1 (green..magenta)
    val vignette: Float = 0f,            // 0..1
    val clarity: Float = 0f,             // 0..1
    val shadowsWheel: ColorWheelValue = ColorWheelValue(),
    val midtonesWheel: ColorWheelValue = ColorWheelValue(),
    val highlightsWheel: ColorWheelValue = ColorWheelValue(),
    val colorSplashEnabled: Boolean = false,
    val colorSplashHueDeg: Float = 10f,
    val colorSplashTolerance: Float = 28f,
    val duotoneEnabled: Boolean = false,
    val duotoneShadowRgb: Long = 0xFF141B4DL,
    val duotoneHighlightRgb: Long = 0xFFFFB703L,
    val lutPresetId: String = "",
    val customLutName: String = "",
    val customLutRaw: String = "",
    val lutIntensity: Float = 0.85f,
    val reinhardApplied: Boolean = false,
    val reinhardShiftR: Float = 0f,
    val reinhardShiftG: Float = 0f,
    val reinhardShiftB: Float = 0f,
    val reinhardScaleR: Float = 1f,
    val reinhardScaleG: Float = 1f,
    val reinhardScaleB: Float = 1f
)

enum class GlShaderEffectType(val labelAr: String, val categoryAr: String, val code: Int) {
    GLITCH("جلتش رقمي (Glitch)", "عدسة وحركة", 1),
    RGB_SPLIT("فصل الألوان (RGB Split)", "عدسة وحركة", 2),
    CAMERA_SHAKE("اهتزاز سينمائي (Shake)", "عدسة وحركة", 3),
    ZOOM_BLUR("تمويه التقريب (Zoom Blur)", "عدسة وحركة", 4),
    RADIAL_SPIN_BLUR("دوران شعاعي (Spin Blur)", "عدسة وحركة", 5),
    MOTION_TRAILS("أثر الحركة (Motion Trails)", "عدسة وحركة", 6),
    PIXELATE("بيكسل (Pixelate)", "عدسة وحركة", 7),
    RETRO_VHS("شريط قديم (Retro VHS)", "عدسة وحركة", 8),
    BLOOM("توهج ضوئي (Bloom)", "عدسة وحركة", 9),
    BEAT_ZOOM_PULSE("نبض الإيقاع (Beat Pulse)", "عدسة وحركة", 10),
    ATMOSPHERIC_DEHAZE("إزالة الضباب (Dehaze)", "عدسة وحركة", 11),
    TILT_SHIFT_MINIATURE("تركيز مصغر (Tilt-Shift)", "عدسة وحركة", 12),
    FISHEYE_CORRECTION("تصحيح عين السمكة (Fisheye)", "عدسة وحركة", 13),
    LOW_LIGHT_GAMMA_LIFT("تحسين الإضاءة الليلية", "عدسة وحركة", 14),
    DE_FLICKER("تقليل وميض LED (De-Flicker)", "عدسة وحركة", 15),
    WATER_MIRROR("مرآة مائية (Water Mirror)", "فني وتشويه", 16),
    KALEIDOSCOPE("كاليدوسكوب (Kaleidoscope)", "فني وتشويه", 17),
    SKETCH("رسم بقلم الرصاص (Sketch)", "فني وتشويه", 18),
    COMIC("كوميكس (Comic)", "فني وتشويه", 19),
    ASCII_MATRIX_RETRO("مصفوفة ASCII Retro", "فني وتشويه", 20),
    THERMAL_VISION("رؤية حرارية (Thermal)", "فني وتشويه", 21),
    NIGHT_VISION("رؤية ليلية (Night Vision)", "فني وتشويه", 22),
    FILM_GRAIN_DUST("حبيبات وخدوش الفيلم", "فني وتشويه", 23)
}

@Serializable
data class ShaderLayerConfig(
    val type: GlShaderEffectType,
    val intensity: Float = 0.7f
)

enum class ProceduralGeneratorType(val labelAr: String, val code: Int) {
    NONE("فيديو عادي", 0),
    ANIMATED_GRADIENT("تدرجات لونية متموجة", 1),
    NEON_WAVES("موجات نيون متحركة", 2),
    FLOATING_PARTICLES("جسيمات ضوئية متطايرة", 3),
    RETRO_GRID("شبكة ريترو ثلاثية الأبعاد", 4),
    COLOR_NEBULA("سديم كوني متغير", 5),
    CINEMA_COUNTDOWN("العد التنازلي السينمائي 3-2-1", 6)
}

data class VideoScopeData(
    val redHistogram: FloatArray = FloatArray(64),
    val greenHistogram: FloatArray = FloatArray(64),
    val blueHistogram: FloatArray = FloatArray(64),
    val lumaWaveformColumns: List<FloatArray> = emptyList(), // 48 cols x 24 luma rows
    val highlightClippedPct: Float = 0f,
    val shadowCrushedPct: Float = 0f
)
