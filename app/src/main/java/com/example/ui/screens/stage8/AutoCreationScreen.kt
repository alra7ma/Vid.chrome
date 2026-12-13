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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.util.LtrContent
import com.example.data.editor.EditorAspectRatio
import com.example.data.stage8.CanvasVideoCreationEngine
import com.example.data.stage8.CollageGridLayout
import com.example.data.stage8.OverlayBgTheme
import com.example.data.stage8.OverlayGeneratorMode
import com.example.data.stage8.ReelsTemplateStyle
import com.example.data.stage8.SlideshowTransitionType
import com.example.ui.theme.MonoMetricStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoCreationScreen(
    viewModel: AutoCreationViewModel,
    initialTab: Int = 0,
    onPlayGeneratedVideo: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialTab) {
        AutoCreationTab.entries.getOrNull(initialTab)?.let { viewModel.selectTab(it) }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val slidePhotosPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris -> viewModel.addImagesToSlides(uris) }

    val musicPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> viewModel.setMusicUri(uri) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> viewModel.scanHighlightFolder(uri) }

    val highlightVideosPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris -> viewModel.loadPickedHighlightVideos(uris) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("استوديو الصناعة التلقائية") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("autocreat_back_button")) {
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
                AutoCreationTab.entries.forEach { tab ->
                    Tab(
                        selected = state.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(tab.titleAr, maxLines = 1) },
                        modifier = Modifier.testTag("autocreate_tab_${tab.ordinal}")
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
                        .testTag("auto_creation_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Output result quick-play card
                    val outUri = state.lastOutputUri
                    if (!outUri.isNullOrBlank()) {
                        item {
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("أحدث فيديو تم إنتاجه", style = MaterialTheme.typography.titleSmall)
                                        Text(state.lastOutputNote ?: "جاهز للتشغيل", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Button(onClick = { onPlayGeneratedVideo(outUri, "إنتاج تلقائي") }) {
                                        Text("تشغيل")
                                    }
                                }
                            }
                        }
                    }

                    // Global Style, Aspect Ratio & Background Music Bar
                    item {
                        GlobalCreationStyleCard(
                            state = state,
                            onSelectRatio = viewModel::setAspectRatio,
                            onSelectTemplate = viewModel::setReelsTemplate,
                            onPickMusic = { musicPicker.launch("audio/*") },
                            onClearMusic = viewModel::clearMusic,
                            onAnalyzeBeats = viewModel::analyzeAndSyncBeats
                        )
                    }

                    when (state.activeTab) {
                        AutoCreationTab.SLIDESHOW_COLLAGE_HIGHLIGHT -> {
                            item {
                                SlideshowAndCollageSection(
                                    state = state,
                                    viewModel = viewModel,
                                    onAddPhotos = {
                                        slidePhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                )
                            }
                            item {
                                AutoFolderHighlightSection(
                                    state = state,
                                    viewModel = viewModel,
                                    onPickFolder = { folderPicker.launch(null) },
                                    onPickVideos = {
                                        highlightVideosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                    }
                                )
                            }
                        }
                        AutoCreationTab.TIMELAPSE_STOPMOTION -> {
                            item {
                                TimeLapseStopMotionTab(
                                    state = state,
                                    viewModel = viewModel,
                                    onShowMessage = { /* snackbar already via VM if needed */ }
                                )
                            }
                        }
                        AutoCreationTab.TEXT_PROMO_TIMERS -> {
                            item {
                                TextToVideoAndPromoSection(
                                    state = state,
                                    viewModel = viewModel,
                                    onPickPromoImages = {
                                        slidePhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                )
                            }
                            item {
                                ProgressAndCountdownSection(state = state, viewModel = viewModel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalCreationStyleCard(
    state: AutoCreationUiState,
    onSelectRatio: (EditorAspectRatio) -> Unit,
    onSelectTemplate: (ReelsTemplateStyle) -> Unit,
    onPickMusic: () -> Unit,
    onClearMusic: () -> Unit,
    onAnalyzeBeats: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("المقاس والقالب والموسيقى الخلفية", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ratios = listOf(EditorAspectRatio.RATIO_9_16, EditorAspectRatio.RATIO_16_9, EditorAspectRatio.RATIO_1_1, EditorAspectRatio.RATIO_4_5)
                items(ratios) { ratio ->
                    FilterChip(
                        selected = state.aspectRatio == ratio,
                        onClick = { onSelectRatio(ratio) },
                        label = { LtrContent { Text(ratio.labelAr) } }
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReelsTemplateStyle.entries) { tpl ->
                    FilterChip(
                        selected = state.reelsTemplate == tpl,
                        onClick = { onSelectTemplate(tpl) },
                        label = { Text(tpl.labelAr) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(onClick = onPickMusic, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.musicLabel.isBlank()) "إضافة موسيقى" else state.musicLabel, maxLines = 1)
                }
                if (state.musicUriString.isNotBlank()) {
                    FilledTonalButton(
                        onClick = onAnalyzeBeats,
                        enabled = !state.isBusy,
                        modifier = Modifier.testTag("beat_sync_button")
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("مزامنة الإيقاع")
                    }
                    IconButton(onClick = onClearMusic) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "إزالة الموسيقى")
                    }
                }
            }
            state.beatAnalysis?.let { beats ->
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("تمت مزامنة الشرائح مع الإيقاع", style = MaterialTheme.typography.labelMedium)
                        LtrContent {
                            Text("${beats.detectedBpm} BPM • ${beats.energyPeaksCount} beats", style = MonoMetricStyle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideshowAndCollageSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onAddPhotos: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Slideshow Maker Card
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
                        Text("صانع الفيديو من الصور (${state.slides.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    FilledTonalButton(onClick = onAddPhotos, modifier = Modifier.testTag("slideshow_add_photos_button")) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إضافة صور")
                    }
                }

                Text("نوع الانتقال بين الصور:", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowTransitionType.entries) { tr ->
                        FilterChip(
                            selected = state.transition == tr,
                            onClick = { viewModel.setTransition(tr) },
                            label = { Text(tr.labelAr) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("مدة كل شريحة:", style = MaterialTheme.typography.bodyMedium)
                    LtrContent { Text("${String.format(java.util.Locale.US, "%.1f", state.globalSlideDurationMs / 1000f)}s", style = MonoMetricStyle) }
                }
                Slider(
                    value = state.globalSlideDurationMs.toFloat(),
                    onValueChange = { viewModel.setGlobalSlideDurationMs(it.toLong()) },
                    valueRange = 900f..5500f
                )

                state.slides.forEachIndexed { idx, slide ->
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AsyncImage(
                                model = slide.imageUri,
                                contentDescription = "شريحة ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                LtrContent {
                                    Text("#${idx + 1} • ${slide.durationMs}ms", style = MonoMetricStyle)
                                }
                                OutlinedTextField(
                                    value = slide.caption,
                                    onValueChange = { viewModel.updateSlideCaption(slide.id, it) },
                                    placeholder = { Text("نص الشريحة (اختياري)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Column {
                                IconButton(onClick = { viewModel.moveSlideUp(idx) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.ArrowUpward, "أعلى", modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { viewModel.moveSlideDown(idx) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.ArrowDownward, "أسفل", modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { viewModel.removeSlide(slide.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, "حذف الشريحة")
                            }
                        }
                    }
                }

                Button(
                    onClick = viewModel::generateSlideshow,
                    enabled = state.slides.isNotEmpty() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_slideshow_button")
                ) {
                    Icon(Icons.Rounded.MovieCreation, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("توليد فيديو الشرائح MP4")
                }
            }
        }

        // Photo Collage Grid Video Card
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.GridView, null, tint = MaterialTheme.colorScheme.secondary)
                    Text("شبكة تجميع الصور المتحركة (Collage Grid)", style = MaterialTheme.typography.titleMedium)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CollageGridLayout.entries) { lay ->
                        FilterChip(
                            selected = state.collageLayout == lay,
                            onClick = { viewModel.setCollageLayout(lay) },
                            label = { Text(lay.labelAr) }
                        )
                    }
                }
                OutlinedTextField(
                    value = state.collageTitle,
                    onValueChange = viewModel::setCollageTitle,
                    label = { Text("عنوان الكولاج (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = viewModel::generateCollageGrid,
                    enabled = state.slides.isNotEmpty() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_collage_button")
                ) {
                    Text("إنشاء فيديو كولاج متحرك")
                }
            }
        }
    }
}

@Composable
private fun AutoFolderHighlightSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onPickFolder: () -> Unit,
    onPickVideos: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.tertiary)
                Text("الملخص التلقائي من مجلد كامل", style = MaterialTheme.typography.titleMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onPickFolder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("highlight_pick_folder_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("فحص مجلد كامل")
                }
                OutlinedButton(
                    onClick = onPickVideos,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("اختيار مقاطع")
                }
            }

            if (state.highlightFolderLabel.isNotBlank()) {
                Text(
                    "المصدر: ${state.highlightFolderLabel} • لقطات مخططة: ${state.highlightPlan.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("المدة المستهدفة للملخص:", style = MaterialTheme.typography.bodyMedium)
                LtrContent { Text("${state.highlightTargetSec} sec", style = MonoMetricStyle) }
            }
            Slider(
                value = state.highlightTargetSec.toFloat(),
                onValueChange = { viewModel.setHighlightTargetSec(it.roundToInt()) },
                valueRange = 15f..60f
            )

            Button(
                onClick = viewModel::exportHighlightReel,
                enabled = state.highlightPlan.isNotEmpty() && !state.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_highlight_reel_button")
            ) {
                Text("توليد وتصدير الملخص التلقائي")
            }
        }
    }
}

@Composable
private fun TextToVideoAndPromoSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onPickPromoImages: () -> Unit
) {
    val cardCountPreview = remember(state.textScript) {
        CanvasVideoCreationEngine.splitScriptIntoCards(state.textScript).size
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Text-to-Video Reels Generator
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.TextFields, null, tint = MaterialTheme.colorScheme.primary)
                    Text("محوّل النصوص والمقالات إلى ريلز ($cardCountPreview شرائح)", style = MaterialTheme.typography.titleMedium)
                }
                OutlinedTextField(
                    value = state.textTitle,
                    onValueChange = viewModel::setTextTitle,
                    label = { Text("عنوان الريلز") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.textScript,
                    onValueChange = viewModel::setTextScript,
                    label = { Text("النص أو المقال (كل جملة/سطر يصبح شريحة متزامنة)") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("text_to_video_script_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تعليق صوتي تلقائي (TTS)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.textUseTts, onCheckedChange = viewModel::setTextUseTts)
                }
                Button(
                    onClick = viewModel::generateTextToVideoReels,
                    enabled = state.textScript.isNotBlank() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_text_reels_button")
                ) {
                    Text("صناعة فيديو الريلز من النص")
                }
            }
        }

        // Fast Promo Maker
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Campaign, null, tint = MaterialTheme.colorScheme.secondary)
                        Text("صانع الملخص التشويقي والبرومو", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(onClick = onPickPromoImages) {
                        Text("صور (${state.slides.size})")
                    }
                }
                OutlinedTextField(
                    value = state.promoBadge,
                    onValueChange = viewModel::setPromoBadge,
                    label = { Text("شارة العرض") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.promoHeadline,
                    onValueChange = viewModel::setPromoHeadline,
                    label = { Text("العنوان التشويقي الرئيسي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.promoCta,
                    onValueChange = viewModel::setPromoCta,
                    label = { Text("نص زر الدعوة للإجراء (CTA)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = viewModel::generateFastPromo,
                    enabled = state.promoHeadline.isNotBlank() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_fast_promo_button")
                ) {
                    Text("إنتاج البرومو السريع MP4")
                }
            }
        }
    }
}

@Composable
private fun ProgressAndCountdownSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.tertiary)
                Text("مولد أشرطة التقدم والعدادات التنازلية", style = MaterialTheme.typography.titleMedium)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OverlayGeneratorMode.entries) { m ->
                    FilterChip(
                        selected = state.overlayMode == m,
                        onClick = { viewModel.setOverlayMode(m) },
                        label = { Text(m.labelAr) }
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OverlayBgTheme.entries) { bg ->
                    FilterChip(
                        selected = state.overlayBgTheme == bg,
                        onClick = { viewModel.setOverlayBgTheme(bg) },
                        label = { Text(bg.labelAr) }
                    )
                }
            }
            if (state.overlayMode == OverlayGeneratorMode.PROGRESS_BAR_LINEAR || state.overlayMode == OverlayGeneratorMode.PROGRESS_CIRCLE_RING) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("المدة:", style = MaterialTheme.typography.bodyMedium)
                    LtrContent { Text("${state.overlayDurationSec} sec", style = MonoMetricStyle) }
                }
                Slider(
                    value = state.overlayDurationSec.toFloat(),
                    onValueChange = { viewModel.setOverlayDurationSec(it.roundToInt()) },
                    valueRange = 3f..45f
                )
            }
            Button(
                onClick = viewModel::generateProgressOrCountdownOverlay,
                enabled = !state.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("generate_overlay_timer_button")
            ) {
                Text("توليد وحفظ ملف العداد / شريط التقدم")
            }
        }
    }
}
