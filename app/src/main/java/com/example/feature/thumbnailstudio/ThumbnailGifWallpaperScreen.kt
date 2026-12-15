package com.example.feature.thumbnailstudio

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
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThumbnailGifWallpaperScreen(
    viewModel: ThumbnailGifWallpaperViewModel,
    initialVideoUri: String = "",
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSourceVideo(uri.toString(), uri.lastPathSegment ?: "فيديو")
    }

    val splitSecondPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSecondaryVideo(uri.toString())
    }

    LaunchedEffect(initialVideoUri) {
        if (initialVideoUri.isNotBlank() && state.sourceVideoUri.isBlank()) {
            viewModel.setSourceVideo(initialVideoUri)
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
                title = { Text("استوديو المصغرات وGIF والخلفية الحية") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("thumb_studio_back_btn")) {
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
                    text = { Text("مصغرات 16:9") },
                    modifier = Modifier.testTag("stage9_tab_thumbnail")
                )
                Tab(
                    selected = state.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    text = { Text("GIF وملصق WebP") },
                    modifier = Modifier.testTag("stage9_tab_gif_webp")
                )
                Tab(
                    selected = state.selectedTab == 2,
                    onClick = { viewModel.selectTab(2) },
                    text = { Text("خلفية الفيديو الحية") },
                    modifier = Modifier.testTag("stage9_tab_wallpaper")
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
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.sourceVideoTitle.ifBlank { "اختر فيديو للبدء" },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (state.sourceVideoUri.isBlank()) "اضغط لاختيار مقطع للمصغرة أو GIF أو الخلفية" else "تم التحميل وجاهز للتخصيص",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                },
                                modifier = Modifier.testTag("thumb_pick_video_btn")
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اختيار فيديو")
                            }
                        }
                    }
                }

                when (state.selectedTab) {
                    0 -> item {
                        ThumbnailCreatorTab(
                            state = state,
                            onPickSplitSecondVideo = {
                                splitSecondPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            onFindBestSmiling = viewModel::findBestSmilingFrames,
                            onApplySmilingCandidate = viewModel::applySmilingFrameCandidate,
                            onUpdateDesignSpec = viewModel::updateDesignSpec,
                            onSaveThumbnail = viewModel::saveThumbnail16x9
                        )
                    }
                    1 -> item {
                        GifAndWebpTab(
                            state = state,
                            onUpdateGifConfig = viewModel::updateGifConfig,
                            onExportGif = viewModel::exportAdvancedGif,
                            onUpdateWebpSpec = viewModel::updateWebpSpec,
                            onExportWebp = viewModel::exportAnimatedWebpSticker
                        )
                    }
                    2 -> item {
                        LiveWallpaperTab(
                            state = state,
                            onSaveWallpaperConfig = viewModel::saveLiveWallpaperConfig
                        )
                    }
                }
            }
        }
    }
}
