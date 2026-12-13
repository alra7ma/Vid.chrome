package com.example.ui.screens.stage9

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Html
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.stage9.TargetSocialPlatform
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoDoctorScreen(
    viewModel: VideoDoctorViewModel,
    initialVideoUri: String = "",
    onPlayOutputVideo: (String, String) -> Unit,
    onSendToEditor: (String) -> Unit = {},
    onSendToCompressor: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val primaryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setPrimaryVideo(uri.toString(), uri.lastPathSegment ?: "فيديو محدد")
    }

    val comparePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setCompareVideo(uri.toString(), uri.lastPathSegment ?: "فيديو مقارن")
    }

    LaunchedEffect(initialVideoUri) {
        if (initialVideoUri.isNotBlank() && state.primaryVideoUri.isBlank()) {
            viewModel.setPrimaryVideo(initialVideoUri)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("طبيب الفيديو والمنصات والـ OCR") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("doctor_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = state.selectedTab) {
                Tab(
                    selected = state.selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    text = { Text("الفحص والمنصات") },
                    modifier = Modifier.testTag("doctor_tab_inspect")
                )
                Tab(
                    selected = state.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    text = { Text("المقارنة والتزامن") },
                    modifier = Modifier.testTag("doctor_tab_compare")
                )
                Tab(
                    selected = state.selectedTab == 2,
                    onClick = { viewModel.selectTab(2) },
                    text = { Text("OCR والتقارير") },
                    modifier = Modifier.testTag("doctor_tab_ocr")
                )
            }

            if (state.isBusy) {
                LinearProgressIndicator(
                    progress = { (state.progressPct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = state.busyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Video Selector Bar
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.healthReport?.displayName ?: "لم يتم اختيار فيديو بعد",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = if (state.primaryVideoUri.isBlank()) "اختر مقطعاً لبدء الفحص العميق والامتثال" else "جاهز للفحص والإصلاح والتصدير",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = {
                                        primaryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                    },
                                    modifier = Modifier.testTag("doctor_pick_video_btn")
                                ) {
                                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("اختيار فيديو")
                                }
                            }
                            if (state.primaryVideoUri.isNotBlank()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = { onSendToEditor(state.primaryVideoUri) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("فتح بالمحرر")
                                    }
                                    OutlinedButton(
                                        onClick = { onSendToCompressor(state.primaryVideoUri) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("الضاغط الذكي")
                                    }
                                }
                            }
                            if (state.lastOutput != null) {
                                val out = state.lastOutput!!
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = out.note ?: out.outputNames.firstOrNull().orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val firstUri = out.outputUris.firstOrNull().orEmpty()
                                        val firstName = out.outputNames.firstOrNull().orEmpty()
                                        if (firstName.endsWith(".mp4", true) && firstUri.isNotBlank()) {
                                            FilledTonalButton(onClick = { onPlayOutputVideo(firstUri, firstName) }) {
                                                Icon(Icons.Rounded.PlayCircle, contentDescription = "تشغيل الناتج", modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("تشغيل")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                when (state.selectedTab) {
                    0 -> {
                        // TAB 0: Media Inspector + SHA-256 + Repair + 5-Platform Compliance + Safe Zone + Metadata Stripper
                        val report = state.healthReport
                        if (report != null) {
                            item {
                                SectionHeader(title = "فاحص المواصفات وسلامة الملف", subtitle = "بصمة SHA-256 وحالة ذرات التغليف")
                                Spacer(modifier = Modifier.height(8.dp))
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("نتيجة سلامة الملف", style = MaterialTheme.typography.titleSmall)
                                            LtrContent {
                                                Text(
                                                    text = "${report.healthScore}%",
                                                    style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                                                    color = if (report.healthScore >= 85) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                        LtrContent {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("Resolution: ${report.effectiveWidth}x${report.effectiveHeight} (${report.rotationDegrees}°)", style = MonoMetricStyle)
                                                Text("FPS: ${String.format(java.util.Locale.US, "%.2f", report.fps)} | Duration: ${FormatUtils.formatDuration(report.durationMs)}", style = MonoMetricStyle)
                                                Text("Video: ${report.videoCodec} (${report.videoBitrateBps / 1000} kbps)", style = MonoMetricStyle)
                                                Text("Audio: ${report.audioCodec} (${report.audioSampleRateHz}Hz • ${report.audioChannels}ch)", style = MonoMetricStyle)
                                                Text("Size: ${FormatUtils.formatBytes(report.sizeBytes)} | Fast-Start moov: ${if (report.hasMoovFirst) "YES" else "NO"}", style = MonoMetricStyle)
                                                Text("SHA-256: ${report.sha256Hex}", style = MonoMetricStyle, color = MaterialTheme.colorScheme.secondary)
                                            }
                                        }
                                        report.healthNotes.forEach { note ->
                                            Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilledTonalButton(
                                                onClick = viewModel::repairContainerFastStart,
                                                enabled = !state.isBusy,
                                                modifier = Modifier.weight(1f).testTag("repair_container_btn")
                                            ) {
                                                Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("إصلاح التغليف")
                                            }
                                            OutlinedButton(
                                                onClick = viewModel::stripMetadataPrivacy,
                                                enabled = !state.isBusy,
                                                modifier = Modifier.weight(1f).testTag("strip_metadata_btn")
                                            ) {
                                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("مسح GPS والبيانات")
                                            }
                                        }
                                        if (report.metadataTagsFound.isNotEmpty()) {
                                            Text(
                                                text = "بيانات مرصودة: ${report.metadataTagsFound.joinToString(" • ")}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                SectionHeader(title = "مدقق توافق المنصات قبل النشر", subtitle = "فحص شورتس وتيك توك وريلز وواتساب وتيليجرام + Safe-Zone")
                                Spacer(modifier = Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TargetSocialPlatform.entries.forEach { platform ->
                                        FilterChip(
                                            selected = state.selectedPlatform == platform,
                                            onClick = { viewModel.selectPlatform(platform) },
                                            label = { Text(platform.labelAr) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                state.complianceResult?.let { comp ->
                                    Card(
                                        shape = RoundedCornerShape(18.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Icon(
                                                    imageVector = if (comp.isCompliant) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                                    contentDescription = null,
                                                    tint = if (comp.isCompliant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                                )
                                                Text(
                                                    text = if (comp.isCompliant) "متوافق تماماً للنشر على ${comp.platform.labelAr}" else "تم رصد ${comp.issues.size} ملاحظات قبل الرفع",
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                            }
                                            comp.issues.forEach { issue ->
                                                Text(
                                                    text = "• ${issue.messageAr}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (issue.isBlocker) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("معاينة حدود الأمان (Safe-Zone Toggle)", style = MaterialTheme.typography.bodyMedium)
                                                Switch(
                                                    checked = state.safeZoneEnabled,
                                                    onCheckedChange = viewModel::toggleSafeZone,
                                                    modifier = Modifier.testTag("safe_zone_toggle")
                                                )
                                            }
                                            if (state.previewFrame != null) {
                                                val bmp = state.previewFrame!!
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(220.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(Color.Black),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Image(
                                                        bitmap = bmp.asImageBitmap(),
                                                        contentDescription = "معاينة مناطق الأمان",
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Fit
                                                    )
                                                    if (state.safeZoneEnabled) {
                                                        val p = state.selectedPlatform
                                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                                            // Top, Bottom & Right UI danger zones for Shorts/TikTok/Reels
                                                            drawRect(
                                                                color = Color(0x55EF4444),
                                                                topLeft = Offset.Zero,
                                                                size = Size(size.width, size.height * p.safeTopPct)
                                                            )
                                                            drawRect(
                                                                color = Color(0x55EF4444),
                                                                topLeft = Offset(0f, size.height * (1f - p.safeBottomPct)),
                                                                size = Size(size.width, size.height * p.safeBottomPct)
                                                            )
                                                            drawRect(
                                                                color = Color(0x44F59E0B),
                                                                topLeft = Offset(size.width * (1f - p.safeRightPct), size.height * p.safeTopPct),
                                                                size = Size(size.width * p.safeRightPct, size.height * (1f - p.safeTopPct - p.safeBottomPct))
                                                            )
                                                            drawRect(
                                                                color = Color(0xFF22C55E),
                                                                topLeft = Offset(12f, size.height * p.safeTopPct),
                                                                size = Size(
                                                                    size.width * (1f - p.safeRightPct) - 16f,
                                                                    size.height * (1f - p.safeTopPct - p.safeBottomPct)
                                                                ),
                                                                style = Stroke(width = 3f)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Button(
                                                onClick = viewModel::autoFixPlatformCompliance,
                                                enabled = !state.isBusy,
                                                modifier = Modifier.fillMaxWidth().testTag("platform_autofix_btn")
                                            ) {
                                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("إصلاح وتجهيز تلقائي لـ ${comp.platform.labelAr}")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // TAB 1: Side-by-Side Sync Diff + Visual Frame Diff + Before/After Split + Live Audio Sync + Publish Kit
                        item {
                            SectionHeader(title = "مقارنة الجودة البصرية قبل / بعد", subtitle = "مقارنة الإطارات وخريطة الفروقات الحرارية وفيديو التقسيم المتحرك")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            comparePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                        },
                                        modifier = Modifier.fillMaxWidth().testTag("pick_compare_video_b_btn")
                                    ) {
                                        Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (state.compareVideoUri.isBlank()) "اختيار الفيديو المقارن B" else "تم اختيار B: ${state.compareVideoTitle}")
                                    }
                                    val dur = state.healthReport?.durationMs?.coerceAtLeast(1000L) ?: 10_000L
                                    Text("موضع الفحص الزمني المتزامن: ${FormatUtils.formatDuration(state.scrubPositionMs)}", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = (state.scrubPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                                        onValueChange = { frac ->
                                            viewModel.refreshSyncCompareFrames((frac * dur).toLong())
                                        }
                                    )
                                    if (state.compareFrameA != null || state.compareFrameB != null) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("الأصل (A)", style = MaterialTheme.typography.labelSmall)
                                                state.compareFrameA?.let { bmp ->
                                                    Image(
                                                        bitmap = bmp.asImageBitmap(),
                                                        contentDescription = "إطار الفيديو A",
                                                        modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("المعدّل (B)", style = MaterialTheme.typography.labelSmall)
                                                state.compareFrameB?.let { bmp ->
                                                    Image(
                                                        bitmap = bmp.asImageBitmap(),
                                                        contentDescription = "إطار الفيديو B",
                                                        modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    state.visualDiff?.let { diff ->
                                        LtrContent {
                                            Text(
                                                text = "PSNR: ${String.format(java.util.Locale.US, "%.2f", diff.psnrDb)} dB  •  Diff Pixels: ${String.format(java.util.Locale.US, "%.1f", diff.diffPercent)}%  •  MSE: ${String.format(java.util.Locale.US, "%.1f", diff.mse)}",
                                                style = MonoMetricStyle,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Image(
                                            bitmap = diff.diffHeatmapBitmap.asImageBitmap(),
                                            contentDescription = "خريطة الاختلاف البصري الحرارية",
                                            modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Button(
                                        onClick = viewModel::exportBeforeAfterSplitVideo,
                                        enabled = !state.isBusy && state.primaryVideoUri.isNotBlank() && state.compareVideoUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("export_split_compare_btn")
                                    ) {
                                        Text("تصدير فيديو مقارنة متحرك (قبل / بعد)")
                                    }
                                }
                            }
                        }

                        // Live Audio Sync Fine-Tuner (-2000ms .. +2000ms)
                        item {
                            SectionHeader(title = "ضبط تزامن الصوت الدقيق", subtitle = "إزاحة الصوت ±2000ms بدون إعادة ترميز الفيديو")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("مقدار الإزاحة:", style = MaterialTheme.typography.titleSmall)
                                        LtrContent {
                                            Text(
                                                text = "${if (state.audioSyncOffsetMs >= 0) "+" else ""}${state.audioSyncOffsetMs} ms",
                                                style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Slider(
                                        value = state.audioSyncOffsetMs.toFloat(),
                                        onValueChange = { v -> viewModel.updateAudioSyncOffsetMs((v / 10f).toInt() * 10) },
                                        valueRange = -2000f..2000f
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(-200, -50, 0, 50, 200).forEach { preset ->
                                            FilterChip(
                                                selected = state.audioSyncOffsetMs == preset,
                                                onClick = { viewModel.updateAudioSyncOffsetMs(preset) },
                                                label = { LtrContent { Text("${preset}ms") } }
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = viewModel::exportLiveAudioSync,
                                        enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("export_audio_sync_btn")
                                    ) {
                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("حفظ تزامن الصوت (Lossless MediaMuxer)")
                                    }
                                }
                            }
                        }

                        // Social Publish Kit Generator
                        item {
                            SectionHeader(title = "مولّد حزمة النشر الكاملة", subtitle = "الفيديو + الغلاف + الفصول + الترجمة SRT في مجلد واحد")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = state.publishKitTitle,
                                        onValueChange = { viewModel.updatePublishKitFields(it, state.publishKitChapters, state.publishKitSrt) },
                                        label = { Text("عنوان الحزمة") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = state.publishKitChapters,
                                        onValueChange = { viewModel.updatePublishKitFields(state.publishKitTitle, it, state.publishKitSrt) },
                                        label = { Text("الفصول (Chapters)") },
                                        minLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = state.publishKitSrt,
                                        onValueChange = { viewModel.updatePublishKitFields(state.publishKitTitle, state.publishKitChapters, it) },
                                        label = { Text("نص الترجمة (SRT)") },
                                        minLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = viewModel::exportSocialPublishKit,
                                        enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("export_publish_kit_btn")
                                    ) {
                                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("توليد وحفظ حزمة النشر الكاملة")
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        // TAB 2: ML Kit Frame OCR + Timed Frame Sequence + Contact Sheet + Sprite Sheet/Flipbook + PDF + HTML5 Album
                        item {
                            SectionHeader(title = "استخراج النصوص من الإطار (ML Kit OCR)", subtitle = "التقاط النصوص من اللقطة الحالية ونسخها")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = viewModel::runFrameOcr,
                                        enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("run_ocr_btn")
                                    ) {
                                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("مسح النصوص في اللقطة الحالية (OCR)")
                                    }
                                    state.ocrResult?.let { ocr ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Text(
                                                    text = ocr.fullText.ifBlank { "لا يوجد نص مقروء." },
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                if (ocr.fullText.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    FilledTonalButton(
                                                        onClick = {
                                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                            cm.setPrimaryClip(ClipData.newPlainText("OCR Text", ocr.fullText))
                                                        }
                                                    ) {
                                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text("نسخ النص")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            SectionHeader(title = "اللقطات الزمنية ولوحة الفحص والـ Flipbook", subtitle = "تصدير صور متتابعة، Contact Sheet، وSprite Sheet")
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("فاصل استخراج اللقطات: \u2066${String.format(java.util.Locale.US, "%.1f", state.timedFrameIntervalSec)}\u2069 ثانية", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = state.timedFrameIntervalSec,
                                        onValueChange = viewModel::updateTimedFrameInterval,
                                        valueRange = 0.5f..15f
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = viewModel::exportTimedFrames,
                                            enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                                            modifier = Modifier.weight(1f).testTag("export_timed_frames_btn")
                                        ) {
                                            Text("تصدير لقطات PNG")
                                        }
                                        FilledTonalButton(
                                            onClick = viewModel::generateContactSheet,
                                            enabled = !state.isBusy && state.healthReport != null,
                                            modifier = Modifier.weight(1f).testTag("generate_contact_sheet_btn")
                                        ) {
                                            Text("Contact Sheet")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::generateSpriteSheet,
                                        enabled = !state.isBusy && state.healthReport != null,
                                        modifier = Modifier.fillMaxWidth().testTag("generate_sprite_btn")
                                    ) {
                                        Icon(Icons.Rounded.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("توليد Sprite Sheet / Flipbook + WebVTT")
                                    }
                                    state.contactSheetPreview?.let { sheet ->
                                        Image(
                                            bitmap = sheet.asImageBitmap(),
                                            contentDescription = "معاينة Contact Sheet",
                                            modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                    state.spriteSheetPreview?.let { sprite ->
                                        Image(
                                            bitmap = sprite.asImageBitmap(),
                                            contentDescription = "معاينة Sprite Sheet",
                                            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            SectionHeader(title = "التقارير والألبوم التفاعلي المستقل", subtitle = "PDF فني شامل + ألبوم HTML5 يعمل بدون إنترنت")
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = viewModel::exportPdfReport,
                                    enabled = !state.isBusy && state.healthReport != null,
                                    modifier = Modifier.weight(1f).testTag("export_pdf_report_btn")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تصدير PDF")
                                }
                                FilledTonalButton(
                                    onClick = viewModel::exportHtml5Album,
                                    enabled = !state.isBusy && state.healthReport != null,
                                    modifier = Modifier.weight(1f).testTag("export_html_album_btn")
                                ) {
                                    Icon(Icons.Rounded.Html, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("ألبوم HTML5")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
