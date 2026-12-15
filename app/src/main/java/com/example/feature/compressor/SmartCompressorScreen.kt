package com.example.feature.compressor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VideoFile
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent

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
