package com.example.data.model

import kotlinx.serialization.Serializable

enum class SlideshowTransitionType(val labelAr: String) {
    KEN_BURNS("تقريب سينمائي (Ken Burns)"),
    CROSS_FADE("تلاشي ناعم (Crossfade)"),
    SLIDE_LEFT("انزلاق أفقي (Slide)"),
    ZOOM_PULSE("نبض تكبير (Zoom)"),
    WIPE_HORIZONTAL("مسح تدريجي (Wipe)")
}

enum class ReelsTemplateStyle(val labelAr: String, val accentArgb: Long, val bgTopArgb: Long, val bgBottomArgb: Long) {
    NONE("أسلوب حر نظيف", 0xFF00E5A3L, 0xFF0A0F1CL, 0xFF131B2EL),
    DYNAMIC_TRAVEL("ريلز السفر واليوميات", 0xFF38BDF8L, 0xFF071324L, 0xFF0F2942L),
    LUXURY_GOLD("فخامة ذهبية داكنة", 0xFFF59E0BL, 0xFF141008L, 0xFF261C0BL),
    NEON_CYBER("نيون عصري حيوي", 0xFFEC4899L, 0xFF180A24L, 0xFF2B0E3EL)
}

enum class CollageGridLayout(val labelAr: String, val slotCount: Int) {
    SPLIT_2_VERTICAL("تقسيم ثنائي (1×2)", 2),
    TRIPLE_FEATURE("ثلاثي مميز (1+2)", 3),
    GRID_2X2("شبكة رباعية (2×2)", 4),
    GRID_3X2("شبكة سداسية (3×2)", 6)
}

enum class OverlayGeneratorMode(val labelAr: String) {
    COUNTDOWN_321("عد تنازلي سينمائي 3-2-1"),
    COUNTDOWN_10("مؤقت تنازلي 10 ثوانٍ"),
    PROGRESS_BAR_LINEAR("شريط تقدم أفقي احترافي"),
    PROGRESS_CIRCLE_RING("حلقة تقدم دائرية")
}

enum class OverlayBgTheme(val labelAr: String, val bgArgb: Int) {
    GREEN_SCREEN("كروما خضراء للتركيب", 0xFF00FF00.toInt()),
    BLUE_SCREEN("كروما زرقاء", 0xFF0000FF.toInt()),
    DARK_STUDIO("خلفية داكنة مباشرة", 0xFF0A0F1A.toInt())
}

@Serializable
data class SlideshowSlideItem(
    val id: String,
    val imageUri: String,
    val durationMs: Long = 2500L,
    val caption: String = ""
)

data class BeatSyncAnalysis(
    val detectedBpm: Int,
    val beatTimestampsMs: List<Long>,
    val energyPeaksCount: Int
)

data class HighlightSegmentPlan(
    val sourceUri: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val motionScore: Float
)

data class FastPromoSpec(
    val brandName: String = "فيديوهاتك",
    val headline: String = "عرض خاص لفترة محدودة",
    val badgeText: String = "خصم 40%",
    val ctaText: String = "اطلب الآن أو اشترك",
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
    val style: ReelsTemplateStyle = ReelsTemplateStyle.LUXURY_GOLD,
    val imageUris: List<String> = emptyList(),
    val slideDurationMs: Long = 2400L
)

enum class VideoCompressionCodec(val mimeType: String, val labelAr: String, val sizeMultiplier: Float) {
    H264_AVC("video/avc", "H.264 (توافق شامل)", 1.0f),
    HEVC_H265("video/hevc", "HEVC / H.265 (توفير ~50% حجم)", 0.56f)
}

enum class CompressionResolutionPreset(val maxHeight: Int, val labelAr: String) {
    ORIGINAL(0, "الدقة الأصلية"),
    P1080(1080, "1080p Full HD"),
    P720(720, "720p HD (متوازن)"),
    P480(480, "480p (خفيف وسريع)"),
    P360(360, "360p (أقصى ضغط)")
}

enum class PlatformCompressionPreset(
    val labelAr: String,
    val resolution: CompressionResolutionPreset,
    val codec: VideoCompressionCodec,
    val targetBitrateKbps: Int,
    val targetFps: Int,
    val targetMbHint: Int? = null
) {
    CUSTOM("مخصص يدوي", CompressionResolutionPreset.P720, VideoCompressionCodec.H264_AVC, 2500, 30),
    WHATSAPP_STATUS("واتساب سريع (≤16MB)", CompressionResolutionPreset.P720, VideoCompressionCodec.H264_AVC, 1600, 30, 15),
    INSTAGRAM_REELS("إنستغرام ريلز", CompressionResolutionPreset.P1080, VideoCompressionCodec.H264_AVC, 4500, 30),
    TIKTOK_HD("تيك توك عالي الدقة", CompressionResolutionPreset.P1080, VideoCompressionCodec.H264_AVC, 5000, 30),
    YOUTUBE_SAVER("يوتيوب HEVC موفّر", CompressionResolutionPreset.P1080, VideoCompressionCodec.HEVC_H265, 3500, 30),
    TELEGRAM_COMPACT("تيليجرام موفّر", CompressionResolutionPreset.P720, VideoCompressionCodec.HEVC_H265, 1400, 30)
}

data class CompressionPlanEstimate(
    val estimatedSizeBytes: Long,
    val calculatedVideoBitrateBps: Int,
    val audioBitrateBps: Int,
    val recommendedMaxHeight: Int,
    val compressionRatioPercent: Int
)

enum class VideoSplitMode(val labelAr: String) {
    STATUS_30S("حالات واتساب (30 ثانية)"),
    STORIES_60S("ستوري وريلز (60 ثانية)"),
    CUSTOM_DURATION("مدة ثابتة بالثواني"),
    EQUAL_PARTS("تقسيم لعدد متساوٍ"),
    MAX_SIZE_MB("حسب الحد الأقصى للحجم (MB)"),
    CHAPTER_TIMESTAMPS("حسب طوابع الفصول الزمنية")
}

enum class LosslessContainerFormat(val ext: String, val mimeType: String, val labelAr: String) {
    MP4("mp4", "video/mp4", "MP4 (الأوسع توافقاً)"),
    MOV("mov", "video/quicktime", "MOV (أجهزة أبل والمونتاج)"),
    MKV("mkv", "video/x-matroska", "MKV (ماتروسكا مرن)")
}

@Serializable
enum class BatchJobType(val labelAr: String) {
    COMPRESS_VIDEO("ضغط الفيديو الذكي"),
    MULTI_ASPECT_EXPORT("تصدير متعدد المقاسات"),
    BATCH_INTRO_OUTRO("ختم المقدمة والخاتمة الجماعي"),
    SPLIT_VIDEO("تقسيم الفيديو"),
    LOSSLESS_FAST_START("تهيئة MP4 Fast-Start")
}

data class VideoProbeSummary(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val bitrateBps: Long
)

data class LosslessOperationOutput(
    val outputUris: List<String>,
    val outputNames: List<String>,
    val totalOutputBytes: Long,
    val note: String? = null
)

data class FastStartResult(
    val relocated: Boolean,
    val moovSizeBytes: Int,
    val updatedChunkOffsetsCount: Int
)
