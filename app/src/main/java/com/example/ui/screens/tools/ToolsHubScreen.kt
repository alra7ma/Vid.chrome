package com.example.ui.screens.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.SectionHeader
import com.example.ui.navigation.RoadmapStageInfo
import com.example.ui.navigation.VidyohatekRoadmapStages

@Composable
fun ToolsHubScreen(
    onOpenEditor: () -> Unit = {},
    onOpenAudioStudio: () -> Unit = {},
    onOpenAutoCreation: () -> Unit = {},
    onOpenCompressor: () -> Unit = {},
    onOpenVideoDoctor: () -> Unit = {},
    onOpenThumbnailStudio: () -> Unit = {},
    onOpenTeleprompter: () -> Unit = {},
    onOpenCaptureStudio: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenPlayer: () -> Unit,
    onOpenWifiShare: () -> Unit,
    onOpenDlnaCast: () -> Unit,
    onOpenTaskCenter: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenWebSniffer: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenStorageDashboard: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenCodecInspector: () -> Unit,
    onOpenRoadmapStage: (RoadmapStageInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val upcomingStages = VidyohatekRoadmapStages.filter { !it.isCompleted }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("tools_hub_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        item {
            SectionHeader(
                title = "المحرر، الألوان والذكاء البصري والترجمة (المرحلة 4 - 6)",
                subtitle = "Media3، Shaders، ML Kit لحجب الوجوه والتتبع، قوالب، مزامنة وSRT"
            )
        }

        item {
            ToolActionRowCard(
                title = "استوديو المونتاج المتكامل (Editor + AI + SRT)",
                description = "Keyframes، 23 Shader، تغبيش الوجوه وتتبع الأجسام، التأطير 9:16، الفيديو داخل النص، QR والمزامنة والترجمة.",
                icon = Icons.Rounded.MovieCreation,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenEditor,
                modifier = Modifier.testTag("tools_open_editor")
            )
        }

        item {
            ToolActionRowCard(
                title = "استوديو هندسة الصوت والإنتاج الإبداعي (المرحلة 7)",
                description = "MP3/AAC/WAV/OGG/FLAC، ID3 وغلاف، نغمة رنين، FFT 32 نطاق، إزالة الضوضاء، WSOLA، LUFS، مسجل حي، دبلجة فيديو، TTS وAudiogram Pro.",
                icon = Icons.Rounded.GraphicEq,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenAudioStudio,
                modifier = Modifier.testTag("tools_open_audio_studio")
            )
        }

        item {
            ToolActionRowCard(
                title = "استوديو الصناعة التلقائية (المرحلة 8)",
                description = "فيديو الصور ومزامنة BPM، شبكة كولاج 2-6، ملخص مجلد تلقائي، Time-Lapse وStop-Motion مع Onion Skin، نص لريلز مع TTS، برومو ومؤقتات.",
                icon = Icons.Rounded.AutoAwesome,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenAutoCreation,
                modifier = Modifier.testTag("tools_open_auto_creation")
            )
        }

        item {
            ToolActionRowCard(
                title = "الضاغط الذكي والتغليف السريع Lossless (المرحلة 8)",
                description = "ضغط H.264/HEVC بحجم مستهدف MB وقوالب المنصات، تصدير متعدد المقاسات، ختم مقدمة/خاتمة، مقسم 6 أوضاع، Fast-Start moov وWorkManager.",
                icon = Icons.Rounded.Compress,
                accent = MaterialTheme.colorScheme.tertiary,
                onClick = onOpenCompressor,
                modifier = Modifier.testTag("tools_open_compressor")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "طبيب الفيديو، المنصات، المصغرات والـ OCR (المرحلة 9)",
                subtitle = "فحص SHA-256، الامتثال، مقارنة قبل/بعد، ضبط التزامن، مسح GPS، WebP وLive Wallpaper"
            )
        }

        item {
            ToolActionRowCard(
                title = "طبيب الفيديو، الامتثال للمنصات والـ OCR",
                description = "فاحص المواصفات وSHA-256، امتثال 5 منصات + Safe-Zone، حزمة النشر، Diff، تزامن الصوت ±2000ms، مسح GPS، Contact Sheet وPDF وHTML5.",
                icon = Icons.Rounded.MedicalServices,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenVideoDoctor,
                modifier = Modifier.testTag("tools_open_video_doctor")
            )
        }

        item {
            ToolActionRowCard(
                title = "استوديو المصغرات 16:9، GIF، ملصقات WebP والخلفية الحية",
                description = "مصغرات يوتيوب Split Screen وMockup مع ML Kit والـ Palette، تصدير GIF Floyd-Steinberg، ملصقات 512×512 WebP، وخلفية فيديو حية للنظام.",
                icon = Icons.Rounded.Image,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenThumbnailStudio,
                modifier = Modifier.testTag("tools_open_thumbnail_studio")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "أدوات التصوير والتسجيل والذكاء المحلي (المرحلة 10)",
                subtitle = "مسجل الشاشة، ردة الفعل، الكلاكيت 1kHz، الملقن Pro وعزل الخلفية محلياً"
            )
        }

        item {
            ToolActionRowCard(
                title = "كاميرا المُلَقّن الاحترافية (Teleprompter CameraX Pro)",
                description = "نصوص ومشاهد Room مع الإملاء الصوتي بالعربي، المرآة، التمرير بالصوت وأزرار الصوت والتصفيق، أقفال AF/AE/AWB، الأفق، Zebra، Sobel Focus Peaking ودمج اللقطات.",
                icon = Icons.Rounded.RecordVoiceOver,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenTeleprompter,
                modifier = Modifier.testTag("tools_open_teleprompter")
            )
        }

        item {
            ToolActionRowCard(
                title = "مسجل الشاشة، ردة الفعل، الكلاكيت وعزل الخلفية ML Kit",
                description = "مسجل MediaProjection مع شريط تحكم عائم وصوت النظام، تصوير ردة الفعل ودمجها، لوح كلاكيت مع نقرة 1kHz، وعزل الخلفية محلياً بدون إنترنت.",
                icon = Icons.AutoMirrored.Rounded.ScreenShare,
                accent = MaterialTheme.colorScheme.tertiary,
                onClick = onOpenCaptureStudio,
                modifier = Modifier.testTag("tools_open_capture_studio")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "الأمان، الحماية، والإدارة الشاملة (المرحلة 11)",
                subtitle = "الخزنة المشفرة بالبصمة و.nomedia ومشاركة AES-256 ZIP"
            )
        }

        item {
            ToolActionRowCard(
                title = "الخزنة الخاصة ومشاركة الفيديو المشفر (AES-256)",
                description = "حماية بالبصمة أو PIN، تشفير AES-256-GCM معزول بـ .nomedia، استعادة للمعرض، ومشاركة ZIP محمي بكلمة مرور.",
                icon = Icons.Rounded.Lock,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenVault,
                modifier = Modifier.testTag("tools_open_vault")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "منظومة التحميل الفائقة واقتناص الوسائط (المرحلة 3)",
                subtitle = "youtubedl، Byte-Range، HLS/DASH، البث المباشر ومتابعة القوائم"
            )
        }

        item {
            ToolActionRowCard(
                title = "منظومة التحميل الفائقة (Downloader)",
                description = "جلب الروابط، صيغة جاهزة للمونتاج H.264+AAC، مقاطع زمنية، فصول، ترجمات SRT، ومتابعة القوائم.",
                icon = Icons.Rounded.Download,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenDownloader,
                modifier = Modifier.testTag("tools_open_downloader")
            )
        }

        item {
            ToolActionRowCard(
                title = "متصفح اقتناص الوسائط ومانع الإعلانات",
                description = "تصفح مدمج يحجب الإعلانات والنوافذ المنبثقة ويكتشف روابط MP4/M3U8/MPD مع Cookies تلقائياً.",
                icon = Icons.Rounded.Radar,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenWebSniffer,
                modifier = Modifier.testTag("tools_open_sniffer")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "أدوات المشغل والبث والأتمتة (المرحلة 2)",
                subtitle = "التشغيل المتقدم، النقل اللاسلكي، بث التلفاز ومركز المهام"
            )
        }

        item {
            ToolActionRowCard(
                title = "المشغل السينمائي الاحترافي (Media3)",
                description = "إيماءات، ترجمة مزدوجة، نص تفاعلي، وضع المذاكرة، قص 15ث، GIF، قطّارة الألوان، وPiP.",
                icon = Icons.Rounded.PlayCircle,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenPlayer,
                modifier = Modifier.testTag("tools_open_player")
            )
        }

        item {
            ToolActionRowCard(
                title = "بوابة النقل اللاسلكي Wi-Fi وQR",
                description = "خادم محلي لنقل الفيديوهات مع الكمبيوتر وإرسال روابط التنزيل عن بُعد لطابور الهاتف.",
                icon = Icons.Rounded.WifiTethering,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenWifiShare,
                modifier = Modifier.testTag("tools_open_wifi_share")
            )
        }

        item {
            ToolActionRowCard(
                title = "البث اللاسلكي للتلفاز الذكي (DLNA)",
                description = "اكتشاف الشاشات الذكية عبر SSDP وبث أي فيديو محلي عبر الشبكة مع تحكم فوري.",
                icon = Icons.Rounded.Cast,
                accent = MaterialTheme.colorScheme.tertiary,
                onClick = onOpenDlnaCast,
                modifier = Modifier.testTag("tools_open_dlna_cast")
            )
        }

        item {
            ToolActionRowCard(
                title = "مركز المهام ووصفات الأتمتة (Pipelines)",
                description = "متابعة المهام الجارية لحظياً وبناء وتشغيل سلاسل أتمتة متكاملة بضغطة واحدة.",
                icon = Icons.Rounded.AutoAwesome,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenTaskCenter,
                modifier = Modifier.testTag("tools_open_task_center")
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            SectionHeader(
                title = "أدوات الفحص والتحليل (المرحلة 1)",
                subtitle = "فحص التكرار، التخزين، الملفات الضخمة والعتاد"
            )
        }

        item {
            ToolActionRowCard(
                title = "مكتشف الفيديوهات المكررة الذكي",
                description = "مطابقة تامة عبر SHA-256 وبصمة بصرية dHash عبر 4 إطارات لكشف نسخ واتساب المعاد ضغطها.",
                icon = Icons.Rounded.Difference,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenDuplicates,
                modifier = Modifier.testTag("tools_open_duplicates")
            )
        }

        item {
            ToolActionRowCard(
                title = "لوحة إحصائيات البيانات والتخزين",
                description = "تحليل مساحة الجهاز الحقيقية، توزيع دقات 4K/1080p، وأكثر المجلدات استهلاكاً للمساحة.",
                icon = Icons.Rounded.SdStorage,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenStorageDashboard,
                modifier = Modifier.testTag("tools_open_storage")
            )
        }

        item {
            ToolActionRowCard(
                title = "فاحص الملفات الضخمة",
                description = "رصد أضخم مقاطع الفيديو حسب حد الحجم المخصص مع إمكانية الحذف الآمن لتحرير المساحة.",
                icon = Icons.Rounded.Storage,
                accent = MaterialTheme.colorScheme.tertiary,
                onClick = onOpenLargeFiles,
                modifier = Modifier.testTag("tools_open_large_files")
            )
        }

        item {
            ToolActionRowCard(
                title = "فاحص قدرات الترميز بالعتاد",
                description = "استعلام مباشر من MediaCodecList لوحدات H.264 و HEVC و AV1 و VP9 وأقصى دقة ومعدل إطارات.",
                icon = Icons.Rounded.Memory,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenCodecInspector,
                modifier = Modifier.testTag("tools_open_codecs")
            )
        }

        if (upcomingStages.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                SectionHeader(
                    title = "وحدات المراحل القادمة",
                    subtitle = "مسارات جاهزة في هيكل التنقل للمراحل المتبقية"
                )
            }
        }

        items(upcomingStages, key = { it.stageNumber }) { stage ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenRoadmapStage(stage) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "المرحلة ${stage.stageNumber}: ${stage.title}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stage.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun ToolActionRowCard(
    title: String,
    description: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "فتح الأداة",
                tint = accent
            )
        }
    }
}
