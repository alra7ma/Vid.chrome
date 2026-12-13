package com.example.ui.screens.gallery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.domain.model.DurationFilter
import com.example.domain.model.MediaPermissionState
import com.example.domain.model.OrientationFilter
import com.example.domain.model.ResolutionFilter
import com.example.domain.model.SortOption
import com.example.domain.model.VideoItem
import com.example.ui.components.MediaAccessCard
import com.example.ui.components.VideoThumbnailBox
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    ) {
        viewModel.refreshVideos()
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
            // Search & Filter Bar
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

            // Smart Albums Horizontal Strip
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.smartAlbums, key = { it.type.name }) { album ->
                    val selected = state.filter.selectedAlbum == album.type
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.selectAlbum(album.type) },
                        label = {
                            Text("${album.type.titleAr} (${album.count})")
                        },
                        modifier = Modifier.testTag("smart_album_${album.type.name}")
                    )
                }
            }

            // Expandable Advanced Filters
            AnimatedVisibility(visible = showFilters) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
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
                            Text("فلاتر متقدمة", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = viewModel::resetFilters) {
                                Text("إعادة ضبط")
                            }
                        }

                        Text("الدقة:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ResolutionFilter.entries.forEach { res ->
                                FilterChip(
                                    selected = state.filter.resolutionFilter == res,
                                    onClick = { viewModel.selectResolution(res) },
                                    label = { LtrContent { Text(res.labelAr) } }
                                )
                            }
                        }

                        Text("الاتجاه والمدة:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OrientationFilter.entries.forEach { ori ->
                                FilterChip(
                                    selected = state.filter.orientationFilter == ori,
                                    onClick = { viewModel.selectOrientation(ori) },
                                    label = { Text(ori.labelAr) }
                                )
                            }
                            DurationFilter.entries.filter { it != DurationFilter.ALL }.forEach { dur ->
                                FilterChip(
                                    selected = state.filter.durationFilter == dur,
                                    onClick = {
                                        viewModel.selectDuration(
                                            if (state.filter.durationFilter == dur) DurationFilter.ALL else dur
                                        )
                                    },
                                    label = { Text(dur.labelAr) }
                                )
                            }
                            FilterChip(
                                selected = state.filter.only60Fps,
                                onClick = viewModel::toggle60FpsOnly,
                                label = { LtrContent { Text("60fps+") } }
                            )
                        }

                        Text("الصيغة والحجم:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.availableFormats.forEach { fmt ->
                                FilterChip(
                                    selected = state.filter.formatFilter == fmt,
                                    onClick = { viewModel.selectFormat(fmt) },
                                    label = { LtrContent { Text(fmt) } }
                                )
                            }
                            listOf(0, 50, 100, 300).forEach { mb ->
                                FilterChip(
                                    selected = state.filter.minSizeMb == mb,
                                    onClick = { viewModel.selectMinSizeMb(mb) },
                                    label = {
                                        Text(if (mb == 0) "كل الأحجام" else "> \u2066${mb}MB\u2069")
                                    }
                                )
                            }
                        }

                        if (state.availableTags.isNotEmpty()) {
                            Text("الوسوم:", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.availableTags.forEach { tag ->
                                    FilterChip(
                                        selected = state.filter.selectedTag == tag,
                                        onClick = { viewModel.selectTag(tag) },
                                        label = { Text("#$tag") }
                                    )
                                }
                            }
                        }

                        Text("الترتيب:", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SortOption.entries.forEach { sort ->
                                FilterChip(
                                    selected = state.filter.sortOption == sort,
                                    onClick = { viewModel.selectSort(sort) },
                                    label = { Text(sort.labelAr) }
                                )
                            }
                        }
                    }
                }
            }

            // Video Grid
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
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gallery_empty_state_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VideoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (state.totalVideosCount == 0) {
                                        "لا توجد فيديوهات مفهرسة حالياً"
                                    } else {
                                        "لا توجد نتائج مطابقة للفلاتر الحالية"
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (state.totalVideosCount == 0) {
                                        "امنح إذن الوسائط أو اختر مقاطع عبر منتقي النظام أو مجلد SAF."
                                    } else {
                                        "جرّب تخفيف شروط الفلترة أو البحث بكلمة أخرى."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (state.totalVideosCount > 0) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Button(onClick = viewModel::resetFilters) {
                                        Text("إظهار جميع الفيديوهات")
                                    }
                                }
                            }
                        }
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

