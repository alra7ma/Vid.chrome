package com.example.feature.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.player.SubtitleParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitlesAndTranscriptSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onPickPrimarySub: () -> Unit,
    onPickSecondarySub: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onSearchChange: (String) -> Unit,
    onJumpToTime: (Long) -> Unit
) {
    val activeCue = remember(state.primarySubtitles, state.positionMs, state.subtitleOffsetMs) {
        SubtitleParser.findActiveCue(state.primarySubtitles, state.positionMs, state.subtitleOffsetMs)
    }
    val filteredCues = remember(state.primarySubtitles, state.transcriptSearchQuery) {
        SubtitleParser.searchCues(state.primarySubtitles, state.transcriptSearchQuery)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("الترجمة المزدوجة والنص التفاعلي", style = MaterialTheme.typography.titleLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPickPrimarySub, modifier = Modifier.weight(1f)) { Text("ترجمة 1 (${state.primarySubtitles.size})") }
                OutlinedButton(onClick = onPickSecondarySub, modifier = Modifier.weight(1f)) { Text("ترجمة 2 (${state.secondarySubtitles.size})") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("تزامن الترجمة:", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onAdjustOffset(-500L) }) { LtrContent { Text("-0.5s") } }
                    LtrContent { Text("${state.subtitleOffsetMs / 1000.0}s", style = MonoMetricStyle) }
                    OutlinedButton(onClick = { onAdjustOffset(500L) }) { LtrContent { Text("+0.5s") } }
                }
            }
            OutlinedTextField(
                value = state.transcriptSearchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text("ابحث داخل نص الترجمة...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (filteredCues.isEmpty()) {
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "حمّل ملف ترجمة (.srt أو .vtt) لتظهر الجمل هنا، مع تظليل الجملة المنطوقة والقفز إليها بالضغط.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filteredCues, key = { it.index }) { cue ->
                        val isActive = activeCue?.index == cue.index
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onJumpToTime(cue.startMs) },
                            colors = CardDefaults.cardColors(containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                LtrContent { Text(FormatUtils.formatDuration(cue.startMs), style = MonoMetricStyle, color = MaterialTheme.colorScheme.secondary) }
                                Text(cue.text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistAndSleepSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onToggleBackgroundPlayback: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("التشغيل بالخلفية، مؤقت النوم والقائمة", style = MaterialTheme.typography.titleLarge)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("التشغيل بالخلفية (MediaSessionService)", style = MaterialTheme.typography.titleSmall)
                    Text("استمرار الصوت عند إغلاق الشاشة مع تحكم من شريط الإشعارات", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.backgroundPlaybackEnabled, onCheckedChange = { onToggleBackgroundPlayback() })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "إيقاف", 15 to "15 د", 30 to "30 د", 45 to "45 د", 60 to "60 د").forEach { (min, lbl) ->
                    FilterChip(
                        selected = (min == 0 && state.sleepTimerRemainingSec == 0) || (min > 0 && state.sleepTimerRemainingSec in ((min - 1) * 60 + 1)..(min * 60)),
                        onClick = { onSetSleepMinutes(min) },
                        label = { Text(lbl) }
                    )
                }
            }
            if (state.sleepTimerRemainingSec > 0) {
                LtrContent {
                    Text("المتبقي لإيقاف التشغيل: ${FormatUtils.formatDuration(state.sleepTimerRemainingSec * 1000L)}", style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
                }
            }
            HorizontalDivider()
            Text("القائمة الحالية (${state.playlist.size} فيديو):", style = MaterialTheme.typography.titleSmall)
            LazyColumn(modifier = Modifier.fillMaxWidth().height(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(state.playlist, key = { idx, v -> "${idx}_${v.uriString}" }) { index, video ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onSelectIndex(index) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (index == state.currentIndex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(video.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            LtrContent { Text(FormatUtils.formatDuration(video.durationMs), style = MonoMetricStyle) }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyAndAbSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onToggleStudyMode: () -> Unit,
    onSetA: () -> Unit,
    onSetB: () -> Unit,
    onClearAb: () -> Unit,
    onSaveAbBookmark: (String) -> Unit,
    onJumpToAb: (AbLoopBookmarkEntity) -> Unit,
    onExportAllReviewClips: () -> Unit
) {
    var note by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("وضع المذاكرة، تكرار A-B، ومقاطع المراجعة", style = MaterialTheme.typography.titleLarge)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل وضع المذاكرة (Study Mode)", style = MaterialTheme.typography.titleSmall)
                    Text("يضبط السرعة على 0.8x ويبرز أدوات التكرار والعلامات", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.studyModeEnabled, onCheckedChange = { onToggleStudyMode() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSetA, modifier = Modifier.weight(1f)) {
                    Text(if (state.abLoopStartMs != null) "A: ${FormatUtils.formatDuration(state.abLoopStartMs)}" else "تحديد A")
                }
                OutlinedButton(onClick = onSetB, modifier = Modifier.weight(1f)) {
                    Text(if (state.abLoopEndMs != null) "B: ${FormatUtils.formatDuration(state.abLoopEndMs)}" else "تحديد B")
                }
                TextButton(onClick = onClearAb) { Text("مسح") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("اسم المقطع للمراجعة") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { onSaveAbBookmark(note); note = "" }) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("حفظ")
                }
            }
            if (state.savedAbBookmarks.isNotEmpty()) {
                Button(onClick = onExportAllReviewClips, enabled = !state.isExportingClip, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.MovieCreation, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("تصدير جميع المقاطع المحفوظة للمراجعة (${state.savedAbBookmarks.size})")
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().height(180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.savedAbBookmarks, key = { it.id }) { seg ->
                        Card(modifier = Modifier.fillMaxWidth().clickable { onJumpToAb(seg) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(seg.label, style = MaterialTheme.typography.titleSmall)
                                LtrContent { Text("${FormatUtils.formatDuration(seg.startMs)} → ${FormatUtils.formatDuration(seg.endMs)}", style = MonoMetricStyle, color = MaterialTheme.colorScheme.secondary) }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
