package com.example.ui.screens.stage8

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoFile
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.EditorAspectRatio
import com.example.data.stage8.CompressionResolutionPreset
import com.example.data.stage8.LosslessContainerFormat
import com.example.data.stage8.PlatformCompressionPreset
import com.example.data.stage8.VideoCompressionCodec
import com.example.data.stage8.VideoSplitMode
import com.example.ui.theme.MonoMetricStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCompressorScreen(
    viewModel: SmartCompressorViewModel,
    initialVideoUri: String = "",
    onPlayOutputVideo: (String, String) -> Unit,
    onSendToDoctor: (String) -> Unit = {},
    onSendToEditor: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val workInfos by viewModel.batchWorkInfos.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialVideoUri) {
        viewModel.setInitialVideoIfEmpty(initialVideoUri)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris -> viewModel.setSelectedVideos(uris) }

    val introPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> viewModel.setIntroUri(uri) }

    val outroPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> viewModel.setOutroUri(uri) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> viewModel.setReplacementAudioUri(uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الضاغط الذكي والتغليف السريع") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("compressor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            PrimaryTabRow(selectedTabIndex = state.activeTab.ordinal) {
                SmartCompressorTab.entries.forEach { tab ->
                    Tab(
                        selected = state.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(tab.titleAr, maxLines = 1) },
                        modifier = Modifier.testTag("compressor_tab_${tab.ordinal}")
                    )
                }
            }

            if (state.isBusy) {
                LinearProgressIndicator(
                    progress = { (state.progressPercent / 100f).coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .testTag("compressor_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Source Videos Card
                    item {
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
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.VideoFile, null, tint = MaterialTheme.colorScheme.primary)
                                        Text("الفيديوهات المختارة (${state.selectedVideoUris.size})", style = MaterialTheme.typography.titleMedium)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            multiVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                        },
                                        modifier = Modifier.testTag("pick_videos_compress_button")
                                    ) {
                                        Text(if (state.selectedVideoUris.isEmpty()) "اختيار فيديو / دفعة" else "تغيير")
                                    }
                                }
                                state.primaryProbe?.let { p ->
                                    LtrContent {
                                        Text(
                                            text = "${p.width}×${p.height} • ${FormatUtils.formatDuration(p.durationMs)} • ${FormatUtils.formatBytes(p.sizeBytes)} • ${(p.bitrateBps / 1000)} kbps",
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Output Quick-Play Banner
                    val firstOut = state.lastOutputUris.firstOrNull()
                    if (!firstOut.isNullOrBlank()) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayCircle, contentDescription = "نتيجة المعالجة", tint = MaterialTheme.colorScheme.primary)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("نتيجة المعالجة (${state.lastOutputUris.size} ملف)", style = MaterialTheme.typography.titleSmall)
                                            Text(state.lastResultNote ?: "", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Button(onClick = { onPlayOutputVideo(firstOut, "ملف معالج") }) {
                                            Text("تشغيل")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(onClick = { onSendToDoctor(firstOut) }, modifier = Modifier.weight(1f)) {
                                            Text("فحص بالطبيب")
                                        }
                                        OutlinedButton(onClick = { onSendToEditor(firstOut) }, modifier = Modifier.weight(1f)) {
                                            Text("إرسال للمحرر")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    when (state.activeTab) {
                        SmartCompressorTab.SMART_COMPRESS -> item {
                            SmartCompressTabContent(state = state, viewModel = viewModel)
                        }
                        SmartCompressorTab.BATCH_AND_SPLIT -> item {
                            BatchAndSplitTabContent(
                                state = state,
                                viewModel = viewModel,
                                onPickIntro = { introPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                                onPickOutro = { outroPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                            )
                        }
                        SmartCompressorTab.LOSSLESS_AND_QUEUE -> item {
                            LosslessAndQueueTabContent(
                                state = state,
                                workInfos = workInfos,
                                viewModel = viewModel,
                                onPickAudio = { audioPicker.launch("audio/*") }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartCompressTabContent(
    state: SmartCompressorUiState,
    viewModel: SmartCompressorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Platform Presets
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("قوالب المنصات الجاهزة", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlatformCompressionPreset.entries) { preset ->
                        FilterChip(
                            selected = state.platformPreset == preset,
                            onClick = { viewModel.applyPlatformPreset(preset) },
                            label = { Text(preset.labelAr) }
                        )
                    }
                }

                Text("الترميز (Codec):", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoCompressionCodec.entries.forEach { codec ->
                        FilterChip(
                            selected = state.codec == codec,
                            onClick = { viewModel.setCodec(codec) },
                            label = { Text(codec.labelAr) }
                        )
                    }
                }

                Text("الدقة القصوى:", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CompressionResolutionPreset.entries) { res ->
                        FilterChip(
                            selected = state.resolutionPreset == res,
                            onClick = { viewModel.setResolutionPreset(res) },
                            label = { LtrContent { Text(res.labelAr) } }
                        )
                    }
                }

                Text("معدل الإطارات (FPS):", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 24, 30, 60).forEach { fps ->
                        FilterChip(
                            selected = state.targetFps == fps,
                            onClick = { viewModel.setTargetFps(fps) },
                            label = { LtrContent { Text("$fps FPS") } }
                        )
                    }
                }
            }
        }

        // Bitrate vs Target File Size (MB)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الضغط حسب الحجم المستهدف (Target MB)", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = state.useTargetFileSizeMode,
                        onCheckedChange = viewModel::setUseTargetFileSizeMode,
                        modifier = Modifier.testTag("target_mb_switch")
                    )
                }

                if (state.useTargetFileSizeMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10f, 25f, 100f).forEach { mb ->
                            FilterChip(
                                selected = state.targetFileSizeMb.roundToInt() == mb.toInt(),
                                onClick = { viewModel.setTargetFileSizeMb(mb) },
                                label = { LtrContent { Text("${mb.toInt()} MB") } }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("الحجم المستهدف المخصص:", style = MaterialTheme.typography.bodySmall)
                        LtrContent { Text("${state.targetFileSizeMb.roundToInt()} MB", style = MonoMetricStyle) }
                    }
                    Slider(
                        value = state.targetFileSizeMb,
                        onValueChange = { viewModel.setTargetFileSizeMb(it.roundToInt().toFloat()) },
                        valueRange = 3f..250f
                    )
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("معدل البت (Bitrate):", style = MaterialTheme.typography.bodySmall)
                        LtrContent { Text("${state.manualBitrateKbps} kbps", style = MonoMetricStyle) }
                    }
                    Slider(
                        value = state.manualBitrateKbps.toFloat(),
                        onValueChange = { viewModel.setManualBitrateKbps(it.roundToInt()) },
                        valueRange = 400f..12_000f
                    )
                }

                // Live Compression Estimator Preview
                state.liveEstimate?.let { est ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("المعاينة المتوقعة قبل التنفيذ", style = MaterialTheme.typography.labelLarge)
                            LtrContent {
                                Text(
                                    text = "الحجم المتوقع: ${FormatUtils.formatBytes(est.estimatedSizeBytes)} (${est.compressionRatioPercent}% من الأصل) • ${est.calculatedVideoBitrateBps / 1000} kbps",
                                    style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = viewModel::compressPrimaryNow,
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compress_now_button")
                    ) {
                        Icon(Icons.Rounded.Compress, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ضغط فوري")
                    }
                    FilledTonalButton(
                        onClick = viewModel::enqueueCompressionInBackground,
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compress_background_button")
                    ) {
                        Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جدولة الدفعة")
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchAndSplitTabContent(
    state: SmartCompressorUiState,
    viewModel: SmartCompressorViewModel,
    onPickIntro: () -> Unit,
    onPickOutro: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Multi-Aspect Batch Export
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AspectRatio, null, tint = MaterialTheme.colorScheme.primary)
                    Text("التصدير متعدد المقاسات دفعة واحدة", style = MaterialTheme.typography.titleMedium)
                }
                val options = listOf(
                    EditorAspectRatio.RATIO_16_9,
                    EditorAspectRatio.RATIO_9_16,
                    EditorAspectRatio.RATIO_1_1,
                    EditorAspectRatio.RATIO_4_5
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(options) { ratio ->
                        FilterChip(
                            selected = state.selectedAspects.contains(ratio),
                            onClick = { viewModel.toggleAspect(ratio) },
                            label = { LtrContent { Text(ratio.labelAr) } }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runMultiAspectNow(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("تصدير الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runMultiAspectNow(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("في الخلفية") }
                }
            }
        }

        // Batch Intro / Outro Stamping
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.MovieFilter, null, tint = MaterialTheme.colorScheme.secondary)
                    Text("إضافة مقدمة وخاتمة جماعياً (Intro / Outro Stamp)", style = MaterialTheme.typography.titleMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPickIntro, modifier = Modifier.weight(1f)) {
                        Text(if (state.introUri.isBlank()) "اختر المقدمة" else "مقدمة جاهزة ✓")
                    }
                    OutlinedButton(onClick = onPickOutro, modifier = Modifier.weight(1f)) {
                        Text(if (state.outroUri.isBlank()) "اختر الخاتمة" else "خاتمة جاهزة ✓")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runIntroOutroBatch(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("ختم الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runIntroOutroBatch(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("جدولة للخلفية") }
                }
            }
        }

        // 6-Mode Lossless Video Splitter
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.ContentCut, null, tint = MaterialTheme.colorScheme.tertiary)
                    Text("مقسم الفيديو الاحترافي (بدون إعادة ترميز)", style = MaterialTheme.typography.titleMedium)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoSplitMode.entries) { m ->
                        FilterChip(
                            selected = state.splitMode == m,
                            onClick = { viewModel.setSplitMode(m) },
                            label = { Text(m.labelAr) }
                        )
                    }
                }

                when (state.splitMode) {
                    VideoSplitMode.CUSTOM_DURATION -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("المدة لكل جزء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.customSplitSec}s", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.customSplitSec.toFloat(),
                            onValueChange = { viewModel.setCustomSplitSec(it.roundToInt()) },
                            valueRange = 5f..180f
                        )
                    }
                    VideoSplitMode.EQUAL_PARTS -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("عدد الأجزاء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.equalPartsCount} أجزاء", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.equalPartsCount.toFloat(),
                            onValueChange = { viewModel.setEqualPartsCount(it.roundToInt()) },
                            valueRange = 2f..12f
                        )
                    }
                    VideoSplitMode.MAX_SIZE_MB -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("أقصى حجم لكل جزء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.maxPartMb} MB", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.maxPartMb.toFloat(),
                            onValueChange = { viewModel.setMaxPartMb(it.roundToInt()) },
                            valueRange = 5f..100f
                        )
                    }
                    VideoSplitMode.CHAPTER_TIMESTAMPS -> {
                        OutlinedTextField(
                            value = state.chaptersText,
                            onValueChange = viewModel::setChaptersText,
                            label = { Text("طوابع الفصول (مثال: 00:30 العنوان)") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> Unit
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runSplitNow(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("split_now_button")
                    ) { Text("تقسيم الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runSplitNow(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("في الخلفية") }
                }
            }
        }
    }
}

@Composable
private fun LosslessAndQueueTabContent(
    state: SmartCompressorUiState,
    workInfos: List<WorkInfo>,
    viewModel: SmartCompressorViewModel,
    onPickAudio: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Container Remux + Fast Audio Replace + Rotation + Fast-Start
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("أدوات Lossless بدون إعادة ترميز (MediaMuxer)", style = MaterialTheme.typography.titleMedium)

                // Container Remux
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LosslessContainerFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = state.containerFormat == fmt,
                            onClick = { viewModel.setContainerFormat(fmt) },
                            label = { LtrContent { Text(fmt.ext.uppercase()) } }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = viewModel::runContainerRemux,
                    enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تحويل الحاوية (${state.containerFormat.labelAr})")
                }

                // Replace Audio Lossless
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPickAudio, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Audiotrack, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.replacementAudioUri.isBlank()) "صوت بديل" else "الصوت جاهز ✓")
                    }
                    FilledTonalButton(
                        onClick = viewModel::runAudioReplacementLossless,
                        enabled = state.selectedVideoUris.isNotEmpty() && state.replacementAudioUri.isNotBlank() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("دمج بدون ترميز") }
                }

                // Fix Rotation Lossless
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 90, 180, 270).forEach { deg ->
                        FilterChip(
                            selected = state.rotationDegrees == deg,
                            onClick = { viewModel.setRotationDegrees(deg) },
                            label = { LtrContent { Text("${deg}°") } }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = viewModel::runFixRotationLossless,
                    enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.RotateRight, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تعديل التدوير فوراً بدون ترميز (${state.rotationDegrees}°)")
                }

                // Fast-Start moov Optimization
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runOptimizeFastStart(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("fast_start_button")
                    ) {
                        Icon(Icons.Rounded.Bolt, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("MP4 Fast-Start (moov)")
                    }
                    OutlinedButton(
                        onClick = { viewModel.runOptimizeFastStart(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("دفعة بالخلفية") }
                }
            }
        }

        // WorkManager Background Queue Card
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
                    Text("مهام الخلفية المستمرة (WorkManager)", style = MaterialTheme.typography.titleSmall)
                    if (workInfos.any { !it.state.isFinished }) {
                        OutlinedButton(onClick = viewModel::cancelAllBackgroundJobs) { Text("إلغاء الكل") }
                    }
                }

                if (workInfos.isEmpty()) {
                    Text("لا توجد مهام مجدولة حالياً في WorkManager.", style = MaterialTheme.typography.bodySmall)
                } else {
                    workInfos.take(6).forEach { wi ->
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    wi.outputData.getString("out_note").orEmpty().ifBlank { "مهمة دفعة #${wi.id.toString().take(6)}" },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                LtrContent {
                                    Text(wi.state.name, style = MonoMetricStyle)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
