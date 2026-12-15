package com.example.feature.audio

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AcousticSpacePreset
import com.example.data.model.DspChainConfig
import com.example.data.model.HumNotchMode
import com.example.data.model.LoudnessTargetPreset
import com.example.data.model.MonoFixMode
import com.example.data.model.StereoProcessMode
import java.util.Locale
import kotlin.math.roundToInt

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
