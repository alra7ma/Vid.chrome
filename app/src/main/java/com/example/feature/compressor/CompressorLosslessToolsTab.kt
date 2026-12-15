package com.example.feature.compressor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.LosslessContainerFormat

@Composable
internal fun LosslessAndQueueTabContent(
    state: SmartCompressorUiState,
    workInfos: List<WorkInfo>,
    viewModel: SmartCompressorViewModel,
    onPickAudio: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("أدوات Lossless بدون إعادة ترميز (MediaMuxer)", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LosslessContainerFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = state.containerFormat == fmt,
                            onClick = { viewModel.setContainerFormat(fmt) },
                            label = { LtrContent { Text(fmt.ext.uppercase()) } }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = viewModel::runContainerRemux,
                    enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تحويل الحاوية (${state.containerFormat.labelAr})")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPickAudio, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Audiotrack, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.replacementAudioUri.isBlank()) "صوت بديل" else "الصوت جاهز ✓")
                    }
                    FilledTonalButton(
                        onClick = viewModel::runAudioReplacementLossless,
                        enabled = state.selectedVideoUris.isNotEmpty() && state.replacementAudioUri.isNotBlank() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("دمج بدون ترميز") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 90, 180, 270).forEach { deg ->
                        FilterChip(
                            selected = state.rotationDegrees == deg,
                            onClick = { viewModel.setRotationDegrees(deg) },
                            label = { LtrContent { Text("${deg}°") } }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = viewModel::runFixRotationLossless,
                    enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.RotateRight, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تعديل التدوير فوراً بدون ترميز (${state.rotationDegrees}°)")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runOptimizeFastStart(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("fast_start_button")
                    ) {
                        Icon(Icons.Rounded.Bolt, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("MP4 Fast-Start (moov)")
                    }
                    OutlinedButton(
                        onClick = { viewModel.runOptimizeFastStart(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("دفعة بالخلفية") }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("مهام الخلفية المستمرة (WorkManager)", style = MaterialTheme.typography.titleSmall)
                    if (workInfos.any { !it.state.isFinished }) {
                        OutlinedButton(onClick = viewModel::cancelAllBackgroundJobs) { Text("إلغاء الكل") }
                    }
                }

                if (workInfos.isEmpty()) {
                    Text("لا توجد مهام مجدولة حالياً في WorkManager.", style = MaterialTheme.typography.bodySmall)
                } else {
                    workInfos.take(6).forEach { wi ->
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    wi.outputData.getString("out_note").orEmpty().ifBlank { "مهمة دفعة #${wi.id.toString().take(6)}" },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                LtrContent {
                                    Text(wi.state.name, style = MonoMetricStyle)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
