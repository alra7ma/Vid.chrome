package com.example.ui.screens.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.EditorFontChoice
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorSubtitlesSheet(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onImportSrtClick: () -> Unit,
    onExportSrtClick: () -> Unit,
    onToggleArabicDictation: () -> Unit
) {
    val cues = state.project.subtitleCues
    val cfg = state.project.subtitleConfig
    var cueDraft by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("محرر الترجمات المرئي، الكاريوكي، وSRT", style = MaterialTheme.typography.titleSmall)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onImportSrtClick,
                        modifier = Modifier.testTag("editor_import_srt_button")
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("استيراد SRT/VTT")
                    }
                    OutlinedButton(
                        onClick = onExportSrtClick,
                        enabled = cues.isNotEmpty(),
                        modifier = Modifier.testTag("editor_export_srt_button")
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير SRT")
                    }
                    Button(
                        onClick = onToggleArabicDictation,
                        colors = if (state.isListeningDictation) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else ButtonDefaults.buttonColors(),
                        modifier = Modifier.testTag("editor_arabic_dictation_button")
                    ) {
                        Icon(
                            if (state.isListeningDictation) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = "الإملاء الصوتي بالعربية",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.isListeningDictation) "إيقاف الإملاء" else "إملاء صوتي عربي")
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("حرق الترجمة على الفيديو (Burn-in)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = cfg.burnInEnabled,
                        onCheckedChange = { on -> viewModel.updateSubtitleConfig { it.copy(burnInEnabled = on) } }
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("تمييز الكلمات المتزامن (Karaoke Mode)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = cfg.karaokeEnabled,
                        onCheckedChange = { on -> viewModel.updateSubtitleConfig { it.copy(karaokeEnabled = on) } }
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorFontChoice.entries.forEach { font ->
                        FilterChip(
                            selected = cfg.font == font,
                            onClick = { viewModel.updateSubtitleConfig { it.copy(font = font) } },
                            label = { Text(font.labelAr) }
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = viewModel::autoBreakSubtitleLines, enabled = cues.isNotEmpty()) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تقسيم السطور الطويلة")
                    }
                    OutlinedButton(onClick = viewModel::fixSubtitleOverlaps, enabled = cues.isNotEmpty()) {
                        Text("إصلاح التداخل الزمني")
                    }
                    OutlinedButton(onClick = { viewModel.shiftAllSubtitles(-250L) }, enabled = cues.isNotEmpty()) {
                        LtrContent { Text("-250ms") }
                    }
                    OutlinedButton(onClick = { viewModel.shiftAllSubtitles(250L) }, enabled = cues.isNotEmpty()) {
                        LtrContent { Text("+250ms") }
                    }
                }
            }
        }

        // Manual Cue Creation at Playhead
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = cueDraft,
                onValueChange = { cueDraft = it },
                label = { Text("سطر ترجمة جديد عند المؤشر") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_subtitle_draft_input")
            )
            Button(
                onClick = {
                    viewModel.addSubtitleCue(cueDraft)
                    cueDraft = ""
                },
                enabled = cueDraft.isNotBlank(),
                modifier = Modifier.testTag("editor_add_subtitle_button")
            ) {
                Text("إضافة")
            }
        }

        if (cues.isEmpty()) {
            Text(
                "لا توجد ترجمات حالياً — استورد ملف .srt أو استخدم الإملاء الصوتي أو أضف سطراً يدوياً.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            cues.forEach { cue ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            LtrContent {
                                Text(
                                    "${FormatUtils.formatDuration(cue.startMs)} → ${FormatUtils.formatDuration(cue.endMs)}",
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { viewModel.deleteSubtitleCue(cue.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف السطر")
                            }
                        }
                        OutlinedTextField(
                            value = cue.text,
                            onValueChange = { newText ->
                                viewModel.updateSubtitleCue(cue.copy(text = newText))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
