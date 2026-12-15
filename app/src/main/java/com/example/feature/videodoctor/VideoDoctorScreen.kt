package com.example.feature.videodoctor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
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
                item {
                    VideoDoctorSelectorCard(
                        state = state,
                        onPickPrimary = {
                            primaryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onSendToEditor = onSendToEditor,
                        onSendToCompressor = onSendToCompressor,
                        onPlayOutputVideo = onPlayOutputVideo
                    )
                }

                when (state.selectedTab) {
                    0 -> videoDoctorInspectTab(
                        state = state,
                        onRepairContainer = viewModel::repairContainerFastStart,
                        onStripMetadata = viewModel::stripMetadataPrivacy,
                        onSelectPlatform = viewModel::selectPlatform,
                        onToggleSafeZone = viewModel::toggleSafeZone,
                        onAutoFixCompliance = viewModel::autoFixPlatformCompliance
                    )

                    1 -> videoDoctorCompareTab(
                        state = state,
                        onPickCompareVideo = {
                            comparePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onScrubPositionChange = viewModel::refreshSyncCompareFrames,
                        onExportSplitCompare = viewModel::exportBeforeAfterSplitVideo,
                        onAudioSyncOffsetChange = viewModel::updateAudioSyncOffsetMs,
                        onExportAudioSync = viewModel::exportLiveAudioSync,
                        onUpdatePublishKit = viewModel::updatePublishKitFields,
                        onExportPublishKit = viewModel::exportSocialPublishKit
                    )

                    else -> videoDoctorOcrReportsTab(
                        state = state,
                        onRunOcr = viewModel::runFrameOcr,
                        onCopyOcrText = { text ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("OCR Text", text))
                        },
                        onTimedIntervalChange = viewModel::updateTimedFrameInterval,
                        onExportTimedFrames = viewModel::exportTimedFrames,
                        onGenerateContactSheet = viewModel::generateContactSheet,
                        onGenerateSpriteSheet = viewModel::generateSpriteSheet,
                        onExportPdfReport = viewModel::exportPdfReport,
                        onExportHtml5Album = viewModel::exportHtml5Album
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoDoctorSelectorCard(
    state: VideoDoctorUiState,
    onPickPrimary: () -> Unit,
    onSendToEditor: (String) -> Unit,
    onSendToCompressor: (String) -> Unit,
    onPlayOutputVideo: (String, String) -> Unit
) {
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
                    onClick = onPickPrimary,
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
            state.lastOutput?.let { out ->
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
