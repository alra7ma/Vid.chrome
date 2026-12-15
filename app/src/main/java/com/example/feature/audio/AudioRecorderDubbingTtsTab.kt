package com.example.feature.audio

import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.theme.BadgeDangerRed
import com.example.core.theme.HudCameraNightBg
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.RecorderTelemetry
import java.util.Locale

@Composable
fun RecorderDubbingTtsSection(
    hasMicPermission: Boolean,
    telemetry: RecorderTelemetry,
    voiceoverVideoUri: String,
    voiceoverVideoTitle: String,
    voiceoverPlayer: ExoPlayer,
    isDubbingRecording: Boolean,
    muteVideoDuringDubbing: Boolean,
    mixVideoOriginalAudio: Boolean,
    ttsText: String,
    ttsRate: Float,
    ttsPitch: Float,
    onRequestMicPermission: () -> Unit,
    onToggleLiveClean: (Boolean) -> Unit,
    onStartRecording: () -> Unit,
    onTogglePauseRecording: () -> Unit,
    onStopAndLoadRecording: () -> Unit,
    onPickVoiceoverVideo: () -> Unit,
    onDubbingOptionsChange: (Boolean, Boolean) -> Unit,
    onStartDubbing: () -> Unit,
    onStopDubbing: () -> Unit,
    onTtsChange: (String, Float, Float) -> Unit,
    onPreviewTts: () -> Unit,
    onSynthesizeTts: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hasMicPermission) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مطلوب صلاحية الميكروفون للتسجيل والدبلجة", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "امنح إذن الميكروفون لاستخدام مسجل الاستوديو الحي ودبلجة الفيديوهات مع عزل الضوضاء المباشر.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = onRequestMicPermission,
                        modifier = Modifier.testTag("audio_grant_mic_btn")
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("منح صلاحية الميكروفون")
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("مسجل الصوت الاحترافي الحي", style = MaterialTheme.typography.titleMedium)
                    LtrContent {
                        Text(
                            text = "${FormatUtils.formatDuration(telemetry.elapsedMs)}  •  ${String.format(Locale.US, "%.0f dBFS", telemetry.liveDbfs)}",
                            style = MonoMetricStyle,
                            color = if (telemetry.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Surface(shape = RoundedCornerShape(14.dp), color = HudCameraNightBg) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(8.dp)
                    ) {
                        val bands = telemetry.liveSpectrum32
                        val step = size.width / 32f
                        val barW = step * 0.6f
                        for (i in 0 until 32) {
                            val h = (bands.getOrNull(i) ?: 0f).coerceIn(0.06f, 1f) * size.height
                            drawRoundRect(
                                color = if (telemetry.isRecording) BadgeDangerRed else primaryColor,
                                topLeft = Offset(i * step, size.height - h),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(3f, 3f)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("وضع التسجيل النقي الحي (85Hz High-Pass + Gate)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = telemetry.liveCleanEnabled, onCheckedChange = onToggleLiveClean)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (!telemetry.isRecording) {
                        Button(
                            onClick = { if (hasMicPermission) onStartRecording() else onRequestMicPermission() },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("audio_start_rec_btn")
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("بدء التسجيل")
                        }
                    } else {
                        FilledTonalButton(onClick = onTogglePauseRecording, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = if (telemetry.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (telemetry.isPaused) "استئناف" else "إيقاف مؤقت")
                        }
                        Button(
                            onClick = onStopAndLoadRecording,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("حفظ للاستوديو")
                        }
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الدبلجة والتعليق الصوتي المتزامن مع الفيديو", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = onPickVoiceoverVideo, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (voiceoverVideoUri.isBlank()) "اختر فيديو للمزامنة" else voiceoverVideoTitle)
                }
                if (voiceoverVideoUri.isNotBlank()) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = voiceoverPlayer
                                useController = false
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("كتم صوت الفيديو أثناء التسجيل", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = muteVideoDuringDubbing, onCheckedChange = { onDubbingOptionsChange(it, mixVideoOriginalAudio) })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("دمج صوت الفيديو الأصلي بـ Auto-Ducking", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = mixVideoOriginalAudio, onCheckedChange = { onDubbingOptionsChange(muteVideoDuringDubbing, it) })
                    }
                    if (!isDubbingRecording) {
                        Button(
                            onClick = { if (hasMicPermission) onStartDubbing() else onRequestMicPermission() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("تشغيل الفيديو وبدء الدبلجة الحية")
                        }
                    } else {
                        Button(
                            onClick = onStopDubbing,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("إيقاف الدبلجة ومزج المسار")
                        }
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تحويل النص العربي إلى تعليق صوتي (TTS)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = ttsText,
                    onValueChange = { onTtsChange(it, ttsRate, ttsPitch) },
                    label = { Text("اكتب النص العربي أو الإنجليزي هنا") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                DspSliderRow("سرعة القراءة", String.format(Locale.US, "%.2fx", ttsRate), ttsRate, 0.6f..1.8f) {
                    onTtsChange(ttsText, it, ttsPitch)
                }
                DspSliderRow("نبرة الصوت", String.format(Locale.US, "%.2f", ttsPitch), ttsPitch, 0.7f..1.4f) {
                    onTtsChange(ttsText, ttsRate, it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = onPreviewTts, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("استماع فوري")
                    }
                    Button(
                        onClick = onSynthesizeTts,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_tts_synthesize_btn")
                    ) {
                        Text("توليد وتحميل للاستوديو")
                    }
                }
            }
        }
    }
}
