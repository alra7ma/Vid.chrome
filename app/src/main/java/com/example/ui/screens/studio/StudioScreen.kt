package com.example.ui.screens.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteOutline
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.core.util.ltrIsolate
import com.example.domain.model.MediaPermissionState
import com.example.domain.model.SmartAlbumType
import com.example.ui.components.MediaAccessCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatSummaryCard
import com.example.ui.components.VideoThumbnailBox
import com.example.ui.navigation.RoadmapStageInfo
import com.example.ui.navigation.VidyohatekRoadmapStages
import com.example.ui.theme.MonoMetricStyle

import com.example.domain.model.VideoItem

@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenGallery: () -> Unit,
    onPlayVideo: (VideoItem) -> Unit,
    onOpenLatestPlayer: (VideoItem?) -> Unit,
    onOpenWifiShare: () -> Unit,
    onOpenDlnaCast: () -> Unit,
    onOpenTaskCenter: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenWebSniffer: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenStorageDashboard: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenCodecInspector: () -> Unit,
    onOpenEditor: (Long) -> Unit = {},
    onOpenAudioStudio: () -> Unit = {},
    onOpenAutoCreation: () -> Unit = {},
    onOpenCompressor: () -> Unit = {},
    onOpenVideoDoctor: () -> Unit = {},
    onOpenThumbnailStudio: () -> Unit = {},
    onOpenTeleprompter: () -> Unit = {},
    onOpenCaptureStudio: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenRoadmapStage: (RoadmapStageInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showDraftDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshLibrary()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        viewModel.onPickedVideos(uris)
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        viewModel.onSafFolderSelected(uri)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val completedStagesCount = remember { VidyohatekRoadmapStages.count { it.isCompleted } }
    val totalStagesCount = remember { VidyohatekRoadmapStages.size.coerceAtLeast(1) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("studio_screen_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Luxury Studio Hero Banner
            item {
                StudioHeroBanner(
                    completedStagesCount = completedStagesCount,
                    videosCount = state.videosCount,
                    totalSize = FormatUtils.formatBytes(state.totalVideosSizeBytes),
                    isRefreshing = state.isRefreshing,
                    onRefresh = viewModel::refreshLibrary,
                    onNewDraft = { showDraftDialog = true },
                    onOpenGallery = onOpenGallery
                )
            }

        // 2. Media Access / SAF Card if not full access
        if (state.permissionState != MediaPermissionState.GRANTED_FULL) {
            item {
                MediaAccessCard(
                    permissionState = state.permissionState,
                    savedFolderLabel = state.settings.saveFolderLabel,
                    onRequestPermission = {
                        permissionLauncher.launch(viewModel.requiredPermissions())
                    },
                    onLaunchPhotoPicker = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    onSelectSafFolder = { safFolderLauncher.launch(null) }
                )
            }
        }

        // 3. KPI Metrics Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatSummaryCard(
                    title = "المقاطع المفهرسة",
                    valueLtr = state.videosCount.toString(),
                    subtitle = "${ltrIsolate((state.smartAlbums.firstOrNull { it.type == SmartAlbumType.ULTRA_HD_4K }?.count ?: 0).toString())} بدقة \u20664K\u2069",
                    icon = Icons.Rounded.VideoLibrary,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                StatSummaryCard(
                    title = "مساحة الفيديو",
                    valueLtr = FormatUtils.formatBytes(state.totalVideosSizeBytes),
                    subtitle = "ملفات ضخمة: ${ltrIsolate(state.storageStats.largeFilesCount.toString())}",
                    icon = Icons.Rounded.Storage,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 4. Smart Quick Tools (Stage 4-6 Editor + Color Lab + AI Vision + Subtitles)
        item {
            SectionHeader(
                title = "نواة المحرر، الألوان والذكاء البصري (المرحلة 4 - 6)",
                subtitle = "Media3، Keyframes، LUTs، ML Kit، المزامنة، والفيديو داخل النص"
            )
            Spacer(modifier = Modifier.height(10.dp))
            StudioQuickToolCard(
                title = "محرر الفيديو المتكامل (Editor + AI + SRT)",
                subtitle = "تغبيش ML Kit، التأطير 9:16، قوالب وQR، المزامنة الصوتية، وكاريوكي SRT",
                icon = Icons.Rounded.MovieCreation,
                accent = MaterialTheme.colorScheme.primary,
                onClick = { onOpenEditor(0L) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_tool_editor")
            )
            Spacer(modifier = Modifier.height(10.dp))
            StudioQuickToolCard(
                title = "استوديو هندسة الصوت والإنتاج (Stage 7)",
                subtitle = "MP3/FLAC/ID3، FFT 32 نطاق، إزالة الضوضاء، WSOLA، LUFS، مسجل حي، TTS وAudiogram",
                icon = Icons.Rounded.GraphicEq,
                accent = MaterialTheme.colorScheme.secondary,
                onClick = onOpenAudioStudio,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_tool_audio_studio")
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioQuickToolCard(
                    title = "الصناعة التلقائية",
                    subtitle = "شرائح وإيقاع، كولاج، Time-Lapse ونص لريلز",
                    icon = Icons.Rounded.AutoAwesome,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = onOpenAutoCreation,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_auto_creation")
                )
                StudioQuickToolCard(
                    title = "الضاغط وLossless",
                    subtitle = "ضغط MB، متعدد المقاسات، مقسم، Fast-Start",
                    icon = Icons.Rounded.Compress,
                    accent = MaterialTheme.colorScheme.tertiary,
                    onClick = onOpenCompressor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_compressor")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioQuickToolCard(
                    title = "طبيب الفيديو والـ OCR",
                    subtitle = "فحص، منصات، Diff، تزامن، PDF",
                    icon = Icons.Rounded.MedicalServices,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = onOpenVideoDoctor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_video_doctor")
                )
                StudioQuickToolCard(
                    title = "المصغرات وWebP",
                    subtitle = "16:9، ملصق 512×512 وخلفية حية",
                    icon = Icons.Rounded.Image,
                    accent = MaterialTheme.colorScheme.secondary,
                    onClick = onOpenThumbnailStudio,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_thumbnail_studio")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioQuickToolCard(
                    title = "كاميرا المُلَقّن Pro",
                    subtitle = "نصوص عربية، مرآة، تصفيق، Sobel",
                    icon = Icons.Rounded.RecordVoiceOver,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = onOpenTeleprompter,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_teleprompter")
                )
                StudioQuickToolCard(
                    title = "التسجيل وعزل الخلفية",
                    subtitle = "مسجل شاشة، ردة فعل، كلاكيت 1kHz",
                    icon = Icons.AutoMirrored.Rounded.ScreenShare,
                    accent = MaterialTheme.colorScheme.tertiary,
                    onClick = onOpenCaptureStudio,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_capture_studio")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            StudioQuickToolCard(
                title = "الخزنة الخاصة ومشاركة ZIP مشفر (Stage 11)",
                subtitle = "تشفير AES-256-GCM، بصمة، عزل .nomedia، ومشاركة بكلمة مرور",
                icon = Icons.Rounded.Lock,
                accent = MaterialTheme.colorScheme.primary,
                onClick = onOpenVault,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_tool_vault")
            )
            Spacer(modifier = Modifier.height(14.dp))
            SectionHeader(
                title = "المشغل، البث والأتمتة (المرحلة 2)",
                subtitle = "التشغيل الاحترافي والنقل اللاسلكي ومركز المهام"
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioQuickToolCard(
                        title = "المشغل الاحترافي",
                        subtitle = "Media3 وPiP والمذاكرة",
                        icon = Icons.Rounded.PlayCircle,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = { onOpenLatestPlayer(state.recentVideos.firstOrNull()) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_player")
                    )
                    StudioQuickToolCard(
                        title = "بوابة Wi-Fi وQR",
                        subtitle = "نقل لاسلكي وطابور عن بُعد",
                        icon = Icons.Rounded.WifiTethering,
                        accent = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenWifiShare,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_wifi_share")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioQuickToolCard(
                        title = "البث للتلفاز DLNA",
                        subtitle = "اكتشاف SSDP وبث مباشر",
                        icon = Icons.Rounded.Cast,
                        accent = MaterialTheme.colorScheme.tertiary,
                        onClick = onOpenDlnaCast,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_dlna")
                    )
                    StudioQuickToolCard(
                        title = "مركز المهام والوصفات",
                        subtitle = "سجل حي وأتمتة سريعة",
                        icon = Icons.Rounded.AutoAwesome,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenTaskCenter,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_task_center")
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            SectionHeader(
                title = "منظومة التحميل الفائقة (المرحلة 3)",
                subtitle = "youtubedl، HLS/DASH، البث المباشر، واقتناص الوسائط"
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StudioQuickToolCard(
                    title = "التحميل الفائق",
                    subtitle = "H.264 جاهز للمونتاج والقوائم",
                    icon = Icons.Rounded.Download,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = onOpenDownloader,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_downloader")
                )
                StudioQuickToolCard(
                    title = "متصفح الاقتناص",
                    subtitle = "مانع إعلانات وكشف الروابط",
                    icon = Icons.Rounded.Radar,
                    accent = MaterialTheme.colorScheme.secondary,
                    onClick = onOpenWebSniffer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_tool_sniffer")
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            SectionHeader(
                title = "أدوات الذكاء والتدقيق",
                subtitle = "أدوات الفحص وتحليل التكرار والعتاد"
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioQuickToolCard(
                        title = "مكتشف التكرار",
                        subtitle = "بصمة dHash و SHA-256",
                        icon = Icons.Rounded.Difference,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenDuplicates,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_duplicates")
                    )
                    StudioQuickToolCard(
                        title = "لوحة التخزين",
                        subtitle = "تحليل الحجم والمجلدات",
                        icon = Icons.Rounded.SdStorage,
                        accent = MaterialTheme.colorScheme.secondary,
                        onClick = onOpenStorageDashboard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_storage")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StudioQuickToolCard(
                        title = "الملفات الضخمة",
                        subtitle = "أكبر من ${ltrIsolate("${state.settings.largeFileThresholdMb} MB")}",
                        icon = Icons.Rounded.Storage,
                        accent = MaterialTheme.colorScheme.tertiary,
                        onClick = onOpenLargeFiles,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_large_files")
                    )
                    StudioQuickToolCard(
                        title = "فاحص الترميز",
                        subtitle = "HEVC / AV1 / H.264 بالعتاد",
                        icon = Icons.Rounded.Memory,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenCodecInspector,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tool_codecs")
                    )
                }
            }
        }

        // 5. Recent Videos Strip
        if (state.recentVideos.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "أحدث الفيديوهات",
                    actionLabel = "عرض الكل",
                    onActionClick = onOpenGallery
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.recentVideos, key = { it.uriString }) { video ->
                        Card(
                            modifier = Modifier
                                .width(190.dp)
                                .clickable { onPlayVideo(video) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            )
                        ) {
                            Column {
                                VideoThumbnailBox(
                                    uriString = video.uriString,
                                    loadThumbnail = viewModel::loadThumbnail,
                                    durationBadge = FormatUtils.formatDuration(video.durationMs),
                                    resolutionBadge = FormatUtils.formatResolutionBadge(video.width, video.height),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(112.dp)
                                )
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = video.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    LtrContent {
                                        Text(
                                            text = "${FormatUtils.formatBytes(video.sizeBytes)} • ${video.formatLabel}",
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Active Project Drafts (Room DB)
        item {
            SectionHeader(
                title = "مسودات الاستوديو",
                subtitle = "محفوظة محلياً في قاعدة البيانات Room",
                actionLabel = "مسودة جديدة",
                onActionClick = { showDraftDialog = true }
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (state.projects.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MovieCreation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "لا توجد مسودات بعد",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "أنشئ مسودة سريعة لحفظ نسبة العرض والفكرة قبل المونتاج.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = { showDraftDialog = true },
                            modifier = Modifier.testTag("create_first_draft_button")
                        ) {
                            Text("إنشاء")
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.projects.forEach { draft ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenEditor(draft.id) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.padding(end = 12.dp)
                                ) {
                                    LtrContent {
                                        Text(
                                            text = draft.aspectRatio,
                                            style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = draft.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "الحالة: مسودة جاهزة",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteDraft(draft.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "حذف المسودة",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. 14-Stage Architecture Roadmap
        item {
            SectionHeader(
                title = "خارطة بناء فيديوهاتك (14 مرحلة)",
                subtitle = if (completedStagesCount >= totalStagesCount) {
                    "اكتملت جميع المراحل الاحترافية الـ 14 بنجاح"
                } else {
                    "اضغط على أي مرحلة قادمة لاستعراض خطتها"
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "التقدم الحالي: المرحلة ${ltrIsolate(completedStagesCount.toString())} من ${ltrIsolate(totalStagesCount.toString())}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        LtrContent {
                            Text(
                                text = "$completedStagesCount / $totalStagesCount",
                                style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { completedStagesCount.toFloat() / totalStagesCount.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(VidyohatekRoadmapStages, key = { it.stageNumber }) { stage ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (stage.isCompleted) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .width(210.dp)
                                    .clickable {
                                        if (!stage.isCompleted) onOpenRoadmapStage(stage)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "المرحلة ${stage.stageNumber}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (stage.isCompleted) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.secondary
                                            }
                                        )
                                        if (stage.isCompleted) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "مكتملة",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = stage.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    if (showDraftDialog) {
        QuickDraftDialog(
            onDismiss = { showDraftDialog = false },
            onConfirm = { title, ratio ->
                viewModel.createQuickDraft(title, ratio)
                showDraftDialog = false
            }
        )
    }
}

@Composable
private fun StudioHeroBanner(
    completedStagesCount: Int,
    videosCount: Int,
    totalSize: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onNewDraft: () -> Unit,
    onOpenGallery: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_hero),
                contentDescription = "خلفية استوديو فيديوهاتك",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xAA0B0F17),
                                Color(0xD90B0F17)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = onOpenGallery,
                        label = { Text("استوديو فيديوهاتك • المرحلة ${ltrIsolate(completedStagesCount.toString())}") }
                    )
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("studio_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "تحديث المكتبة",
                            tint = Color.White
                        )
                    }
                }

                Column {
                    Text(
                        text = "مركز قيادة الفيديو الاحترافي",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isRefreshing) {
                            "جاري فحص مكتبة الجهاز..."
                        } else {
                            "المفهرس: ${ltrIsolate(videosCount.toString())} فيديو • الحجم الكلي: ${ltrIsolate(totalSize)}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenGallery,
                            modifier = Modifier.testTag("hero_open_gallery_button")
                        ) {
                            Text("المعرض الذكي")
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        FilledTonalButton(
                            onClick = onNewDraft,
                            modifier = Modifier.testTag("hero_new_draft_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("مسودة")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioQuickToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickDraftDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var selectedRatio by remember { mutableStateOf("9:16") }
    val ratios = listOf("9:16", "16:9", "1:1", "4:5")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء مسودة مشروع جديدة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم المشروع") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("draft_title_input")
                )
                Text("نسبة العرض:", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ratios.forEach { ratio ->
                        FilterChip(
                            selected = selectedRatio == ratio,
                            onClick = { selectedRatio = ratio },
                            label = { LtrContent { Text(ratio) } }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, selectedRatio) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_draft_button")
            ) {
                Text("حفظ المسودة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
