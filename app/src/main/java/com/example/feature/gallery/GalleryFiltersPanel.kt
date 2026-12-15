package com.example.feature.gallery

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.VideoThumbnailBox
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.model.DurationFilter
import com.example.data.model.OrientationFilter
import com.example.data.model.ResolutionFilter
import com.example.data.model.SortOption
import com.example.data.model.VideoItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalleryFiltersPanel(
    state: GalleryUiState,
    viewModel: GalleryViewModel
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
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
                        label = { Text(if (mb == 0) "كل الأحجام" else "> \u2066${mb}MB\u2069") }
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

@Composable
internal fun GalleryEmptyStateCard(
    totalVideosCount: Int,
    onResetFilters: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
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
                text = if (totalVideosCount == 0) "لا توجد فيديوهات مفهرسة حالياً" else "لا توجد نتائج مطابقة للفلاتر الحالية",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (totalVideosCount == 0) {
                    "امنح إذن الوسائط أو اختر مقاطع عبر منتقي النظام أو مجلد SAF."
                } else {
                    "جرّب تخفيف شروط الفلترة أو البحث بكلمة أخرى."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (totalVideosCount > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onResetFilters) {
                    Text("إظهار جميع الفيديوهات")
                }
            }
        }
    }
}

@Composable
internal fun GalleryVideoCard(
    video: VideoItem,
    loadThumbnail: suspend (String) -> Bitmap?,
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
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
                        tint = if (video.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onPrimary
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