@Composable
private fun GalleryVideoCard(
    video: VideoItem,
    loadThumbnail: suspend (String) -> android.graphics.Bitmap?,
    onClick: () -> Unit,
    onOpenInfo: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("gallery_video_card_${video.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column {
            Box {
                VideoThumbnailBox(
                    uriString = video.uriString,
                    loadThumbnail = loadThumbnail,
                    durationBadge = FormatUtils.formatDuration(video.durationMs),
                    resolutionBadge = FormatUtils.formatResolutionBadge(video.width, video.height),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp)
                )
                IconButton(
                    onClick = onOpenInfo,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "تفاصيل الفيديو",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = if (video.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (video.isFavorite) "إزالة من المفضلة" else "إضافة للمفضلة",
                        tint = if (video.isFavorite) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    )
                }
            }

            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                LtrContent {
                    Text(
                        text = buildString {
                            append(FormatUtils.formatBytes(video.sizeBytes))
                            append(" • ")
                            append(video.formatLabel)
                            if (video.fps > 0f) {
                                append(" • ")
                                append(FormatUtils.formatFps(video.fps))
                            }
                        },
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${video.folderName} • ${video.orientation.labelAr}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VideoDetailBottomSheet(
    video: VideoItem,
    bookmarksCount: Int,
    onDismiss: () -> Unit,
    onPlayVideo: () -> Unit,
    onCastVideo: () -> Unit,
    onEditVideo: () -> Unit,
    onCompressVideo: () -> Unit,
    onInspectDoctor: () -> Unit,
    onExtractAudio: () -> Unit,
    onCreateThumbnail: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddTag: (String) -> Unit,
    onRemoveTag: (String) -> Unit,
    onAddBookmark: (String) -> Unit
) {
    var newTag by remember { mutableStateOf("") }
    var bookmarkNote by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "المجلد: ${video.folderName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (video.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "تبديل المفضلة",
                        tint = if (video.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPlayVideo,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_play_video_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تشغيل احترافي")
                }
                OutlinedButton(
                    onClick = onCastVideo,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_cast_dlna_button")
                ) {
                    Icon(Icons.Rounded.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("بث للتلفاز")
                }
            }
            OutlinedButton(
                onClick = onEditVideo,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_edit_video_button")
            ) {
                Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("تعديل في المحرر متعدد المسارات")
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AssistChip(
                    onClick = onCompressVideo,
                    leadingIcon = { Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("ضغط ذكي") },
                    modifier = Modifier.testTag("sheet_compress_video_button")
                )
                AssistChip(
                    onClick = onInspectDoctor,
                    leadingIcon = { Icon(Icons.Rounded.MedicalServices, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("طبيب الفيديو") },
                    modifier = Modifier.testTag("sheet_doctor_video_button")
                )
                AssistChip(
                    onClick = onExtractAudio,
                    leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("استخراج الصوت") },
                    modifier = Modifier.testTag("sheet_audio_video_button")
                )
                AssistChip(
                    onClick = onCreateThumbnail,
                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("صورة مصغرة") },
                    modifier = Modifier.testTag("sheet_thumb_video_button")
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                LtrContent {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Resolution: ${video.width}x${video.height} (${FormatUtils.formatResolutionBadge(video.width, video.height)})",
                            style = MonoMetricStyle
                        )
                        Text(
                            text = "Size: ${FormatUtils.formatBytes(video.sizeBytes)} • Duration: ${FormatUtils.formatDuration(video.durationMs)}",
                            style = MonoMetricStyle
                        )
                        Text(
                            text = "Format: ${video.mimeType} • FPS: ${FormatUtils.formatFps(video.fps)} • Bitrate: ${FormatUtils.formatBitrate(video.bitrateBps)}",
                            style = MonoMetricStyle
                        )
                    }
                }
            }

            HorizontalDivider()

            Text("الوسوم المخصصة", style = MaterialTheme.typography.titleSmall)
            if (video.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    video.tags.forEach { tag ->
                        AssistChip(
                            onClick = { onRemoveTag(tag) },
                            label = { Text("#$tag ✕") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Label, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newTag,
                    onValueChange = { newTag = it },
                    label = { Text("أضف وسماً (مثلاً: مونتاج)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onAddTag(newTag)
                        newTag = ""
                    },
                    enabled = newTag.isNotBlank()
                ) {
                    Text("إضافة")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = bookmarkNote,
                    onValueChange = { bookmarkNote = it },
                    label = { Text("إشارة مرجعية ($bookmarksCount محفوظة)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onAddBookmark(bookmarkNote)
                        bookmarkNote = ""
                    }
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("حفظ")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
