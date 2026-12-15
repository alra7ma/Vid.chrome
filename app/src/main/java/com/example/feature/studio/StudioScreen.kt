package com.example.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ui.MediaAccessCard
import com.example.core.ui.StatSummaryCard
import com.example.core.ui.VidyohatekRoadmapStages
import com.example.core.util.FormatUtils
import com.example.core.util.ltrIsolate
import com.example.data.model.MediaPermissionState
import com.example.data.model.SmartAlbumType
import com.example.data.model.VideoItem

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

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val uhdCount = state.smartAlbums.firstOrNull { it.type == SmartAlbumType.ULTRA_HD_4K }?.count ?: 0
                    StatSummaryCard(
                        title = "المقاطع المفهرسة",
                        valueLtr = state.videosCount.toString(),
                        subtitle = "${ltrIsolate(uhdCount.toString())} بدقة \u20664K\u2069",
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

            item {
                StudioToolsGridSection(
                    state = state,
                    onOpenEditor = onOpenEditor,
                    onOpenAudioStudio = onOpenAudioStudio,
                    onOpenAutoCreation = onOpenAutoCreation,
                    onOpenCompressor = onOpenCompressor,
                    onOpenVideoDoctor = onOpenVideoDoctor,
                    onOpenThumbnailStudio = onOpenThumbnailStudio,
                    onOpenTeleprompter = onOpenTeleprompter,
                    onOpenCaptureStudio = onOpenCaptureStudio,
                    onOpenVault = onOpenVault,
                    onOpenLatestPlayer = { onOpenLatestPlayer(state.recentVideos.firstOrNull()) },
                    onOpenWifiShare = onOpenWifiShare,
                    onOpenDlnaCast = onOpenDlnaCast,
                    onOpenTaskCenter = onOpenTaskCenter,
                    onOpenDownloader = onOpenDownloader,
                    onOpenWebSniffer = onOpenWebSniffer,
                    onOpenDuplicates = onOpenDuplicates,
                    onOpenStorageDashboard = onOpenStorageDashboard,
                    onOpenLargeFiles = onOpenLargeFiles,
                    onOpenCodecInspector = onOpenCodecInspector
                )
            }

            if (state.recentVideos.isNotEmpty()) {
                item {
                    StudioRecentVideosSection(
                        recentVideos = state.recentVideos,
                        loadThumbnail = viewModel::loadThumbnail,
                        onOpenGallery = onOpenGallery,
                        onPlayVideo = onPlayVideo
                    )
                }
            }

            item {
                StudioDraftsSection(
                    projects = state.projects,
                    onCreateDraftClick = { showDraftDialog = true },
                    onOpenEditor = onOpenEditor,
                    onDeleteDraft = viewModel::deleteDraft
                )
            }

            item {
                StudioRoadmapSection(
                    completedStagesCount = completedStagesCount,
                    totalStagesCount = totalStagesCount
                )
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
