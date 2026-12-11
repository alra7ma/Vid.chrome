package com.example.ui.screens.audio

import android.view.ViewGroup
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Loop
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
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
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.audio.AudioTrackItem
import com.example.data.audio.AudiogramVisualStyle
import com.example.data.audio.BuiltInSfxType
import com.example.data.audio.ProceduralSoundType
import com.example.data.audio.RecorderTelemetry
import com.example.ui.theme.MonoMetricStyle
import java.util.Locale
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
        // 1. Standalone Cutter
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

        // 2. Multi-Track Joiner with 200ms Auto Crossfade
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

        // 3. Seamless Loop Extender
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

        // 4. Radio Audio Bumper Mixer + Auto-Ducking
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

        // 1. Standalone Studio Voice Recorder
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

                // Live Mic 32-Band FFT & Rolling Waveform
                Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF0A0F1A)) {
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
                                color = if (telemetry.isRecording) Color(0xFFFF5252) else primaryColor,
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

        // 2. Video-Synced Voiceover Dubbing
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

        // 3. Arabic TTS Synthesizer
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
        // 1. Procedural Sound Generator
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

        // 2. 10 Built-In SFX Pads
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

        // 3. Audiogram Pro Generator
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
