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

    // Stage 9 Active Screens
    @Serializable data class VideoDoctor(val initialVideoUri: String = "") : AppRoute
    @Serializable data class ThumbnailStudio(val initialVideoUri: String = "", val initialTab: Int = 0) : AppRoute

    // Stage 10 Active Screens
    @Serializable data object Teleprompter : AppRoute
    @Serializable data class CaptureStudio(val initialTab: Int = 0) : AppRoute

    // Stage 11-14 Active & Roadmap Screens
    @Serializable data object Vault : AppRoute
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
    RoadmapStageInfo(9, "طبيب الفيديو، الامتثال للمنصات، المصغرات، والـ OCR", "فاحص المواصفات وSHA-256، مدقق 5 منصات+Safe-Zone، حزمة النشر، مقارنة Diff، ضبط تزامن الصوت، مسح GPS، ML Kit OCR، Contact/Sprite/PDF/HTML5، GIF Floyd-Steinberg وملصقات WebP 512×512، مصغرات 16:9 وخلفية الفيديو الحية", isCompleted = true),
    RoadmapStageInfo(10, "أدوات التصوير والتسجيل والذكاء المحلي", "مسجل الشاشة MediaProjection+HUD، ردة الفعل، الكلاكيت 1kHz، كاميرا الملقن CameraX Pro بالإملاء والمرآة واللقطات المتعددة والتصفيق والأفق والهيستوجرام وSobel Focus Peaking، وعزل الخلفية محلياً ML Kit Selfie Segmentation", isCompleted = true),
    RoadmapStageInfo(11, "الأمان، الحماية، والإدارة الشاملة", "الخزنة الخاصة بالبصمة وAES-256-GCM و.nomedia، مشاركة ZIP مشفر، الأدوات العائمة، الحماية الحرارية والبطارية، المنظف الذكي، وسجل التشخيص والنسخ الاحتياطي الشامل", isCompleted = true),
    RoadmapStageInfo(12, "الاختبارات الآلية الشاملة (Unit Tests)", "اختبارات وحدات حقيقية لمحركات الفيديو والألوان والملفات وM3U8/LUT والصوت والـ DSP والـ LUFS", isCompleted = true),
    RoadmapStageInfo(13, "تحسين الأداء، جودة التجربة والاستقرار", "LruCache+Bitmap Pool، فحص StatFs، منع التكرار WorkManager، حماية تسريب الذاكرة، الإرسال الفوري بين الشاشات، تدقيق RTL والوصول، SavedStateHandle، الروابط العميقة وShare Sheet، واختبارات Compose UI", isCompleted = true),
    RoadmapStageInfo(14, "التدقيق النهائي، الأمان، الاعتماديات والإطلاق", "تدقيق FileProvider وScoped Storage وWi-Fi، تنظيف الاعتماديات، فحص Lint والـ Manifest، وخط بناء GitHub Actions", isCompleted = true)
)
