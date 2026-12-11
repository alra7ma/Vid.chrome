package com.example.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable data object Studio : AppRoute
    @Serializable data object Gallery : AppRoute
    @Serializable data object ToolsHub : AppRoute
    @Serializable data object Settings : AppRoute

    // Stage 1 Active Screens
    @Serializable data object DuplicateFinder : AppRoute
    @Serializable data object StorageDashboard : AppRoute
    @Serializable data object LargeFiles : AppRoute
    @Serializable data object CodecInspector : AppRoute

    // Stage 2 Active Screens
    @Serializable data class VideoPlayer(val videoUri: String, val videoTitle: String = "") : AppRoute
    @Serializable data object WifiShare : AppRoute
    @Serializable data class DlnaCast(val videoUri: String = "", val videoTitle: String = "") : AppRoute
    @Serializable data object TaskCenter : AppRoute

    // Stage 3 Active Screens
    @Serializable data class Downloader(val initialUrl: String = "") : AppRoute
    @Serializable data class WebSniffer(val initialUrl: String = "https://vimeo.com/watch") : AppRoute

    // Stage 4 Active Screen
    @Serializable data class EditorStudio(val projectId: Long = 0L, val initialVideoUri: String = "") : AppRoute

    // Upcoming Stages (5-14) Typed Route Skeleton
    @Serializable data object Compressor : AppRoute
    @Serializable data object Playlists : AppRoute
    @Serializable data object Teleprompter : AppRoute
    @Serializable data object Vault : AppRoute
    @Serializable data object Automation : AppRoute
    @Serializable data object Templates : AppRoute
    @Serializable data class UpcomingStage(
        val stageNumber: Int,
        val title: String,
        val description: String
    ) : AppRoute
}

data class RoadmapStageInfo(
    val stageNumber: Int,
    val title: String,
    val summary: String,
    val isCompleted: Boolean = false
)

val VidyohatekRoadmapStages = listOf(
    RoadmapStageInfo(1, "النواة، المعرض الذكي، التكرار وفاحص العتاد", "الأساس المعماري، Room، DataStore، المعرض، dHash + SHA-256، والتخزين", isCompleted = true),
    RoadmapStageInfo(2, "المشغل الاحترافي، Wi-Fi وQR، البث DLNA ومركز المهام", "ExoPlayer، الترجمة المزدوجة، المذاكرة وA-B، PiP، Wi-Fi، DLNA، والأتمتة", isCompleted = true),
    RoadmapStageInfo(3, "منظومة التحميل الفائقة ومتصفح اقتناص الوسائط", "youtubedl، Byte-Range، DASH MediaMuxer، HLS AES-128، البث المباشر، Sniffer WebView، ومتابعة القوائم", isCompleted = true),
    RoadmapStageInfo(4, "نواة المحرر متعدد المسارات (Media3)", "خط زمني بالإيقاع، Ripple/Overwrite، بروكسي 4K، Compound، EIS، عكس وBoomerang، وتصدير بدون ترميز", isCompleted = true),
    RoadmapStageInfo(5, "مختبر الألوان، الخلفيات المتحركة ومؤثرات OpenGL Shaders", "Keyframes، انتقالات، PIP+كروما+4 زوايا، .cube LUTs، Reinhard، قطّارة WB، Scopes+Zebra، العد التنازلي 3-2-1 و23 Shader", isCompleted = true),
    RoadmapStageInfo(6, "الضاغط الذكي ومحول الصيغ بالعتاد", "ضغط H.264/HEVC/AV1 مع معاينة الحجم المتوقع قبل التنفيذ"),
    RoadmapStageInfo(7, "المُلقّن الاحترافي (Teleprompter)", "كتابة السكريبتات والمشاهد مع تمرير تلقائي ووضع المرآة"),
    RoadmapStageInfo(8, "استخراج الصوت وتحسين النقاء", "تحويل الفيديو إلى MP3/AAC/FLAC وإزالة الضوضاء"),
    RoadmapStageInfo(9, "القوالب الشخصية والمشاريع المتقدمة", "حفظ الإعدادات المتكررة وإدارة مسودات المونتاج"),
    RoadmapStageInfo(10, "خزنة الفيديو المشفرة", "عزل وحماية المقاطع الخاصة داخل خزنة مقفلة بالبصمة"),
    RoadmapStageInfo(11, "الأتمتة الذكية ومراقبة المجلدات", "تشغيل وصفات ضغط أو فرز تلقائي للمقاطع الجديدة"),
    RoadmapStageInfo(12, "العلامات المائية وحماية الحقوق", "إضافة شعار أو نص ديناميكي مع تحكم بالشفافية والموضع"),
    RoadmapStageInfo(13, "الترجمة التلقائية والنصوص على الفيديو", "إدارة ملفات SRT/VTT ودمج النصوص العربية بدعم RTL"),
    RoadmapStageInfo(14, "تحويل GIF والنسخ الاحتياطي والإطلاق النهائي", "توليد GIF/WebP عالية الجودة، مراجعة الأداء الشاملة، وإطلاق النسخة النهائية")
)
