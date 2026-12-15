package com.example.feature.downloader

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ui.SectionHeader
import com.example.core.ui.LtrContent
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.model.VideoChapterItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloaderMainTab(
    state: DownloaderUiState,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onImportTxt: () -> Unit,
    onOpenSniffer: () -> Unit,
    onInspect: () -> Unit,
    onPickHistory: (ClipboardLinkEntity) -> Unit,
    onClearHistory: () -> Unit,
    onEnqueueBatch: () -> Unit,
    onClearBatch: () -> Unit,
    onSelectMode: (DownloadMode) -> Unit,
    onSelectFormat: (String) -> Unit,
    onSelectAudioFormat: (AudioTargetFormat) -> Unit,
    onClipRangeChange: (String, String) -> Unit,
    onToggleAllSubs: (Boolean) -> Unit,
    onToggleSubLang: (String) -> Unit,
    onDownloadChapter: (VideoChapterItem) -> Unit,
    onSplitAllChapters: () -> Unit,
    onDownloadPlaylist: () -> Unit,
    onDownloadSubsBatch: () -> Unit,
    onDownloadNow: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloader_main_list")
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = onUrlChange,
                        label = { Text("الصق رابط فيديو، قائمة، أو بث مباشر RTSP/HLS") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = onPaste, modifier = Modifier.testTag("downloader_paste_button")) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "لصق من الحافظة")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("downloader_url_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onInspect,
                            enabled = !state.isInspecting && state.urlInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_inspect_button")
                        ) {
                            if (state.isInspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isInspecting) "جاري الفحص..." else "فحص وجلب الجودات")
                        }

                        FilledTonalButton(
                            onClick = onDownloadNow,
                            enabled = state.urlInput.isNotBlank(),
                            modifier = Modifier.testTag("downloader_quick_download_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تحميل")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenSniffer,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_open_sniffer_btn")
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("متصفح الاقتناص")
                        }
                        OutlinedButton(
                            onClick = onImportTxt,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_import_txt_btn")
                        ) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("استيراد .txt")
                        }
                    }
                }
            }
        }

        if (state.batchImportedUrls.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "تم استيراد ${state.batchImportedUrls.size} رابطاً دفعة واحدة",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onEnqueueBatch, modifier = Modifier.weight(1f)) {
                                Text("تحميل الكل بترقيم تلقائي")
                            }
                            OutlinedButton(onClick = onClearBatch) {
                                Text("مسح")
                            }
                        }
                    }
                }
            }
        }

        if (state.clipboardLinks.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "سجل الروابط المنسوخة والمستقبلة",
                    actionLabel = "مسح",
                    onActionClick = onClearHistory
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.clipboardLinks.take(12), key = { it.id }) { clip ->
                        AssistChip(
                            onClick = { onPickHistory(clip) },
                            leadingIcon = {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                LtrContent {
                                    Text(
                                        text = clip.titleHint.ifBlank { clip.url }.take(28),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "وضع التنزيل الذكي",
                subtitle = if (state.settings.dlEditorReadyMode) "مُفعّل افتراضياً: جاهز للمونتاج H.264 + AAC MP4" else "الجودة القصوى"
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.selectedMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.shortAr) },
                        modifier = Modifier.testTag("dl_mode_${mode.name}")
                    )
                }
            }
            if (state.selectedMode == DownloadMode.AUDIO_ONLY) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioTargetFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = state.selectedAudioFormat == fmt,
                            onClick = { onSelectAudioFormat(fmt) },
                            leadingIcon = { Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { LtrContent { Text(fmt.ext.uppercase()) } }
                        )
                    }
                }
            }
        }

        state.inspectedMedia?.let { media ->
            item {
                InspectedMediaCard(
                    media = media,
                    selectedFormatId = state.selectedFormatId,
                    onSelectFormat = onSelectFormat,
                    clipStart = state.clipStartInput,
                    clipEnd = state.clipEndInput,
                    onClipRangeChange = onClipRangeChange,
                    downloadAllSubtitles = state.downloadAllSubtitles,
                    selectedSubtitleLangs = state.selectedSubtitleLangs,
                    onToggleAllSubs = onToggleAllSubs,
                    onToggleSubLang = onToggleSubLang,
                    onClickDescriptionLink = onUrlChange,
                    onDownloadChapter = onDownloadChapter,
                    onSplitAllChapters = onSplitAllChapters,
                    onDownloadPlaylist = onDownloadPlaylist,
                    onDownloadSubsBatch = onDownloadSubsBatch,
                    onStartDownload = onDownloadNow
                )
            }
        }
    }
}
