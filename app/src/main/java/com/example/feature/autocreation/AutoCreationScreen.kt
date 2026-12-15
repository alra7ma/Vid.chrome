package com.example.feature.autocreation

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
                                    onShowMessage = { }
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
