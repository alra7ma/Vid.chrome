package com.example.feature.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AudiogramVisualStyle
import com.example.data.model.BuiltInSfxType
import com.example.data.model.ProceduralSoundType
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeneratorsSfxAudiogramSection(
    hasAudio: Boolean,
    proceduralType: ProceduralSoundType,
    proceduralDurationSec: Int,
    proceduralBpm: Int,
    audiogramTitle: String,
    audiogramSubtitle: String,
    audiogramStyle: AudiogramVisualStyle,
    audiogramAccentHex: Long,
    onProceduralConfigChange: (ProceduralSoundType, Int, Int) -> Unit,
    onGenerateProcedural: () -> Unit,
    onTriggerSfx: (BuiltInSfxType, Boolean) -> Unit,
    onAudiogramConfigChange: (String, String, AudiogramVisualStyle, Long) -> Unit,
    onGenerateAudiogram: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مولّد الخلفيات والإيقاعات الإجرائية (Procedural)", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProceduralSoundType.entries.forEach { t ->
                        FilterChip(
                            selected = proceduralType == t,
                            onClick = { onProceduralConfigChange(t, proceduralDurationSec, proceduralBpm) },
                            label = { Text(t.labelAr) }
                        )
                    }
                }
                DspSliderRow("المدة", "${proceduralDurationSec}s", proceduralDurationSec.toFloat(), 5f..90f) {
                    onProceduralConfigChange(proceduralType, it.roundToInt(), proceduralBpm)
                }
                if (proceduralType == ProceduralSoundType.METRONOME || proceduralType == ProceduralSoundType.LOFI_CHORDS_BEAT) {
                    DspSliderRow("سرعة الإيقاع (BPM)", "$proceduralBpm BPM", proceduralBpm.toFloat(), 50f..180f) {
                        onProceduralConfigChange(proceduralType, proceduralDurationSec, it.roundToInt())
                    }
                }
                Button(
                    onClick = onGenerateProcedural,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_generate_procedural_btn")
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("توليد وتحميل للاستوديو")
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مكتبة المؤثرات الصوتية المدمجة (10 SFX Pads)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "اضغط للمعاينة المباشرة أو اضغط (+ طابور) لإدراجه في الدمج.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BuiltInSfxType.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { sfx ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clickable { onTriggerSfx(sfx, false) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = sfx.labelAr,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2
                                    )
                                    IconButton(onClick = { onTriggerSfx(sfx, true) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Add, contentDescription = "إضافة للطابور", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("صانع فيديو Audiogram Pro (MP4 720p)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = audiogramTitle,
                    onValueChange = { onAudiogramConfigChange(it, audiogramSubtitle, audiogramStyle, audiogramAccentHex) },
                    label = { Text("عنوان الحلقة / المقطع") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = audiogramSubtitle,
                    onValueChange = { onAudiogramConfigChange(audiogramTitle, it, audiogramStyle, audiogramAccentHex) },
                    label = { Text("الوصف المختصر") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudiogramVisualStyle.entries.forEach { st ->
                        FilterChip(
                            selected = audiogramStyle == st,
                            onClick = { onAudiogramConfigChange(audiogramTitle, audiogramSubtitle, st, audiogramAccentHex) },
                            label = { Text(st.labelAr) }
                        )
                    }
                }
                val swatches = listOf(0xFF00E5A3L, 0xFF38BDF8L, 0xFFA855F7L, 0xFFF97316L, 0xFFEC4899L)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("لون الطيف:", style = MaterialTheme.typography.labelLarge)
                    swatches.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .then(
                                    if (audiogramAccentHex == c) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                )
                                .clickable { onAudiogramConfigChange(audiogramTitle, audiogramSubtitle, audiogramStyle, c) }
                        )
                    }
                }
                Button(
                    onClick = onGenerateAudiogram,
                    enabled = hasAudio,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_generate_audiogram_btn")
                ) {
                    Text("تصدير فيديو Audiogram MP4")
                }
            }
        }
    }
}
