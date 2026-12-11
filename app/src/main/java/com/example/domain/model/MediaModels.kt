package com.example.domain.model

enum class MediaPermissionState(val titleAr: String, val descriptionAr: String) {
    GRANTED_FULL(
        titleAr = "وصول كامل للوسائط",
        descriptionAr = "يمكن للتطبيق فحص جميع مقاطع الفيديو وبناء الألبومات الذكية واكتشاف التكرار."
    ),
    GRANTED_PARTIAL(
        titleAr = "وصول محدد (Android 14+)",
        descriptionAr = "تم منح صلاحية لمقاطع محددة فقط. يمكنك إضافة المزيد أو منح الوصول الكامل."
    ),
    DENIED(
        titleAr = "يلزم إذن الوصول للفيديو",
        descriptionAr = "امنح صلاحية قراءة الفيديو، أو اختر مجلداً عبر SAF، أو استخدم منتقي النظام دون أذونات."
    )
}

enum class VideoOrientation(val labelAr: String) {
    PORTRAIT("طولي (9:16)"),
    LANDSCAPE("عرضي (16:9)"),
    SQUARE("مربع (1:1)")
}

data class VideoItem(
    val id: Long,
    val uriString: String,
    val title: String,
    val folderName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val formatLabel: String,
    val dateModifiedSec: Long,
    val bitrateBps: Long = 0L,
    val fps: Float = 0f,
    val isFavorite: Boolean = false,
    val tags: List<String> = emptyList(),
    val fromSafOrPicker: Boolean = false
) {
    val is4K: Boolean get() = maxOf(width, height) >= 3800 || minOf(width, height) >= 2100
    val is1080p: Boolean get() = !is4K && (maxOf(width, height) >= 1900 || minOf(width, height) >= 1060)
    val isHighFps: Boolean get() = fps >= 50f
    val orientation: VideoOrientation
        get() = when {
            width <= 0 || height <= 0 -> VideoOrientation.LANDSCAPE
            height > width -> VideoOrientation.PORTRAIT
            width > height -> VideoOrientation.LANDSCAPE
            else -> VideoOrientation.SQUARE
        }
}

enum class SmartAlbumType(val titleAr: String, val subtitleAr: String) {
    ALL("كل الفيديوهات", "جميع المقاطع المفهرسة"),
    ULTRA_HD_4K("دقة 4K فائقة", "مقاطع بدقة 2160p فأعلى"),
    FULL_HD_1080P("دقة 1080p", "جودة عالية قياسية"),
    HIGH_FPS_60("سلاسة 60fps", "معدلات إطارات مرتفعة"),
    PORTRAIT("مقاطع طولية", "ملائمة للستوري والريلز"),
    LANDSCAPE("مقاطع عرضية", "ملائمة لليوتيوب والسينما"),
    LARGE_FILES("ملفات ضخمة", "تستهلك مساحة تخزين كبيرة"),
    FAVORITES("المفضلة", "المقاطع المميزة بنجمة")
}

data class SmartAlbum(
    val type: SmartAlbumType,
    val count: Int,
    val totalSizeBytes: Long
)

enum class ResolutionFilter(val labelAr: String) {
    ALL("كل الدقات"),
    UHD_4K("4K"),
    FHD_1080("1080p"),
    HD_720("720p"),
    SD("أقل من 720p")
}

enum class OrientationFilter(val labelAr: String) {
    ALL("كل الاتجاهات"),
    PORTRAIT("طولي"),
    LANDSCAPE("عرضي"),
    SQUARE("مربع")
}

enum class DurationFilter(val labelAr: String) {
    ALL("كل المدد"),
    SHORT("قصير (< 1 د)"),
    MEDIUM("متوسط (1-5 د)"),
    LONG("طويل (> 5 د)")
}

enum class SortOption(val labelAr: String) {
    DATE_DESC("الأحدث أولاً"),
    SIZE_DESC("الأكبر حجماً"),
    DURATION_DESC("الأطول مدة"),
    NAME_ASC("الاسم (أ-ي)")
}

data class GalleryFilter(
    val query: String = "",
    val selectedAlbum: SmartAlbumType = SmartAlbumType.ALL,
    val formatFilter: String = "الكل",
    val resolutionFilter: ResolutionFilter = ResolutionFilter.ALL,
    val orientationFilter: OrientationFilter = OrientationFilter.ALL,
    val durationFilter: DurationFilter = DurationFilter.ALL,
    val minSizeMb: Int = 0,
    val selectedTag: String = "",
    val only60Fps: Boolean = false,
    val sortOption: SortOption = SortOption.DATE_DESC
)

enum class DuplicateMatchType(val labelAr: String) {
    EXACT_SHA256("تطابق تام (SHA-256)"),
    VISUAL_DHASH("تطابق بصري (إعادة ضغط / واتساب)")
}

data class DuplicateCandidate(
    val video: VideoItem,
    val sha256: String,
    val frameHashes: List<Long>,
    val hammingDistanceFromAnchor: Int
)

data class DuplicateGroup(
    val groupId: String,
    val matchType: DuplicateMatchType,
    val similarityPercent: Int,
    val candidates: List<DuplicateCandidate>,
    val potentialSavingsBytes: Long
)

data class FolderStorageBreakdown(
    val folderName: String,
    val videoCount: Int,
    val totalBytes: Long
)

data class StorageStats(
    val totalDeviceBytes: Long = 0L,
    val freeDeviceBytes: Long = 0L,
    val usedDeviceBytes: Long = 0L,
    val totalVideosCount: Int = 0,
    val totalVideosBytes: Long = 0L,
    val largeFilesCount: Int = 0,
    val largeFilesBytes: Long = 0L,
    val count4K: Int = 0,
    val count1080p: Int = 0,
    val countOtherRes: Int = 0,
    val folderBreakdowns: List<FolderStorageBreakdown> = emptyList()
)

enum class CodecDirection(val labelAr: String) {
    ENCODER("مُشفّر (Encoder)"),
    DECODER("فاك ترميز (Decoder)")
}

data class CodecCapabilityInfo(
    val codecName: String,
    val familyLabel: String, // H.264 / HEVC / AV1 / VP9
    val mimeType: String,
    val direction: CodecDirection,
    val isHardwareAccelerated: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFpsAt1080p: Int,
    val maxFpsAt4K: Int,
    val maxBitrateBps: Int,
    val supports10Bit: Boolean
)
