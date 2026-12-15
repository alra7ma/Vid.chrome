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
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioMetadataTags
import com.example.data.model.AudioSampleRateOption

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
