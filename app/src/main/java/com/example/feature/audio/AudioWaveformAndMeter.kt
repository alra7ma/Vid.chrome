package com.example.feature.audio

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.AudioWaveformInactiveBar
import com.example.core.theme.BadgeDangerRed
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.DarkOnSurfaceVariant
import com.example.core.theme.HudCameraNightBg
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.AudioAnalysisSummary
import java.util.Locale

@Composable
fun SpectrumAndTransportCard(
    sourceLabel: String,
    hasAudio: Boolean,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    liveDbfs: Float,
    spectrum32: List<Float>,
    analysis: AudioAnalysisSummary?,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1
                    )
                    if (analysis != null) {
                        LtrContent {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.1f LUFS  •  Peak %.1f dBFS  •  %d Hz  •  %dch",
                                    analysis.integratedLufs,
                                    analysis.peakDbfs,
                                    analysis.sampleRate,
                                    analysis.channels
                                ),
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onTogglePlay,
                    enabled = hasAudio,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (hasAudio) primaryColor else trackBg)
                        .testTag("audio_play_pause_btn")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                        tint = if (hasAudio) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = HudCameraNightBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "محلل الطيف الترددي الحي (32-Band FFT)",
                            style = MaterialTheme.typography.labelSmall,
                            color = DarkOnSurfaceVariant
                        )
                        LtrContent {
                            Text(
                                text = String.format(Locale.US, "%.1f dBFS", liveDbfs),
                                style = MonoMetricStyle,
                                color = if (liveDbfs > -1.0f) BadgeDangerRed else BadgeSuccessMint
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                    ) {
                        val count = 32
                        val step = size.width / count
                        val barW = step * 0.64f
                        for (i in 0 until count) {
                            val v = (spectrum32.getOrNull(i) ?: 0f).coerceIn(0.04f, 1f)
                            val bh = v * size.height
                            val x = i * step + (step - barW) * 0.5f
                            val barColor = Brush.verticalGradient(
                                listOf(tertiaryColor, primaryColor, secondaryColor)
                            )
                            drawRoundRect(
                                brush = barColor,
                                topLeft = Offset(x, size.height - bh),
                                size = Size(barW, bh),
                                cornerRadius = CornerRadius(barW * 0.4f, barW * 0.4f)
                            )
                        }
                    }

                    val waveform = analysis?.waveformEnvelope.orEmpty()
                    if (waveform.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val progressFrac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                        ) {
                            val bars = waveform.size
                            val stepW = size.width / bars
                            val midY = size.height * 0.5f
                            for (i in 0 until bars) {
                                val amp = waveform[i].coerceIn(0.05f, 1f) * (size.height * 0.46f)
                                val frac = i.toFloat() / bars.toFloat()
                                val c = if (frac <= progressFrac) BadgeSuccessMint else AudioWaveformInactiveBar
                                drawLine(
                                    color = c,
                                    start = Offset(i * stepW + stepW * 0.5f, midY - amp),
                                    end = Offset(i * stepW + stepW * 0.5f, midY + amp),
                                    strokeWidth = (stepW * 0.55f).coerceAtLeast(2f)
                                )
                            }
                        }
                    }
                }
            }

            if (hasAudio && durationMs > 0L) {
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..durationMs.toFloat()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LtrContent {
                        Text(FormatUtils.formatDuration(positionMs), style = MonoMetricStyle)
                    }
                    LtrContent {
                        Text(FormatUtils.formatDuration(durationMs), style = MonoMetricStyle)
                    }
                }
            }

            val clip = analysis?.clippingReport
            if (clip != null && clip.hasClipping) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "كاشف التشويه (Clipping Detector)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "تم رصد ${clip.clippedSamplesCount} عينة مشبعة عند 0dBFS — يُنصح بتفعيل Limiter وتطبيع LUFS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DspSliderRow(
    title: String,
    valueLabelLtr: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            LtrContent {
                Text(valueLabelLtr, style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
            }
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}
