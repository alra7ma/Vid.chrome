package com.example.feature.compressor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.model.CompressionResolutionPreset
import com.example.data.model.EditorAspectRatio
import com.example.data.model.PlatformCompressionPreset
import com.example.data.model.VideoCompressionCodec
import com.example.data.model.VideoSplitMode
import kotlin.math.roundToInt

@Composable
internal fun SmartCompressTabContent(
    state: SmartCompressorUiState,
    viewModel: SmartCompressorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("قوالب المنصات الجاهزة", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PlatformCompressionPreset.entries) { preset ->
                        FilterChip(
                            selected = state.platformPreset == preset,
                            onClick = { viewModel.applyPlatformPreset(preset) },
                            label = { Text(preset.labelAr) }
                        )
                    }
                }

                Text("الترميز (Codec):", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoCompressionCodec.entries.forEach { codec ->
                        FilterChip(
                            selected = state.codec == codec,
                            onClick = { viewModel.setCodec(codec) },
                            label = { Text(codec.labelAr) }
                        )
                    }
                }

                Text("الدقة القصوى:", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CompressionResolutionPreset.entries) { res ->
                        FilterChip(
                            selected = state.resolutionPreset == res,
                            onClick = { viewModel.setResolutionPreset(res) },
                            label = { LtrContent { Text(res.labelAr) } }
                        )
                    }
                }

                Text("معدل الإطارات (FPS):", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 24, 30, 60).forEach { fps ->
                        FilterChip(
                            selected = state.targetFps == fps,
                            onClick = { viewModel.setTargetFps(fps) },
                            label = { LtrContent { Text("$fps FPS") } }
                        )
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الضغط حسب الحجم المستهدف (Target MB)", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = state.useTargetFileSizeMode,
                        onCheckedChange = viewModel::setUseTargetFileSizeMode,
                        modifier = Modifier.testTag("target_mb_switch")
                    )
                }

                if (state.useTargetFileSizeMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10f, 25f, 100f).forEach { mb ->
                            FilterChip(
                                selected = state.targetFileSizeMb.roundToInt() == mb.toInt(),
                                onClick = { viewModel.setTargetFileSizeMb(mb) },
                                label = { LtrContent { Text("${mb.toInt()} MB") } }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("الحجم المستهدف المخصص:", style = MaterialTheme.typography.bodySmall)
                        LtrContent { Text("${state.targetFileSizeMb.roundToInt()} MB", style = MonoMetricStyle) }
                    }
                    Slider(
                        value = state.targetFileSizeMb,
                        onValueChange = { viewModel.setTargetFileSizeMb(it.roundToInt().toFloat()) },
                        valueRange = 3f..250f
                    )
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("معدل البت (Bitrate):", style = MaterialTheme.typography.bodySmall)
                        LtrContent { Text("${state.manualBitrateKbps} kbps", style = MonoMetricStyle) }
                    }
                    Slider(
                        value = state.manualBitrateKbps.toFloat(),
                        onValueChange = { viewModel.setManualBitrateKbps(it.roundToInt()) },
                        valueRange = 400f..12_000f
                    )
                }

                state.liveEstimate?.let { est ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("المعاينة المتوقعة قبل التنفيذ", style = MaterialTheme.typography.labelLarge)
                            LtrContent {
                                Text(
                                    text = "الحجم المتوقع: ${FormatUtils.formatBytes(est.estimatedSizeBytes)} (${est.compressionRatioPercent}% من الأصل) • ${est.calculatedVideoBitrateBps / 1000} kbps",
                                    style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = viewModel::compressPrimaryNow,
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compress_now_button")
                    ) {
                        Icon(Icons.Rounded.Compress, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ضغط فوري")
                    }
                    FilledTonalButton(
                        onClick = viewModel::enqueueCompressionInBackground,
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("compress_background_button")
                    ) {
                        Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جدولة الدفعة")
                    }
                }
            }
        }
    }
}

@Composable
internal fun BatchAndSplitTabContent(
    state: SmartCompressorUiState,
    viewModel: SmartCompressorViewModel,
    onPickIntro: () -> Unit,
    onPickOutro: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.AspectRatio, null, tint = MaterialTheme.colorScheme.primary)
                    Text("التصدير متعدد المقاسات دفعة واحدة", style = MaterialTheme.typography.titleMedium)
                }
                val options = listOf(
                    EditorAspectRatio.RATIO_16_9,
                    EditorAspectRatio.RATIO_9_16,
                    EditorAspectRatio.RATIO_1_1,
                    EditorAspectRatio.RATIO_4_5
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(options) { ratio ->
                        FilterChip(
                            selected = state.selectedAspects.contains(ratio),
                            onClick = { viewModel.toggleAspect(ratio) },
                            label = { LtrContent { Text(ratio.labelAr) } }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runMultiAspectNow(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("تصدير الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runMultiAspectNow(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("في الخلفية") }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.MovieFilter, null, tint = MaterialTheme.colorScheme.secondary)
                    Text("إضافة مقدمة وخاتمة جماعياً (Intro / Outro Stamp)", style = MaterialTheme.typography.titleMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPickIntro, modifier = Modifier.weight(1f)) {
                        Text(if (state.introUri.isBlank()) "اختر المقدمة" else "مقدمة جاهزة ✓")
                    }
                    OutlinedButton(onClick = onPickOutro, modifier = Modifier.weight(1f)) {
                        Text(if (state.outroUri.isBlank()) "اختر الخاتمة" else "خاتمة جاهزة ✓")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runIntroOutroBatch(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("ختم الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runIntroOutroBatch(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("جدولة للخلفية") }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.ContentCut, null, tint = MaterialTheme.colorScheme.tertiary)
                    Text("مقسم الفيديو الاحترافي (بدون إعادة ترميز)", style = MaterialTheme.typography.titleMedium)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoSplitMode.entries) { m ->
                        FilterChip(
                            selected = state.splitMode == m,
                            onClick = { viewModel.setSplitMode(m) },
                            label = { Text(m.labelAr) }
                        )
                    }
                }

                when (state.splitMode) {
                    VideoSplitMode.CUSTOM_DURATION -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("المدة لكل جزء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.customSplitSec}s", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.customSplitSec.toFloat(),
                            onValueChange = { viewModel.setCustomSplitSec(it.roundToInt()) },
                            valueRange = 5f..180f
                        )
                    }
                    VideoSplitMode.EQUAL_PARTS -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("عدد الأجزاء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.equalPartsCount} أجزاء", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.equalPartsCount.toFloat(),
                            onValueChange = { viewModel.setEqualPartsCount(it.roundToInt()) },
                            valueRange = 2f..12f
                        )
                    }
                    VideoSplitMode.MAX_SIZE_MB -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("أقصى حجم لكل جزء:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${state.maxPartMb} MB", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.maxPartMb.toFloat(),
                            onValueChange = { viewModel.setMaxPartMb(it.roundToInt()) },
                            valueRange = 5f..100f
                        )
                    }
                    VideoSplitMode.CHAPTER_TIMESTAMPS -> {
                        OutlinedTextField(
                            value = state.chaptersText,
                            onValueChange = viewModel::setChaptersText,
                            label = { Text("طوابع الفصول (مثال: 00:30 العنوان)") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> Unit
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runSplitNow(background = false) },
                        enabled = state.selectedVideoUris.isNotEmpty() && !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("split_now_button")
                    ) { Text("تقسيم الآن") }
                    FilledTonalButton(
                        onClick = { viewModel.runSplitNow(background = true) },
                        enabled = state.selectedVideoUris.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("في الخلفية") }
                }
            }
        }
    }
}
