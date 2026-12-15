package com.example.feature.gallery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import com.example.data.model.MediaPermissionState
import com.example.data.model.VideoItem

@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    snackbarHostState: SnackbarHostState,
    onPlayVideo: (VideoItem) -> Unit,
    onCastVideo: (VideoItem) -> Unit,
    onEditVideo: (VideoItem) -> Unit = {},
    onCompressVideo: (VideoItem) -> Unit = {},
    onInspectDoctor: (VideoItem) -> Unit = {},
    onExtractAudio: (VideoItem) -> Unit = {},
    onCreateThumbnail: (VideoItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showFilters by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshVideos() }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris -> viewModel.onPickedVideos(uris) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> viewModel.onSafFolderSelected(uri) }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 840.dp -> 4
            maxWidth >= 600.dp -> 3
            else -> 2
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.filter.query,
                        onValueChange = viewModel::updateQuery,
                        placeholder = { Text("ابحث بالاسم، المجلد، أو الوسم...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.filter.query.isNotEmpty()) {
                                IconButton(
                                    onClick = { viewModel.updateQuery("") },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "مسح البحث")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gallery_search_input")
                    )

                    IconButton(
                        onClick = { showFilters = !showFilters },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gallery_filter_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = "خيارات الفلترة",
                            tint = if (showFilters) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }

                    IconButton(
                        onClick = viewModel::refreshVideos,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "تحديث")
                    }
                }

                if (state.isLoading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.smartAlbums, key = { it.type.name }) { album ->
                    FilterChip(
                        selected = state.filter.selectedAlbum == album.type,
                        onClick = { viewModel.selectAlbum(album.type) },
                        label = { Text("${album.type.titleAr} (${album.count})") },
                        modifier = Modifier.testTag("smart_album_${album.type.name}")
                    )
                }
            }

            AnimatedVisibility(visible = showFilters) {
                GalleryFiltersPanel(state = state, viewModel = viewModel)
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("gallery_video_grid")
            ) {
                if (state.permissionState != MediaPermissionState.GRANTED_FULL) {
                    item(span = { GridItemSpan(columns) }) {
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

                if (state.filteredVideos.isEmpty() && !state.isLoading) {
                    item(span = { GridItemSpan(columns) }) {
                        GalleryEmptyStateCard(
                            totalVideosCount = state.totalVideosCount,
                            onResetFilters = viewModel::resetFilters
                        )
                    }
                } else {
                    items(state.filteredVideos, key = { it.uriString }) { video ->
                        GalleryVideoCard(
                            video = video,
                            loadThumbnail = viewModel::loadThumbnail,
                            onClick = { onPlayVideo(video) },
                            onOpenInfo = { viewModel.openVideoDetail(video) },
                            onToggleFavorite = { viewModel.toggleFavorite(video) }
                        )
                    }
                }
            }
        }
    }

    val selected = state.selectedVideo
    if (selected != null) {
        VideoDetailBottomSheet(
            video = selected,
            bookmarksCount = state.selectedVideoBookmarks.size,
            onDismiss = viewModel::closeVideoDetail,
            onPlayVideo = {
                viewModel.closeVideoDetail()
                onPlayVideo(selected)
            },
            onCastVideo = {
                viewModel.closeVideoDetail()
                onCastVideo(selected)
            },
            onEditVideo = {
                viewModel.closeVideoDetail()
                onEditVideo(selected)
            },
            onCompressVideo = {
                viewModel.closeVideoDetail()
                onCompressVideo(selected)
            },
            onInspectDoctor = {
                viewModel.closeVideoDetail()
                onInspectDoctor(selected)
            },
            onExtractAudio = {
                viewModel.closeVideoDetail()
                onExtractAudio(selected)
            },
            onCreateThumbnail = {
                viewModel.closeVideoDetail()
                onCreateThumbnail(selected)
            },
            onToggleFavorite = { viewModel.toggleFavorite(selected) },
            onAddTag = viewModel::addTagToSelected,
            onRemoveTag = viewModel::removeTagFromSelected,
            onAddBookmark = viewModel::addBookmarkToSelected
        )
    }
}
