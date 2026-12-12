package com.example.data.stage9

import android.graphics.Bitmap
import com.example.data.stage8.VideoCompressionCodec

data class MediaHealthReport(
    val uriString: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val fps: Float,
    val videoCodec: String,
    val audioCodec: String,
    val videoBitrateBps: Long,
    val audioBitrateBps: Long,
    val audioSampleRateHz: Int,
    val audioChannels: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val sha256Hex: String,
    val hasMoovFirst: Boolean,
    val containerType: String,
    val metadataTagsFound: List<String>,
    val healthScore: Int,
    val healthNotes: List<String>
) {
    val effectiveWidth: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width
    val effectiveHeight: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height
    val aspectRatio: Float get() = effectiveWidth.toFloat().coerceAtLeast(1f) / effectiveHeight.toFloat().coerceAtLeast(1f)
}

enum class TargetSocialPlatform(
    val labelAr: String,
    val targetAspect: Float,
    val maxDurationMs: Long,
    val maxSizeMb: Float,
    val recommendedWidth: Int,
    val recommendedHeight: Int,
    val enforceVerticalAspect: Boolean,
    val safeTopPct: Float,
    val safeBottomPct: Float,
    val safeRightPct: Float
) {
    YOUTUBE_SHORTS(
        labelAr = "يوتيوب شورتس",
        targetAspect = 9f / 16f,
        maxDurationMs = 60_000L,
        maxSizeMb = 256f,
        recommendedWidth = 1080,
        recommendedHeight = 1920,
        enforceVerticalAspect = true,
        safeTopPct = 0.14f,
        safeBottomPct = 0.22f,
        safeRightPct = 0.14f
    ),
    TIKTOK(
        labelAr = "تيك توك",
        targetAspect = 9f / 16f,
        maxDurationMs = 600_000L,
        maxSizeMb = 287f,
        recommendedWidth = 1080,
        recommendedHeight = 1920,
        enforceVerticalAspect = true,
        safeTopPct = 0.13f,
        safeBottomPct = 0.25f,
        safeRightPct = 0.16f
    ),
    INSTAGRAM_REELS(
        labelAr = "إنستغرام ريلز",
        targetAspect = 9f / 16f,
        maxDurationMs = 90_000L,
        maxSizeMb = 150f,
        recommendedWidth = 1080,
        recommendedHeight = 1920,
        enforceVerticalAspect = true,
        safeTopPct = 0.14f,
        safeBottomPct = 0.24f,
        safeRightPct = 0.14f
    ),
    WHATSAPP_STATUS(
        labelAr = "واتساب (حالة/إرسال)",
        targetAspect = 9f / 16f,
        maxDurationMs = 30_000L,
        maxSizeMb = 16f,
        recommendedWidth = 720,
        recommendedHeight = 1280,
        enforceVerticalAspect = false,
        safeTopPct = 0.10f,
        safeBottomPct = 0.16f,
        safeRightPct = 0.05f
    ),
    TELEGRAM_VIDEO(
        labelAr = "تيليجرام",
        targetAspect = 16f / 9f,
        maxDurationMs = 3_600_000L,
        maxSizeMb = 2000f,
        recommendedWidth = 1920,
        recommendedHeight = 1080,
        enforceVerticalAspect = false,
        safeTopPct = 0.06f,
        safeBottomPct = 0.08f,
        safeRightPct = 0.04f
    )
}

data class ComplianceIssue(
    val code: String,
    val messageAr: String,
    val isBlocker: Boolean
)

data class PlatformComplianceResult(
    val platform: TargetSocialPlatform,
    val isCompliant: Boolean,
    val issues: List<ComplianceIssue>,
    val recommendedCodec: VideoCompressionCodec,
    val recommendedMaxHeight: Int,
    val recommendedMaxMb: Float?,
    val requiresVerticalCrop: Boolean,
    val recommendedMaxDurationMs: Long?
)

data class VisualDiffMetrics(
    val mse: Double,
    val psnrDb: Double,
    val diffPercent: Float,
    val diffHeatmapBitmap: Bitmap
)

data class OcrFrameResult(
    val fullText: String,
    val blocksCount: Int,
    val timestampMs: Long
)

enum class ThumbnailLayoutMode(val labelAr: String) {
    STANDARD("تصميم قياسي 16:9"),
    SPLIT_SCREEN("انقسام ثنائي (قبل/بعد)"),
    PHONE_MOCKUP("إطار هاتف أنيق (Mockup)")
}

data class ThumbnailDesignSpec(
    val layoutMode: ThumbnailLayoutMode = ThumbnailLayoutMode.STANDARD,
    val headlineAr: String = "الدليل الكامل خطوة بخطوة",
    val subheadAr: String = "إنتاج احترافي في فيديوهاتك",
    val badgeText: String = "جديد 2026",
    val qrPayload: String = "",
    val accentColorInt: Int = 0xFFF5A623.toInt(),
    val textColorInt: Int = 0xFFFFFFFF.toInt(),
    val bgGradientTopInt: Int = 0xFF0B1120.toInt(),
    val bgGradientBottomInt: Int = 0xFF1E293B.toInt(),
    val useCairoFont: Boolean = true,
    val splitDiagonal: Boolean = true
)

data class GifExportConfig(
    val startMs: Long = 0L,
    val endMs: Long = 5_000L,
    val speedMultiplier: Float = 1.0f,
    val reverse: Boolean = false,
    val fps: Int = 12,
    val widthPx: Int = 360,
    val floydSteinbergDither: Boolean = true
)

data class AnimatedWebpStickerSpec(
    val startMs: Long = 0L,
    val endMs: Long = 4_000L,
    val sizePx: Int = 512,
    val fps: Int = 12,
    val reverse: Boolean = false,
    val quality: Int = 80
)
