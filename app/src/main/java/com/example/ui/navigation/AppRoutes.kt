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

    // Stage 4-6 Active Screen
    @Serializable data class EditorStudio(val projectId: Long = 0L, val initialVideoUri: String = "") : AppRoute

    // Stage 7 Active Screen
    @Serializable data class AudioStudio(val initialMediaUri: String = "") : AppRoute

    // Stage 8 Active Screens
    @Serializable data class AutoCreationStudio(val initialTab: Int = 0) : AppRoute
    @Serializable data class Compressor(val initialVideoUri: String = "") : AppRoute

    // Upcoming Stages (9-14) Typed Route Skeleton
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
    RoadmapStageInfo(6, "الذكاء البصري المحلي، الطبقات، المزامنة، والترجمة", "ML Kit لحجب الوجوه وتتبع الأجسام، التأطير الذكي 9:16، الفيديو داخل النص، قوالب البداية/QR/الفصول، المزامنة الصوتية، ومحرر الترجمة SRT/كاريوكي", isCompleted = true),
    RoadmapStageInfo(7, "هندسة الصوت الكاملة والإنتاج الإبداعي", "MP3/M4A/WAV/OGG/FLAC، ID3/غلاف، نغمة رنين 30ث، طيف FFT 32، عزل ضوضاء طيفي، IIR 50/60Hz، De-Esser، WSOLA، K-Weighted LUFS، مسجل حي، دبلجة فيديو، TTS عربي وAudiogram Pro", isCompleted = true),
    RoadmapStageInfo(8, "صناعة المحتوى الآلية، الضغط الذكي، والتغليف السريع", "شرائح وإيقاع BPM، كولاج 2-6، ملخص مجلد، Time-Lapse وStop-Motion، نص لريلز بـTTS، برومو، عدادات، ضغط H.264/HEVC بحجم مستهدف، تعدد المقاسات، ختم جماعي، مقسم 6 أوضاع، Lossless MediaMuxer وMP4 Fast-Start", isCompleted = true),
    RoadmapStageInfo(9, "المُلقّن الاحترافي (Teleprompter)", "كتابة السكريبتات والمشاهد مع تمرير تلقائي ووضع المرآة"),
    RoadmapStageInfo(10, "القوالب الشخصية والمشاريع المتقدمة", "حفظ الإعدادات المتكررة وإدارة مسودات المونتاج المتقدمة"),
    RoadmapStageInfo(11, "خزنة الفيديو المشفرة", "عزل وحماية المقاطع الخاصة داخل خزنة مقفلة بالبصمة"),
    RoadmapStageInfo(12, "الأتمتة الذكية ومراقبة المجلدات", "تشغيل وصفات ضغط أو فرز تلقائي للمقاطع الجديدة"),
    RoadmapStageInfo(13, "تحويل GIF المتقدم وأدوات المطورين والنسخ الاحتياطي", "توليد GIF/WebP عالية الجودة وتكامل الحزم الاحتياطية"),
    RoadmapStageInfo(14, "الصقل النهائي واختبارات الأداء والإطلاق", "مراجعة الأداء الشاملة، الاستقرار، وإطلاق النسخة النهائية")
)
