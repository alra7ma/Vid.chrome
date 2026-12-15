package com.example.feature.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.model.CameraMotionPreset
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.RenderEstimate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorFrameStabilizeTab(
    state: EditorUiState,
    clip: EditorClip?,
    viewModel: EditorViewModel
) {
    Text("نسبة العرض والإطار (Aspect Ratio)", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        EditorAspectRatio.entries.forEach { ratio ->
            FilterChip(
                selected = state.project.aspectRatio == ratio,
                onClick = { viewModel.setAspectRatio(ratio) },
                label = { Text(ratio.labelAr) }
            )
        }
    }

    if (clip != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = viewModel::rotateSelectedClip90) {
                Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("تدوير 90° (${clip.rotationDegrees.toInt()}°)")
            }
            FilterChip(
                selected = clip.flipHorizontal,
                onClick = viewModel::toggleFlipHorizontal,
                leadingIcon = { Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("مرآة أفقي") }
            )
            FilterChip(
                selected = clip.flipVertical,
                onClick = viewModel::toggleFlipVertical,
                label = { Text("قلب عمودي") }
            )
            FilledTonalButton(onClick = viewModel::autoCropBlackBarsSelected) {
                Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("قص الأشرطة السوداء تلقائياً")
            }
            if (clip.cropLeft > 0.01f || clip.cropTop > 0.01f || clip.cropRight < 0.99f || clip.cropBottom < 0.99f) {
                OutlinedButton(onClick = viewModel::resetClipCrop) { Text("إلغاء القص") }
            }
        }

        Text("حركة الكاميرا (Ken Burns / Punch-In)", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CameraMotionPreset.entries.forEach { motion ->
                FilterChip(
                    selected = clip.cameraMotion == motion,
                    onClick = { viewModel.setSelectedCameraMotion(motion) },
                    label = { Text(motion.labelAr) }
                )
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("تثبيت الاهتزاز البرمجي (Software EIS)", style = MaterialTheme.typography.titleSmall)
                    LtrContent { Text("${(clip.eisSmoothingStrength * 100).toInt()}%", style = MonoMetricStyle) }
                }
                Slider(
                    value = clip.eisSmoothingStrength,
                    onValueChange = viewModel::setSelectedEisStrength,
                    valueRange = 0f..1f
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorSmartProxyTab(
    state: EditorUiState,
    clip: EditorClip?,
    viewModel: EditorViewModel
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = viewModel::generate720pProxyForSelected, enabled = clip != null) {
            Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("توليد بروكسي 720p")
        }
        FilterChip(
            selected = state.project.useProxyEditing,
            onClick = viewModel::toggleProxyEditing,
            label = { Text("معاينة 720p سريعة (تصدير 4K)") }
        )
        FilledTonalButton(onClick = viewModel::createCompoundClipFromSelectionOrAll, enabled = state.project.clips.size >= 2) {
            Icon(Icons.Rounded.Merge, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تكوين مقطع مركب")
        }
        if (clip?.isCompound == true) {
            OutlinedButton(onClick = viewModel::expandSelectedCompoundClip) {
                Text("فك المقطع المركب")
            }
        }
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("كاشف المشاهد والإطارات السوداء/المتجمدة", style = MaterialTheme.typography.titleSmall)
                Button(onClick = viewModel::analyzeSelectedScenesAndBlackFrames, enabled = clip != null) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("فحص ذكي")
                }
            }
            state.sceneAnalysis?.let { res ->
                Text(
                    "المشاهد المرصودة: ${res.sceneCutTimestampsMs.size} • مقاطع سوداء/متجمدة: ${res.badSegments.size}",
                    style = MaterialTheme.typography.bodySmall
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (res.badSegments.isNotEmpty()) {
                        Button(onClick = viewModel::applySuggestedCleanTrim) {
                            Text("تطبيق قص الإطارات السوداء/المتجمدة")
                        }
                    }
                    if (res.sceneCutTimestampsMs.isNotEmpty()) {
                        FilledTonalButton(onClick = viewModel::autoSplitAtDetectedSceneCuts) {
                            Text("تقسيم تلقائي عند المشاهد (${res.sceneCutTimestampsMs.size})")
                        }
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("FPS:", style = MaterialTheme.typography.labelLarge)
        listOf(24, 30, 60).forEach { fps ->
            FilterChip(
                selected = state.project.targetFps == fps,
                onClick = { viewModel.setTargetFps(fps) },
                label = { LtrContent { Text("$fps") } }
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("تحويل ألوان HDR إلى SDR تلقائياً (OpenGL)", style = MaterialTheme.typography.bodySmall)
        Switch(checked = state.project.hdrToSdr, onCheckedChange = { viewModel.toggleHdrToSdr() })
    }
    OutlinedButton(
        onClick = viewModel::exportLosslessFastTrimSelected,
        enabled = clip != null && !clip.isFreezeFrame,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("قص فوري بدون إعادة ترميز (Lossless MediaMuxer)")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorProjectTemplatesTab(
    state: EditorUiState,
    templates: List<PersonalTemplateEntity>,
    viewModel: EditorViewModel,
    onOpenSaveTemplateDialog: () -> Unit,
    onExportPortableClick: () -> Unit,
    onImportPortableClick: () -> Unit
) {
    RenderEstimateSummaryCard(
        title = "مُقدّر التصدير الذكي (Render Estimator)",
        estimate = state.fullExportEstimate,
        proxyEstimate = state.proxyEstimate
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = viewModel::saveProjectNow) {
            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("حفظ في Room")
        }
        FilledTonalButton(onClick = onOpenSaveTemplateDialog) {
            Text("حفظ كقالب شخصي")
        }
        OutlinedButton(onClick = onExportPortableClick) {
            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("تصدير حزمة .vhproj")
        }
        OutlinedButton(onClick = onImportPortableClick) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("استيراد حزمة")
        }
    }
    if (templates.isNotEmpty()) {
        Text("القوالب الشخصية المحفوظة:", style = MaterialTheme.typography.labelLarge)
        templates.take(6).forEach { tpl ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.applyPersonalTemplate(tpl) }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(tpl.name, style = MaterialTheme.typography.titleSmall)
                        Text("${tpl.targetResolution} • ${tpl.targetFps}fps", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("تطبيق", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun RenderEstimateSummaryCard(
    title: String,
    estimate: RenderEstimate,
    proxyEstimate: RenderEstimate? = null
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            LtrContent {
                Text("Final: ${estimate.resolutionLabel} • ${estimate.codecSummary}", style = MonoMetricStyle)
                Text(
                    "Est Size: ${FormatUtils.formatBytes(estimate.estimatedSizeBytes)} • Render: ~${estimate.estimatedRenderSeconds}s",
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.primary
                )
                if (proxyEstimate != null) {
                    Text(
                        "720p Proxy Est: ${FormatUtils.formatBytes(proxyEstimate.estimatedSizeBytes)} (~${proxyEstimate.estimatedRenderSeconds}s)",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorExportSheet(
    state: EditorUiState,
    onDismiss: () -> Unit,
    onExportFull: () -> Unit,
    onExportLossless: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("تصدير المشروع عبر Media3", style = MaterialTheme.typography.titleLarge)
            RenderEstimateSummaryCard(
                title = "تقدير الملف النهائي",
                estimate = state.fullExportEstimate,
                proxyEstimate = state.proxyEstimate
            )
            HorizontalDivider()
            Button(
                onClick = {
                    onDismiss()
                    onExportFull()
                },
                enabled = state.project.clips.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_confirm_full_export")
            ) {
                Text("تصدير المونتاج الكامل (الجودة الأصلية)")
            }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onExportLossless()
                },
                enabled = state.selectedClip?.isFreezeFrame == false,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("قص سريع فوري بدون إعادة ترميز (للمقطع المحدد)")
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
