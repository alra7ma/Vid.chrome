package com.example.data.model

enum class EqPreset(val labelAr: String) {
    NORMAL("متوازن"),
    CINEMA("سينمائي"),
    NIGHT_DIALOGUE("حوارات ليلية"),
    BASS_BOOST("جهير عميق")
}

data class AudioFxState(
    val isSupported: Boolean = false,
    val loudnessGainMb: Int = 0,
    val bandCount: Int = 0,
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val bandCenterHz: List<Int> = emptyList(),
    val bandLevelsMb: List<Int> = emptyList(),
    val activePreset: EqPreset = EqPreset.NORMAL
)

data class ClipExportResult(
    val success: Boolean,
    val outputUriString: String = "",
    val outputName: String = "",
    val errorMessage: String? = null
)

data class ExtractedPaletteSwatches(
    val dominantHex: String,
    val vibrantHex: String,
    val darkVibrantHex: String,
    val lightVibrantHex: String,
    val mutedHex: String,
    val dominantInt: Int,
    val vibrantInt: Int,
    val darkVibrantInt: Int
)

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

enum class TaskCategory(val labelAr: String) {
    CLIP_EXPORT("قص وتصدير"),
    GIF_CAPTURE("التقاط GIF"),
    WIFI_TRANSFER("نقل لاسلكي"),
    REMOTE_DOWNLOAD("تنزيل عن بُعد"),
    DLNA_CAST("بث التلفاز"),
    AUTOMATION_PIPELINE("وصفة أتمتة"),
    MEDIA_SCAN("فحص الوسائط"),
    AUDIO_STUDIO("استوديو الصوت"),
    AUTO_CREATION("صناعة تلقائية"),
    BATCH_COMPRESS("ضغط وتغليف"),
    VIDEO_DOCTOR("طبيب الفيديو والمنصات"),
    THUMBNAIL_OCR("المصغرات والـ OCR"),
    CAPTURE_STUDIO("التصوير والتسجيل والملقن"),
    SECURITY_VAULT("الخزنة والأمان")
}

data class ActiveTaskState(
    val id: String,
    val title: String,
    val detail: String,
    val category: TaskCategory,
    val progress: Float = 0f,
    val isIndeterminate: Boolean = true,
    val startedAt: Long = System.currentTimeMillis()
)

enum class PipelineStepAction(val titleAr: String, val subtitleAr: String) {
    REFRESH_LIBRARY("تحديث فهرسة المكتبة", "إعادة مسح ملفات الفيديو من الجهاز"),
    SCAN_DUPLICATES("كشف المقاطع المكررة", "تحليل بصمة SHA-256 و dHash"),
    AUDIT_STORAGE("تدقيق المساحة والتخزين", "حساب أحجام المجلدات والملفات الضخمة"),
    INSPECT_CODECS("فحص وحدات الترميز", "استعلام H.264 / HEVC / AV1 من العتاد"),
    START_WIFI_PORTAL("تشغيل بوابة Wi-Fi", "بدء خادم النقل المحلي ورمز QR"),
    DISCOVER_DLNA("استكشاف شاشات DLNA", "البحث عن التلفاز عبر SSDP"),
    CLEAR_HASH_CACHE("تنظيف ذاكرة البصمات", "مسح كاش البصمات لإعادة الفحص من الصفر"),
    CREATE_REVIEW_DRAFT("إنشاء مسودة مراجعة", "حفظ مسودة مشروع للمراجعة السريعة")
}

data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val locationUrl: String,
    val avTransportControlUrl: String
)

data class DlnaActionResult(
    val success: Boolean,
    val message: String
)

data class WifiPortalState(
    val isRunning: Boolean = false,
    val serverUrl: String = "",
    val ipAddress: String = "",
    val port: Int = 8765,
    val uploadedCount: Int = 0,
    val lastClientEvent: String = ""
)
