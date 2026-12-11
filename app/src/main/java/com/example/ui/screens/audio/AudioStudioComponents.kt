package com.example.ui.screens.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.audio.AcousticSpacePreset
import com.example.data.audio.AudioAnalysisSummary
import com.example.data.audio.AudioBitrateOption
import com.example.data.audio.AudioExportFormat
import com.example.data.audio.AudioMetadataTags
import com.example.data.audio.AudioSampleRateOption
import com.example.data.audio.DspChainConfig
import com.example.data.audio.HumNotchMode
import com.example.data.audio.LoudnessTargetPreset
import com.example.data.audio.MonoFixMode
import com.example.data.audio.StereoProcessMode
import com.example.ui.theme.MonoMetricStyle
import java.util.Locale
import kotlin.math.roundToInt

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

            // Real-time 32-Band FFT Spectrum Visualizer
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0A0F1A),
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
                            color = Color(0xFF94A3B8)
                        )
                        LtrContent {
                            Text(
                                text = String.format(Locale.US, "%.1f dBFS", liveDbfs),
                                style = MonoMetricStyle,
                                color = if (liveDbfs > -1.0f) Color(0xFFFF5252) else Color(0xFF00E5A3)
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

                    // Waveform energy envelope chart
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
                                val c = if (frac <= progressFrac) Color(0xFF00E5A3) else Color(0xFF334155)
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

            // Seek Slider & Timecodes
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

            // Clipping Detector Alert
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtractConvertAndTagsSection(
    hasAudio: Boolean,
    durationMs: Long,
    exportFormat: AudioExportFormat,
    bitrateOption: AudioBitrateOption,
    sampleRateOption: AudioSampleRateOption,
    metadataTags: AudioMetadataTags,
    ringtoneStartMs: Long,
    onSelectFormat: (AudioExportFormat) -> Unit,
    onSelectBitrate: (AudioBitrateOption) -> Unit,
    onSelectSampleRate: (AudioSampleRateOption) -> Unit,
    onUpdateTags: ((AudioMetadataTags) -> AudioMetadataTags) -> Unit,
    onPickCoverArt: () -> Unit,
    onRingtoneStartChange: (Long) -> Unit,
    onExportAudio: () -> Unit,
    onExportRingtone30s: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("صيغة التصدير والتحويل (Export Format)", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudioExportFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = exportFormat == fmt,
                            onClick = { onSelectFormat(fmt) },
                            label = { Text(fmt.labelAr) }
                        )
                    }
                }

                Text("معدل البت (Bitrate)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioBitrateOption.entries.forEach { opt ->
                        FilterChip(
                            selected = bitrateOption == opt,
                            onClick = { onSelectBitrate(opt) },
                            label = { LtrContent { Text(opt.labelAr) } }
                        )
                    }
                }

                Text("تردد العينات (Sample Rate)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioSampleRateOption.entries.forEach { opt ->
                        FilterChip(
                            selected = sampleRateOption == opt,
                            onClick = { onSelectSampleRate(opt) },
                            label = { LtrContent { Text(opt.labelAr) } }
                        )
                    }
                }
            }
        }

        // ID3 Tags & Cover Art
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("وسوم ID3 وغلاف الألبوم", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = onPickCoverArt) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (metadataTags.coverArtUri.isBlank()) "اختر غلافاً" else "تم اختيار غلاف")
                    }
                }
                OutlinedTextField(
                    value = metadataTags.title,
                    onValueChange = { v -> onUpdateTags { it.copy(title = v) } },
                    label = { Text("عنوان المقطع (Title)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = metadataTags.artist,
                        onValueChange = { v -> onUpdateTags { it.copy(artist = v) } },
                        label = { Text("الفنان / المقدم") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = metadataTags.album,
                        onValueChange = { v -> onUpdateTags { it.copy(album = v) } },
                        label = { Text("الألبوم / البودكاست") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = metadataTags.genre,
                        onValueChange = { v -> onUpdateTags { it.copy(genre = v) } },
                        label = { Text("التصنيف (Genre)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = metadataTags.year,
                        onValueChange = { v -> onUpdateTags { it.copy(year = v) } },
                        label = { Text("السنة") },
                        singleLine = true,
                        modifier = Modifier.width(100.dp)
                    )
                }
            }
        }

        // Export & Ringtone Clip 30s
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("قص نغمة رنين (Ringtone Clip 30s)", style = MaterialTheme.typography.titleMedium)
                if (hasAudio && durationMs > 0L) {
                    Text(
                        text = "بداية النغمة: ${FormatUtils.formatDuration(ringtoneStartMs)} (المدة 30ث كحد أقصى)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = ringtoneStartMs.toFloat().coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = { onRingtoneStartChange(it.toLong()) },
                        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onExportAudio,
                        enabled = hasAudio,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_export_main_btn")
                    ) {
                        Text("تصدير ${exportFormat.ext.uppercase()}")
                    }
                    FilledTonalButton(
                        onClick = onExportRingtone30s,
                        enabled = hasAudio,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_export_ringtone_btn")
                    ) {
                        Text("حفظ كنغمة 30ث")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CleanAndMasteringDspSection(
    hasAudio: Boolean,
    dspConfig: DspChainConfig,
    onUpdateDsp: ((DspChainConfig) -> DspChainConfig) -> Unit,
    onPodcastPreset: () -> Unit,
    onResetDsp: () -> Unit,
    onApplyDsp: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1-Tap Podcast Mastering + Apply Actions
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "سلسلة الماسترينج الاحترافية",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    "ضغطة واحدة للبودكاست: عزل 50/60Hz، تقليل الضوضاء الطيفي، De-Esser، معادل صوتي، Compressor، Limiter و-16 LUFS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onPodcastPreset,
                        enabled = hasAudio,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("audio_podcast_master_btn")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ماستر بودكاست 1-Tap")
                    }
                    FilledTonalButton(onClick = onResetDsp, enabled = hasAudio) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "إعادة ضبط", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Restoration & Cleanup
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تنظيف الصوت والترميم (STFT + IIR DSP)", style = MaterialTheme.typography.titleMedium)

                DspSliderRow("عزل الضوضاء الطيفي (FFT)", "${(dspConfig.spectralNoiseStrength * 100).roundToInt()}%", dspConfig.spectralNoiseStrength, 0f..1f) { v ->
                    onUpdateDsp { it.copy(spectralNoiseStrength = v) }
                }
                DspSliderRow("تقليل الصفير De-Esser (5-8kHz)", "${(dspConfig.deEsserStrength * 100).roundToInt()}%", dspConfig.deEsserStrength, 0f..1f) { v ->
                    onUpdateDsp { it.copy(deEsserStrength = v) }
                }
                DspSliderRow("إزالة الطقطقة De-Click / De-Pop", "${(dspConfig.deClickStrength * 100).roundToInt()}%", dspConfig.deClickStrength, 0f..1f) { v ->
                    onUpdateDsp { it.copy(deClickStrength = v) }
                }

                Text("مرشح طنين الكهرباء (IIR Notch)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HumNotchMode.entries.forEach { mode ->
                        FilterChip(
                            selected = dspConfig.humNotchMode == mode,
                            onClick = { onUpdateDsp { it.copy(humNotchMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("حذف الصمت التلقائي (Jump-Cut PCM)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = dspConfig.removeSilenceEnabled,
                        onCheckedChange = { c -> onUpdateDsp { it.copy(removeSilenceEnabled = c) } }
                    )
                }
                if (dspConfig.removeSilenceEnabled) {
                    DspSliderRow("عتبة الصمت", "${dspConfig.silenceThresholdDb.roundToInt()} dB", dspConfig.silenceThresholdDb, -55f..-20f) { v ->
                        onUpdateDsp { it.copy(silenceThresholdDb = v) }
                    }
                }
            }
        }

        // Stereo, Speed (WSOLA) & Pitch
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الستيريو، السرعة WSOLA وطبقة الصوت", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StereoProcessMode.entries.forEach { mode ->
                        FilterChip(
                            selected = dspConfig.stereoMode == mode,
                            onClick = { onUpdateDsp { it.copy(stereoMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MonoFixMode.entries.forEach { mode ->
                        FilterChip(
                            selected = dspConfig.monoFixMode == mode,
                            onClick = { onUpdateDsp { it.copy(monoFixMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }
                DspSliderRow(
                    "السرعة (WSOLA ثبات النبرة)",
                    String.format(Locale.US, "%.2fx", dspConfig.speedRatio),
                    dspConfig.speedRatio,
                    0.5f..2.0f
                ) { v -> onUpdateDsp { it.copy(speedRatio = v) } }
                DspSliderRow(
                    "طبقة الصوت (Pitch Shift)",
                    String.format(Locale.US, "%+.0f st", dspConfig.pitchSemitones),
                    dspConfig.pitchSemitones,
                    -12f..12f
                ) { v -> onUpdateDsp { it.copy(pitchSemitones = v.roundToInt().toFloat()) } }
            }
        }

        // 5-Band EQ, Spaces, 8D, Limiter & LUFS
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("المعادل 5 نطاقات (Biquad EQ)", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = dspConfig.eqConfig.enabled,
                        onCheckedChange = { e -> onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(enabled = e)) } }
                    )
                }
                if (dspConfig.eqConfig.enabled) {
                    val eq = dspConfig.eqConfig
                    DspSliderRow("60 Hz (Bass)", "${eq.band60HzDb.roundToInt()} dB", eq.band60HzDb, -12f..12f) { v ->
                        onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(band60HzDb = v)) }
                    }
                    DspSliderRow("230 Hz (Warmth)", "${eq.band230HzDb.roundToInt()} dB", eq.band230HzDb, -12f..12f) { v ->
                        onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(band230HzDb = v)) }
                    }
                    DspSliderRow("910 Hz (Mid)", "${eq.band910HzDb.roundToInt()} dB", eq.band910HzDb, -12f..12f) { v ->
                        onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(band910HzDb = v)) }
                    }
                    DspSliderRow("3.6 kHz (Presence)", "${eq.band3600HzDb.roundToInt()} dB", eq.band3600HzDb, -12f..12f) { v ->
                        onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(band3600HzDb = v)) }
                    }
                    DspSliderRow("12 kHz (Air)", "${eq.band12000HzDb.roundToInt()} dB", eq.band12000HzDb, -12f..12f) { v ->
                        onUpdateDsp { it.copy(eqConfig = it.eqConfig.copy(band12000HzDb = v)) }
                    }
                }

                Text("الفضاء الصوتي والصدى", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AcousticSpacePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = dspConfig.acousticPreset == preset,
                            onClick = { onUpdateDsp { it.copy(acousticPreset = preset) } },
                            label = { Text(preset.labelAr) }
                        )
                    }
                }

                DspSliderRow("تغليظ الصوت (Vocal Doubler)", "${(dspConfig.vocalDoublerAmount * 100).roundToInt()}%", dspConfig.vocalDoublerAmount, 0f..1f) { v ->
                    onUpdateDsp { it.copy(vocalDoublerAmount = v) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("صوت ثلاثي الأبعاد محيطي (8D Spatial)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = dspConfig.spatial8dEnabled,
                        onCheckedChange = { c -> onUpdateDsp { it.copy(spatial8dEnabled = c) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Compressor + Brickwall Limiter", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = dspConfig.compressorEnabled,
                        onCheckedChange = { c -> onUpdateDsp { it.copy(compressorEnabled = c) } }
                    )
                }

                Text("معيار الشدة السمعية (LUFS)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LoudnessTargetPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = dspConfig.loudnessTarget == preset,
                            onClick = { onUpdateDsp { it.copy(loudnessTarget = preset) } },
                            label = { Text(preset.labelAr) }
                        )
                    }
                }

                Button(
                    onClick = onApplyDsp,
                    enabled = hasAudio,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_apply_dsp_btn")
                ) {
                    Text("تطبيق جميع المؤثرات ومعاينة النتيجة")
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
