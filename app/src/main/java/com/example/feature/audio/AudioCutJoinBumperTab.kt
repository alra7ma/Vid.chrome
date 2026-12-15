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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.AudioTrackItem
import com.example.data.model.BuiltInSfxType
import com.example.data.model.ProceduralSoundType
import kotlin.math.roundToInt

@Composable
fun CutJoinAndBumperSection(
    hasAudio: Boolean,
    durationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    joinQueue: List<AudioTrackItem>,
    autoCrossfadeMs: Int,
    loopTargetSec: Int,
    bumperSfx: BuiltInSfxType,
    bumperBg: ProceduralSoundType,
    bumperDuckDb: Float,
    onTrimChange: (Long, Long) -> Unit,
    onApplyTrim: () -> Unit,
    onAddCurrentToQueue: () -> Unit,
    onPickFileForQueue: () -> Unit,
    onRemoveFromQueue: (String) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onJoinQueue: () -> Unit,
    onLoopSecChange: (Int) -> Unit,
    onExtendLoop: () -> Unit,
    onUpdateBumper: (BuiltInSfxType, ProceduralSoundType, Float) -> Unit,
    onBuildBumperMix: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("قص المقطع الصوتي النشط (Audio Cutter)", style = MaterialTheme.typography.titleMedium)
                if (hasAudio && durationMs > 200L) {
                    val endVal = trimEndMs.coerceIn(trimStartMs + 100L, durationMs)
                    RangeSlider(
                        value = trimStartMs.toFloat()..endVal.toFloat(),
                        onValueChange = { r -> onTrimChange(r.start.toLong(), r.endInclusive.toLong()) },
                        valueRange = 0f..durationMs.toFloat()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        LtrContent { Text("من: ${FormatUtils.formatDuration(trimStartMs)}", style = MonoMetricStyle) }
                        LtrContent { Text("إلى: ${FormatUtils.formatDuration(endVal)}", style = MonoMetricStyle) }
                    }
                    FilledTonalButton(
                        onClick = onApplyTrim,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("اعتماد القص على المسار النشط")
                    }
                } else {
                    Text("حمّل ملفاً صوتياً أو سجّل مقطعاً لتفعيل أداة القص.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("دامج المقاطع مع تداخل صوتي ناعم (Auto Crossfade)", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = onAddCurrentToQueue,
                        enabled = hasAudio,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إضافة النشط")
                    }
                    OutlinedButton(onClick = onPickFileForQueue, modifier = Modifier.weight(1f)) {
                        Text("إضافة ملف آخر")
                    }
                }

                if (joinQueue.isEmpty()) {
                    Text(
                        "طابور الدمج فارغ — أضف مسارين أو أكثر أو أدرج مؤثراً صوتياً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    joinQueue.forEachIndexed { idx, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${idx + 1}. ${item.title}", modifier = Modifier.weight(1f), maxLines = 1)
                                LtrContent {
                                    Text(
                                        FormatUtils.formatDuration(item.durationMs),
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { onRemoveFromQueue(item.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف")
                                }
                            }
                        }
                    }
                }

                DspSliderRow(
                    title = "مدة التداخل الناعم (Crossfade)",
                    valueLabelLtr = "${autoCrossfadeMs} ms",
                    value = autoCrossfadeMs.toFloat(),
                    range = 0f..1500f
                ) { onCrossfadeChange(it.roundToInt()) }

                Button(
                    onClick = onJoinQueue,
                    enabled = joinQueue.size >= 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_join_crossfade_btn")
                ) {
                    Text("دمج ${joinQueue.size} مسارات بتداخل ${autoCrossfadeMs}ms")
                }
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تمديد الحلقة الصوتية بسلاسة (Seamless Loop)", style = MaterialTheme.typography.titleMedium)
                DspSliderRow(
                    title = "المدة المستهدفة للحلقة",
                    valueLabelLtr = "${loopTargetSec} s",
                    value = loopTargetSec.toFloat(),
                    range = 15f..240f
                ) { onLoopSecChange(it.roundToInt()) }
                FilledTonalButton(
                    onClick = onExtendLoop,
                    enabled = hasAudio,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Loop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تمديد المقطع النشط كحلقة متصلة")
                }
            }
        }

        RadioBumperCard(
            hasAudio = hasAudio,
            bumperSfx = bumperSfx,
            bumperBg = bumperBg,
            bumperDuckDb = bumperDuckDb,
            onUpdateBumper = onUpdateBumper,
            onBuildBumperMix = onBuildBumperMix
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadioBumperCard(
    hasAudio: Boolean,
    bumperSfx: BuiltInSfxType,
    bumperBg: ProceduralSoundType,
    bumperDuckDb: Float,
    onUpdateBumper: (BuiltInSfxType, ProceduralSoundType, Float) -> Unit,
    onBuildBumperMix: () -> Unit
) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("صانع الفواصل الإذاعية (Radio Bumper + Auto-Ducking)", style = MaterialTheme.typography.titleMedium)
            Text(
                "يدمج مؤثراً افتتاحياً + صوتك أو القارئ الآلي + موسيقى خلفية تنخفض تلقائياً أثناء الكلام.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("مؤثر البداية:", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(BuiltInSfxType.WHOOSH, BuiltInSfxType.IMPACT, BuiltInSfxType.RISER, BuiltInSfxType.BELL_DING).forEach { sfx ->
                    FilterChip(
                        selected = bumperSfx == sfx,
                        onClick = { onUpdateBumper(sfx, bumperBg, bumperDuckDb) },
                        label = { Text(sfx.labelAr) }
                    )
                }
            }
            Text("الخلفية الصوتية:", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ProceduralSoundType.LOFI_CHORDS_BEAT, ProceduralSoundType.RAIN_AMBIENCE, ProceduralSoundType.BROWN_NOISE).forEach { bg ->
                    FilterChip(
                        selected = bumperBg == bg,
                        onClick = { onUpdateBumper(bumperSfx, bg, bumperDuckDb) },
                        label = { Text(bg.labelAr) }
                    )
                }
            }
            DspSliderRow(
                title = "مقدار خفض الموسيقى أثناء الكلام (Auto-Ducking)",
                valueLabelLtr = "${bumperDuckDb.roundToInt()} dB",
                value = bumperDuckDb,
                range = -26f..-4f
            ) { onUpdateBumper(bumperSfx, bumperBg, it) }

            Button(
                onClick = onBuildBumperMix,
                enabled = hasAudio,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("مزج الفاصل الإذاعي بالـ Ducking التلقائي")
            }
        }
    }
}
