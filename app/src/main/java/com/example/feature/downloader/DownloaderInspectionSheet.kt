package com.example.feature.downloader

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.model.InspectedMedia
import com.example.data.model.VideoChapterItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InspectedMediaCard(
    media: InspectedMedia,
    selectedFormatId: String,
    onSelectFormat: (String) -> Unit,
    clipStart: String,
    clipEnd: String,
    onClipRangeChange: (String, String) -> Unit,
    downloadAllSubtitles: Boolean,
    selectedSubtitleLangs: Set<String>,
    onToggleAllSubs: (Boolean) -> Unit,
    onToggleSubLang: (String) -> Unit,
    onClickDescriptionLink: (String) -> Unit,
    onDownloadChapter: (VideoChapterItem) -> Unit,
    onSplitAllChapters: () -> Unit,
    onDownloadPlaylist: () -> Unit,
    onDownloadSubsBatch: () -> Unit,
    onStartDownload: () -> Unit
) {
    var showFullDesc by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (media.thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = media.thumbnailUrl,
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = media.title, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        LtrContent {
                            Text(
                                text = media.platform,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (media.durationMs > 0L) {
                        LtrContent {
                            Text(
                                text = FormatUtils.formatDuration(media.durationMs),
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (media.uploader.isNotBlank()) {
                        Text(
                            text = media.uploader,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (media.qualities.isNotEmpty()) {
                Text("الجودات والصيغ المتاحة:", style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    media.qualities.forEach { q ->
                        val selected = selectedFormatId == q.formatId
                        Surface(
                            onClick = { onSelectFormat(q.formatId) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = if (q.isEditorReady) Icons.Rounded.AutoAwesome else Icons.Rounded.VideoFile,
                                        contentDescription = null,
                                        tint = if (q.isEditorReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    LtrContent {
                                        Text(
                                            text = q.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                                if (q.fileSizeBytes > 0L) {
                                    LtrContent {
                                        Text(
                                            text = FormatUtils.formatBytes(q.fileSizeBytes),
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Text("تحميل مقطع زمني محدد (اختياري بالثواني):", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = clipStart,
                    onValueChange = { onClipRangeChange(it.filter(Char::isDigit), clipEnd) },
                    label = { Text("البداية (ث)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = clipEnd,
                    onValueChange = { onClipRangeChange(clipStart, it.filter(Char::isDigit)) },
                    label = { Text("النهاية (ث)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onStartDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("downloader_start_inspected_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("بدء التنزيل بالإعدادات المختارة")
            }

            if (media.description.isNotBlank() || media.extractedLinks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الوصف والروابط المستخرجة", style = MaterialTheme.typography.titleSmall)
                        if (media.description.isNotBlank()) {
                            AssistChip(
                                onClick = { showFullDesc = !showFullDesc },
                                label = { Text(if (showFullDesc) "إخفاء الوصف" else "عرض الوصف") }
                            )
                        }
                    }
                    if (showFullDesc) {
                        Text(
                            text = media.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (media.extractedLinks.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            media.extractedLinks.take(8).forEach { link ->
                                AssistChip(
                                    onClick = { onClickDescriptionLink(link) },
                                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    label = {
                                        LtrContent {
                                            Text(link.removePrefix("https://").removePrefix("http://").take(26))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (media.chapters.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("فصول الفيديو (${media.chapters.size})", style = MaterialTheme.typography.titleSmall)
                        FilledTonalButton(onClick = onSplitAllChapters) {
                            Text("تقسيم كل الفصول")
                        }
                    }
                    media.chapters.take(12).forEach { ch ->
                        Surface(
                            onClick = { onDownloadChapter(ch) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${ch.index}. ${ch.title}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LtrContent {
                                    Text(
                                        text = "${ch.startSec.toInt()}s - ${ch.endSec.toInt()}s",
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (media.subtitles.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الترجمات المتاحة (${media.subtitles.size})", style = MaterialTheme.typography.titleSmall)
                        OutlinedButton(onClick = onDownloadSubsBatch) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تنزيل كـ SRT")
                        }
                    }
                    FilterChip(
                        selected = downloadAllSubtitles,
                        onClick = { onToggleAllSubs(!downloadAllSubtitles) },
                        label = { Text("تحديد جميع لغات الترجمة دفعة واحدة") }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        media.subtitles.take(15).forEach { sub ->
                            FilterChip(
                                selected = downloadAllSubtitles || (sub.langCode in selectedSubtitleLangs),
                                onClick = { onToggleSubLang(sub.langCode) },
                                label = { LtrContent { Text(sub.langCode) } }
                            )
                        }
                    }
                }
            }

            if (media.playlistEntries.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "عناصر قائمة التشغيل (${media.playlistEntries.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Button(onClick = onDownloadPlaylist, modifier = Modifier.fillMaxWidth()) {
                        Text("تنزيل القائمة كاملة بالترقيم الذكي (01 - Title)")
                    }
                }
            }
        }
    }
}
