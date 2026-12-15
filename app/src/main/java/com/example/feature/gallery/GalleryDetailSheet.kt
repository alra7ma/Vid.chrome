package com.example.feature.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.model.VideoItem

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VideoDetailBottomSheet(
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
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (video.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "تبديل المفضلة",
                        tint = if (video.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
