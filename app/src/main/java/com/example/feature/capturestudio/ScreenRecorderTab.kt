package com.example.feature.capturestudio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.VideoCall
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.ui.SectionHeader
import com.example.core.util.FormatUtils
import com.example.data.model.ScreenRecordAudioSource
import com.example.data.model.ScreenRecordResolution
import com.example.data.model.ScreenRecordSessionState
import com.example.data.model.ScreenRecordStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScreenRecorderTab(
    state: CaptureStudioUiState,
    session: ScreenRecordSessionState,
    viewModel: CaptureStudioViewModel,
    onLaunchMediaProjection: () -> Unit,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onOpenTeleprompter: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = "مسجل الشاشة الاحترافي (MediaProjection)",
                        subtitle = "خدمة Foreground مستقرة مع زر تحكم عائم وإرسال مباشر للمحرر"
                    )

                    Text("الدقة:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScreenRecordResolution.entries.forEach { res ->
                            FilterChip(
                                selected = state.screenConfig.resolution == res,
                                onClick = { viewModel.updateScreenResolution(res) },
                                label = { Text(res.label) }
                            )
                        }
                    }

                    Text("معدل الإطارات (FPS):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = state.screenConfig.fps == fps,
                                onClick = { viewModel.updateScreenFps(fps) },
                                label = { LtrContent { Text("$fps FPS") } }
                            )
                        }
                    }

                    Text("مصدر الصوت:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScreenRecordAudioSource.entries.forEach { src ->
                            FilterChip(
                                selected = state.screenConfig.audioSource == src,
                                onClick = { viewModel.updateScreenAudioSource(src) },
                                label = { Text(src.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("إظهار شريط التحكم العائم داخل التطبيق", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.screenConfig.showFloatingHud,
                            onCheckedChange = viewModel::toggleFloatingHud
                        )
                    }

                    when (session.status) {
                        ScreenRecordStatus.RECORDING, ScreenRecordStatus.PAUSED -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LtrContent {
                                    Text(
                                        text = FormatUtils.formatDuration(session.elapsedMs),
                                        style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (session.status == ScreenRecordStatus.PAUSED) {
                                            viewModel.resumeScreenRecording()
                                        } else {
                                            viewModel.pauseScreenRecording()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (session.status == ScreenRecordStatus.PAUSED) "استئناف" else "إيقاف مؤقت")
                                }
                                Button(
                                    onClick = viewModel::stopScreenRecording,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("إنهاء وحفظ")
                                }
                            }
                        }
                        ScreenRecordStatus.SAVING -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("جاري حفظ ملف التسجيل...", style = MaterialTheme.typography.bodySmall)
                        }
                        else -> {
                            Button(
                                onClick = onLaunchMediaProjection,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("start_screen_record_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ScreenShare, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء تسجيل الشاشة الآن")
                            }
                        }
                    }

                    if (session.status == ScreenRecordStatus.ERROR && !session.errorMessage.isNullOrBlank()) {
                        Text(
                            text = session.errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (session.status == ScreenRecordStatus.COMPLETED && session.outputUriString.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("تم حفظ تسجيل الشاشة بنجاح!", style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    FilledTonalButton(
                                        onClick = { onPlayVideo(session.outputUriString, "تسجيل الشاشة") },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("تشغيل")
                                    }
                                    Button(
                                        onClick = { onOpenEditor(session.outputUriString) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إرسال للمحرر")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.clickable(onClick = onOpenTeleprompter)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.VideoCall, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("الانتقال إلى كاميرا المُلَقّن الاحترافية (Teleprompter)", style = MaterialTheme.typography.titleSmall)
                        Text("نصوص عربية مع الإملاء الصوتي، المرآة، التصفيق، الزيبرا، وFocus Peaking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
