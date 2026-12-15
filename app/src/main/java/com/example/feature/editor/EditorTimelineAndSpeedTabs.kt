package com.example.feature.editor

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.EditorClip
import com.example.data.model.SpeedRampPreset
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorTimelineCutTab(
    state: EditorUiState,
    clip: EditorClip?,
    viewModel: EditorViewModel,
    onOpenMiddleCut: () -> Unit,
    onOpenOverlayDialog: () -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton(
            onClick = viewModel::splitSelectedClipAtPlayhead,
            enabled = clip != null,
            modifier = Modifier.testTag("editor_split_button")
        ) {
            Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("تقسيم")
        }
        FilledTonalButton(
            onClick = onOpenMiddleCut,
            enabled = clip != null && clip.sourceSpanMs > 1_000L
        ) {
            Text("قص الجزء الأوسط")
        }
        FilledTonalButton(
            onClick = { viewModel.insertFreezeFrameAtPlayhead(2_000L) },
            enabled = clip != null && !clip.isFreezeFrame && !clip.isCompound
        ) {
            Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("تجميد لقطة 2ث")
        }
        FilledTonalButton(
            onClick = { viewModel.autoCutSelected(useBeat = true) },
            enabled = clip != null && !clip.isCompound
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("قص تلقائي بالإيقاع")
        }
        FilledTonalButton(
            onClick = { viewModel.autoCutSelected(useBeat = false, intervalMs = 2_000L) },
            enabled = clip != null && !clip.isCompound
        ) {
            Text("قص كل 2ث")
        }
        FilledTonalButton(
            onClick = viewModel::copySelectedClipAttributes,
            enabled = clip != null
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("نسخ الخصائص")
        }
        FilledTonalButton(
            onClick = viewModel::pasteAttributesToSelected,
            enabled = clip != null && state.copiedAttributes != null
        ) {
            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("لصق الخصائص")
        }
        FilledTonalButton(onClick = onOpenOverlayDialog, enabled = clip != null) {
            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("+ طبقة مرتبطة V2")
        }
        OutlinedButton(onClick = { viewModel.moveSelectedClip(true) }, enabled = clip != null) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "تقديم")
        }
        OutlinedButton(onClick = { viewModel.moveSelectedClip(false) }, enabled = clip != null) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "تأخير")
        }
        OutlinedButton(onClick = viewModel::deleteSelectedClip, enabled = clip != null) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المقطع", tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(4.dp))
            Text("حذف", color = MaterialTheme.colorScheme.error)
        }
    }

    if (clip != null && !clip.isCompound) {
        ClipTrimRangeCard(clip = clip, onApplyTrim = viewModel::trimSelectedClip)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("شبكة الإيقاع المغناطيسية (Beat Grid)", style = MaterialTheme.typography.titleSmall)
                LtrContent {
                    Text("${state.project.bpm} BPM • Snap ${if (state.beatSnapEnabled) "ON" else "OFF"}", style = MonoMetricStyle)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(90, 120, 140).forEach { bpm ->
                    FilterChip(
                        selected = state.project.bpm == bpm,
                        onClick = { viewModel.setBpm(bpm) },
                        label = { LtrContent { Text("$bpm") } }
                    )
                }
                Switch(checked = state.beatSnapEnabled, onCheckedChange = { viewModel.toggleBeatSnap() })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorSpeedMotionTab(
    clip: EditorClip?,
    viewModel: EditorViewModel,
    onAddAudioClick: () -> Unit
) {
    if (clip == null) return
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("السرعة الثابتة", style = MaterialTheme.typography.titleSmall)
                LtrContent { Text(String.format(Locale.US, "%.2fx", clip.speed), style = MonoMetricStyle) }
            }
            Slider(
                value = clip.speed,
                onValueChange = viewModel::updateSelectedClipSpeed,
                valueRange = 0.25f..8.0f
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.5f, 1.0f, 1.5f, 2.0f, 4.0f).forEach { spd ->
                    FilterChip(
                        selected = abs(clip.speed - spd) < 0.05f,
                        onClick = { viewModel.updateSelectedClipSpeed(spd) },
                        label = { LtrContent { Text("${spd}x") } }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("سلاسة الإطارات للتصوير البطيء (Frame Blending)", style = MaterialTheme.typography.bodySmall)
                Switch(checked = clip.frameBlendingSlowMo, onCheckedChange = { viewModel.toggleFrameBlendingSlowMo() })
            }
        }
    }

    Text("تدرج السرعة المتغير (Speed Ramping)", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SpeedRampPreset.entries.forEach { preset ->
            FilterChip(
                selected = clip.speedRampPreset == preset,
                onClick = { viewModel.setSpeedRampPreset(preset) },
                label = { Text(preset.labelAr) }
            )
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = clip.isReversed,
            onClick = viewModel::toggleReverseSelected,
            leadingIcon = { Icon(Icons.Rounded.Loop, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("عكس الفيديو (Reverse)") }
        )
        FilterChip(
            selected = clip.isBoomerang,
            onClick = viewModel::toggleBoomerangSelected,
            leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("ارتداد Boomerang") }
        )
        FilterChip(
            selected = clip.isMuted,
            onClick = viewModel::toggleMuteSelected,
            leadingIcon = {
                Icon(
                    if (clip.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = { Text(if (clip.isMuted) "صامت" else "الصوت مفعل") }
        )
        FilledTonalButton(onClick = onAddAudioClick) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("دمج طبقة صوت A1")
        }
    }
}

@Composable
private fun ClipTrimRangeCard(
    clip: EditorClip,
    onApplyTrim: (Long, Long) -> Unit
) {
    val maxDur = clip.sourceDurationMs.coerceAtLeast(500L).toFloat()
    var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs) {
        mutableStateOf(clip.trimStartMs.toFloat()..clip.trimEndMs.toFloat())
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("القص الدقيق (Trim In / Out)", style = MaterialTheme.typography.titleSmall)
                LtrContent {
                    Text(
                        "${FormatUtils.formatDuration(range.start.toLong())} - ${FormatUtils.formatDuration(range.endInclusive.toLong())}",
                        style = MonoMetricStyle
                    )
                }
            }
            RangeSlider(
                value = range,
                onValueChange = { range = it },
                valueRange = 0f..maxDur,
                onValueChangeFinished = {
                    onApplyTrim(range.start.toLong(), range.endInclusive.toLong())
                }
            )
        }
    }
}

@Composable
internal fun MiddleCutDialog(
    clip: EditorClip,
    onDismiss: () -> Unit,
    onConfirm: (Long, Long) -> Unit
) {
    val span = clip.sourceSpanMs.toFloat()
    var range by remember { mutableStateOf((span * 0.25f)..(span * 0.65f)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف الجزء الأوسط من المقطع") },
        text = {
            Column {
                Text("اختر المنطقة الوسطى المراد إزالتها وضم الطرفين:")
                Spacer(Modifier.height(8.dp))
                LtrContent {
                    Text(
                        "${FormatUtils.formatDuration(range.start.toLong())} → ${FormatUtils.formatDuration(range.endInclusive.toLong())}",
                        style = MonoMetricStyle
                    )
                }
                RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..span)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(range.start.toLong(), range.endInclusive.toLong()) }) {
                Text("حذف الوسط")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
