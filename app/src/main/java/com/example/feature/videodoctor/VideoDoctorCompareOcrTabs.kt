package com.example.feature.videodoctor

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Html
import androidx.compose.material.icons.rounded.PictureAsPdf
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
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.ui.SectionHeader
import com.example.core.util.FormatUtils
import java.util.Locale

internal fun LazyListScope.videoDoctorCompareTab(
    state: VideoDoctorUiState,
    onPickCompareVideo: () -> Unit,
    onScrubPositionChange: (Long) -> Unit,
    onExportSplitCompare: () -> Unit,
    onAudioSyncOffsetChange: (Int) -> Unit,
    onExportAudioSync: () -> Unit,
    onUpdatePublishKit: (String, String, String) -> Unit,
    onExportPublishKit: () -> Unit
) {
    item {
        SectionHeader(title = "مقارنة الجودة البصرية قبل / بعد", subtitle = "مقارنة الإطارات وخريطة الفروقات الحرارية وفيديو التقسيم المتحرك")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onPickCompareVideo,
                    modifier = Modifier.fillMaxWidth().testTag("pick_compare_video_b_btn")
                ) {
                    Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.compareVideoUri.isBlank()) "اختيار الفيديو المقارن B" else "تم اختيار B: ${state.compareVideoTitle}")
                }
                val dur = state.healthReport?.durationMs?.coerceAtLeast(1000L) ?: 10_000L
                Text("موضع الفحص الزمني المتزامن: ${FormatUtils.formatDuration(state.scrubPositionMs)}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = (state.scrubPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac -> onScrubPositionChange((frac * dur).toLong()) }
                )
                if (state.compareFrameA != null || state.compareFrameB != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("الأصل (A)", style = MaterialTheme.typography.labelSmall)
                            state.compareFrameA?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "إطار الفيديو A",
                                    modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("المعدّل (B)", style = MaterialTheme.typography.labelSmall)
                            state.compareFrameB?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "إطار الفيديو B",
                                    modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                    }
                }
                state.visualDiff?.let { diff ->
                    LtrContent {
                        Text(
                            text = "PSNR: ${String.format(Locale.US, "%.2f", diff.psnrDb)} dB  •  Diff Pixels: ${String.format(Locale.US, "%.1f", diff.diffPercent)}%  •  MSE: ${String.format(Locale.US, "%.1f", diff.mse)}",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Image(
                        bitmap = diff.diffHeatmapBitmap.asImageBitmap(),
                        contentDescription = "خريطة الاختلاف البصري الحرارية",
                        modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Button(
                    onClick = onExportSplitCompare,
                    enabled = !state.isBusy && state.primaryVideoUri.isNotBlank() && state.compareVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("export_split_compare_btn")
                ) {
                    Text("تصدير فيديو مقارنة متحرك (قبل / بعد)")
                }
            }
        }
    }

    item {
        SectionHeader(title = "ضبط تزامن الصوت الدقيق", subtitle = "إزاحة الصوت ±2000ms بدون إعادة ترميز الفيديو")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("مقدار الإزاحة:", style = MaterialTheme.typography.titleSmall)
                    LtrContent {
                        Text(
                            text = "${if (state.audioSyncOffsetMs >= 0) "+" else ""}${state.audioSyncOffsetMs} ms",
                            style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Slider(
                    value = state.audioSyncOffsetMs.toFloat(),
                    onValueChange = { v -> onAudioSyncOffsetChange((v / 10f).toInt() * 10) },
                    valueRange = -2000f..2000f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(-200, -50, 0, 50, 200).forEach { preset ->
                        FilterChip(
                            selected = state.audioSyncOffsetMs == preset,
                            onClick = { onAudioSyncOffsetChange(preset) },
                            label = { LtrContent { Text("${preset}ms") } }
                        )
                    }
                }
                Button(
                    onClick = onExportAudioSync,
                    enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("export_audio_sync_btn")
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("حفظ تزامن الصوت (Lossless MediaMuxer)")
                }
            }
        }
    }

    item {
        SectionHeader(title = "مولّد حزمة النشر الكاملة", subtitle = "الفيديو + الغلاف + الفصول + الترجمة SRT في مجلد واحد")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.publishKitTitle,
                    onValueChange = { onUpdatePublishKit(it, state.publishKitChapters, state.publishKitSrt) },
                    label = { Text("عنوان الحزمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.publishKitChapters,
                    onValueChange = { onUpdatePublishKit(state.publishKitTitle, it, state.publishKitSrt) },
                    label = { Text("الفصول (Chapters)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.publishKitSrt,
                    onValueChange = { onUpdatePublishKit(state.publishKitTitle, state.publishKitChapters, it) },
                    label = { Text("نص الترجمة (SRT)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = onExportPublishKit,
                    enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("export_publish_kit_btn")
                ) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("توليد وحفظ حزمة النشر الكاملة")
                }
            }
        }
    }
}

internal fun LazyListScope.videoDoctorOcrReportsTab(
    state: VideoDoctorUiState,
    onRunOcr: () -> Unit,
    onCopyOcrText: (String) -> Unit,
    onTimedIntervalChange: (Float) -> Unit,
    onExportTimedFrames: () -> Unit,
    onGenerateContactSheet: () -> Unit,
    onGenerateSpriteSheet: () -> Unit,
    onExportPdfReport: () -> Unit,
    onExportHtml5Album: () -> Unit
) {
    item {
        SectionHeader(title = "استخراج النصوص من الإطار (ML Kit OCR)", subtitle = "التقاط النصوص من اللقطة الحالية ونسخها")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRunOcr,
                    enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("run_ocr_btn")
                ) {
                    Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("مسح النصوص في اللقطة الحالية (OCR)")
                }
                state.ocrResult?.let { ocr ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = ocr.fullText.ifBlank { "لا يوجد نص مقروء." },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (ocr.fullText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                FilledTonalButton(onClick = { onCopyOcrText(ocr.fullText) }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("نسخ النص")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    item {
        SectionHeader(title = "اللقطات الزمنية ولوحة الفحص والـ Flipbook", subtitle = "تصدير صور متتابعة، Contact Sheet، وSprite Sheet")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("فاصل استخراج اللقطات: \u2066${String.format(Locale.US, "%.1f", state.timedFrameIntervalSec)}\u2069 ثانية", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = state.timedFrameIntervalSec,
                    onValueChange = onTimedIntervalChange,
                    valueRange = 0.5f..15f
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onExportTimedFrames,
                        enabled = !state.isBusy && state.primaryVideoUri.isNotBlank(),
                        modifier = Modifier.weight(1f).testTag("export_timed_frames_btn")
                    ) {
                        Text("تصدير لقطات PNG")
                    }
                    FilledTonalButton(
                        onClick = onGenerateContactSheet,
                        enabled = !state.isBusy && state.healthReport != null,
                        modifier = Modifier.weight(1f).testTag("generate_contact_sheet_btn")
                    ) {
                        Text("Contact Sheet")
                    }
                }
                OutlinedButton(
                    onClick = onGenerateSpriteSheet,
                    enabled = !state.isBusy && state.healthReport != null,
                    modifier = Modifier.fillMaxWidth().testTag("generate_sprite_btn")
                ) {
                    Icon(Icons.Rounded.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("توليد Sprite Sheet / Flipbook + WebVTT")
                }
                state.contactSheetPreview?.let { sheet ->
                    Image(
                        bitmap = sheet.asImageBitmap(),
                        contentDescription = "معاينة Contact Sheet",
                        modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
                state.spriteSheetPreview?.let { sprite ->
                    Image(
                        bitmap = sprite.asImageBitmap(),
                        contentDescription = "معاينة Sprite Sheet",
                        modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    item {
        SectionHeader(title = "التقارير والألبوم التفاعلي المستقل", subtitle = "PDF فني شامل + ألبوم HTML5 يعمل بدون إنترنت")
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onExportPdfReport,
                enabled = !state.isBusy && state.healthReport != null,
                modifier = Modifier.weight(1f).testTag("export_pdf_report_btn")
            ) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("تصدير PDF")
            }
            FilledTonalButton(
                onClick = onExportHtml5Album,
                enabled = !state.isBusy && state.healthReport != null,
                modifier = Modifier.weight(1f).testTag("export_html_album_btn")
            ) {
                Icon(Icons.Rounded.Html, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("ألبوم HTML5")
            }
        }
    }
}
