package com.example.ui.screens.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.FormatUtils
import com.example.data.editor.ArabicSpeechDictationController
import com.example.data.editor.TimelineEditMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorStudioScreen(
    viewModel: EditorViewModel,
    initialProjectId: Long = 0L,
    initialVideoUri: String = "",
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val templates by viewModel.savedTemplates.collectAsStateWithLifecycle()
    val libraryVideos by viewModel.libraryVideos.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showExportSheet by remember { mutableStateOf(false) }
    var showAddClipSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    LaunchedEffect(initialProjectId, initialVideoUri) {
        viewModel.initialize(initialProjectId, initialVideoUri)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12)
    ) { uris ->
        viewModel.addVideoUris(uris)
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.addAudioLayerUri(uri)
    }

    val exportPortableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        viewModel.exportPortableBundleToUri(uri)
    }

    val importPortableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importPortableBundleFromUri(uri)
    }

    val referenceImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        viewModel.applyReinhardColorMatch(uri)
    }

    val cubeLutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importCubeLutUri(uri)
    }

    val pipVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        viewModel.addPipLayerUri(uri)
    }

    val importSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.importSrtUri(uri)
    }

    val exportSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri ->
        viewModel.exportSrtToUri(uri)
    }

    val context = LocalContext.current
    val dictationController = remember {
        ArabicSpeechDictationController(
            context = context,
            onResultText = { spoken -> viewModel.appendDictatedArabicSubtitle(spoken) },
            onStateChanged = { listening, err -> viewModel.setDictationListening(listening, err) }
        )
    }
    DisposableEffect(dictationController) {
        onDispose { dictationController.stop() }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            dictationController.startListening()
        } else {
            viewModel.setDictationListening(false, "يلزم منح إذن الميكروفون لاستخدام الإملاء الصوتي")
        }
    }

    val toggleArabicDictation: () -> Unit = {
        if (state.isListeningDictation) {
            dictationController.stop()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                dictationController.startListening()
            } else {
                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("editor_studio_screen"),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = state.project.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { showRenameDialog = true }
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = viewModel::undo,
                            enabled = state.canUndo,
                            modifier = Modifier.testTag("editor_undo_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع")
                        }
                        IconButton(
                            onClick = viewModel::redo,
                            enabled = state.canRedo,
                            modifier = Modifier.testTag("editor_redo_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "إعادة")
                        }
                        IconButton(
                            onClick = viewModel::cycleSafeZoneMode,
                            modifier = Modifier.testTag("editor_safe_zone_button")
                        ) {
                            Icon(Icons.Rounded.GridOn, contentDescription = "تبديل شبكات الأمان والتكوين")
                        }
                        Button(
                            onClick = { showExportSheet = true },
                            enabled = state.project.clips.isNotEmpty(),
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .testTag("editor_open_export_button")
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تصدير")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // 1. Live ExoPlayer Preview + Safe Zone Guides + Stage 5 Split/Eyedropper/Warp Overlays
                EditorPreviewViewport(
                    player = viewModel.previewPlayer,
                    project = state.project,
                    safeZoneMode = state.safeZoneMode,
                    playheadMs = state.playheadMs,
                    isPlaying = state.isPlaying,
                    splitCompareEnabled = state.splitCompareEnabled,
                    splitCompareX = state.splitCompareX,
                    zebraWarningEnabled = state.zebraWarningEnabled,
                    isEyedropperActive = state.isEyedropperActive,
                    selectedPip = state.selectedPip,
                    isCornerWarpEditActive = state.isCornerWarpEditActive,
                    isObjectTrackPickMode = state.isObjectTrackPickMode,
                    isFreehandDrawMode = state.isFreehandDrawMode,
                    freehandPendingPoints = state.freehandPendingPoints,
                    freehandDrawColorArgb = state.freehandDrawColorArgb,
                    onSplitCompareXChange = viewModel::setBeforeAfterSplitX,
                    onEyedropperTap = viewModel::applyEyedropperWhiteBalanceAt,
                    onWarpCornerDrag = viewModel::updatePipWarpCorner,
                    onObjectTrackTap = viewModel::detectAndTrackObjectAt,
                    onFreehandPoint = viewModel::appendFreehandPoint,
                    onFreehandEnd = viewModel::finishFreehandStroke,
                    onTogglePlay = viewModel::togglePlayPause,
                    onSeekMs = viewModel::seekToTimelineMs,
                    onAddClipsClick = { showAddClipSheet = true }
                )

                // 2. Quick Mode Strip (Ripple vs Overwrite + Safe Zone badge + Add Media)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = viewModel::toggleEditMode,
                        label = {
                            Text(
                                if (state.project.editMode == TimelineEditMode.RIPPLE) {
                                    "مغناطيسي Ripple"
                                } else "ثابت Overwrite"
                            )
                        },
                        modifier = Modifier.testTag("editor_edit_mode_chip")
                    )
                    AssistChip(
                        onClick = { showAddClipSheet = true },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("إضافة مقطع") }
                    )
                    if (state.safeZoneMode.name != "NONE") {
                        Text(
                            text = state.safeZoneMode.labelAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // 3. Pinch-to-Zoom Multi-Track Timeline with Beat Grid + V2-PIP + Filmstrips
                MultiTrackTimelinePanel(
                    project = state.project,
                    selectedClipId = state.selectedClip?.id,
                    selectedPipId = state.selectedPip?.id,
                    multiSelectedIds = state.multiSelectedClipIds,
                    playheadMs = state.playheadMs,
                    pxPerSec = state.timelinePxPerSec,
                    beatSnapEnabled = state.beatSnapEnabled,
                    thumbnailsByClipId = state.thumbnailsByClipId,
                    onZoomChange = viewModel::setTimelineZoom,
                    onSeekMs = viewModel::seekToTimelineMs,
                    onSelectClip = viewModel::selectClip,
                    onSelectPip = {
                        viewModel.selectPipLayer(it)
                        viewModel.setActiveTab(EditorToolTab.PIP_CHROMA)
                    },
                    onToggleMultiSelectClip = viewModel::toggleMultiSelectClip,
                    onAddVideoClick = { showAddClipSheet = true },
                    onAddAudioClick = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                )

                // 4. Category Tool Tabs
                ScrollableTabRow(
                    selectedTabIndex = EditorToolTab.entries.indexOf(state.activeTab),
                    edgePadding = 8.dp
                ) {
                    EditorToolTab.entries.forEach { tab ->
                        Tab(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.setActiveTab(tab) },
                            text = { Text(tab.labelAr) }
                        )
                    }
                }

                // 5. Active Tool Controls
                EditorToolTabContent(
                    state = state,
                    templates = templates,
                    viewModel = viewModel,
                    onAddAudioClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                    onAddPipVideoClick = {
                        pipVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    onPickReferenceImage = {
                        referenceImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onImportCubeLut = {
                        cubeLutLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                    },
                    onExportPortableClick = {
                        exportPortableLauncher.launch("${state.project.title.ifBlank { "project" }}.vhproj.json")
                    },
                    onImportPortableClick = {
                        importPortableLauncher.launch(arrayOf("application/json", "*/*"))
                    },
                    onImportSrtClick = {
                        importSrtLauncher.launch(arrayOf("text/plain", "application/x-subrip", "text/vtt", "*/*"))
                    },
                    onExportSrtClick = {
                        exportSrtLauncher.launch("${state.project.title.ifBlank { "subtitles" }}.srt")
                    },
                    onToggleArabicDictation = toggleArabicDictation,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Busy / Export Progress Modal Overlay
        if (state.isBusy) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(state.busyLabel.ifBlank { "جاري المعالجة..." }, style = MaterialTheme.typography.titleSmall)
                        if (state.exportProgressPercent > 0) {
                            LinearProgressIndicator(
                                progress = { state.exportProgressPercent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("${state.exportProgressPercent}%", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        EditorExportSheet(
            state = state,
            onDismiss = { showExportSheet = false },
            onExportFull = viewModel::exportFullProject,
            onExportLossless = viewModel::exportLosslessFastTrimSelected
        )
    }

    if (showAddClipSheet) {
        ModalBottomSheet(onDismissRequest = { showAddClipSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("إضافة مقاطع للخط الزمني", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        showAddClipSheet = false
                        videoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("اختيار من منتقي النظام (Photo Picker)")
                }

                if (libraryVideos.isNotEmpty()) {
                    Text("أو اختر من مكتبة فيديوهاتك المفهرسة:", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(libraryVideos, key = { it.uriString }) { vid ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.addLibraryVideo(vid)
                                        showAddClipSheet = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(vid.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${FormatUtils.formatDuration(vid.durationMs)} • ${vid.width}x${vid.height}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text("إضافة", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showRenameDialog) {
        var newName by remember { mutableStateOf(state.project.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("تسمية المشروع") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("اسم المشروع") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameProject(newName)
                    showRenameDialog = false
                }) { Text("حفظ") }
            },
            dismissButton = { OutlinedButton(onClick = { showRenameDialog = false }) { Text("إلغاء") } }
        )
    }
}
