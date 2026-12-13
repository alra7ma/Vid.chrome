package com.example.ui.screens.editor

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.CameraMotionPreset
import com.example.data.editor.EditorAspectRatio
import com.example.data.editor.EditorClip
import com.example.data.editor.RenderEstimate
import com.example.data.editor.SpeedRampPreset
import com.example.data.local.db.PersonalTemplateEntity
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorToolTabContent(
    state: EditorUiState,
    templates: List<PersonalTemplateEntity>,
    viewModel: EditorViewModel,
    onAddAudioClick: () -> Unit,
    onAddPipVideoClick: () -> Unit,
    onPickReferenceImage: () -> Unit,
    onImportCubeLut: () -> Unit,
    onExportPortableClick: () -> Unit,
    onImportPortableClick: () -> Unit,
    onImportSrtClick: () -> Unit = {},
    onExportSrtClick: () -> Unit = {},
    onToggleArabicDictation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clip = state.selectedClip
    var showMiddleCutDialog by remember { mutableStateOf(false) }
    var showOverlayDialog by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (state.activeTab) {
            EditorToolTab.AI_PRIVACY_SYNC -> {
                EditorAiPrivacyAndSyncSheet(state = state, viewModel = viewModel)
            }
            EditorToolTab.TEXT_GRAPHICS -> {
                EditorTextAndTemplatesSheet(state = state, viewModel = viewModel)
            }
            EditorToolTab.SUBTITLES_SRT -> {
                EditorSubtitlesSheet(
                    state = state,
                    viewModel = viewModel,
                    onImportSrtClick = onImportSrtClick,
                    onExportSrtClick = onExportSrtClick,
                    onToggleArabicDictation = onToggleArabicDictation
                )
            }
            EditorToolTab.COLOR_LAB -> {
                EditorColorLabSheet(
                    state = state,
                    viewModel = viewModel,
                    onPickReferenceImage = onPickReferenceImage,
                    onImportCubeLut = onImportCubeLut
                )
            }
            EditorToolTab.GLSL_SHADERS -> {
                EditorShadersSheet(state = state, viewModel = viewModel)
            }
            EditorToolTab.PIP_CHROMA -> {
                EditorPipAndChromaSheet(
                    state = state,
                    viewModel = viewModel,
                    onAddPipClick = onAddPipVideoClick
                )
            }
            EditorToolTab.KEYFRAMES_TRANSITIONS -> {
                EditorKeyframesAndTransitionsSheet(state = state, viewModel = viewModel)
            }
            EditorToolTab.PROCEDURAL_BG -> {
                EditorProceduralBgSheet(viewModel = viewModel)
            }
            EditorToolTab.TIMELINE_CUT -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = viewModel::splitSelectedClipAtPlayhead,
                        enabled = clip != null,
                        modifier = Modifier.testTag("editor_split_button")
                    ) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تقسيم")
                    }
                    FilledTonalButton(
                        onClick = { showMiddleCutDialog = true },
                        enabled = clip != null && clip.sourceSpanMs > 1_000L
                    ) {
                        Text("قص الجزء الأوسط")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.insertFreezeFrameAtPlayhead(2_000L) },
                        enabled = clip != null && !clip.isFreezeFrame && !clip.isCompound
                    ) {
                        Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تجميد لقطة 2ث")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.autoCutSelected(useBeatInterval = true) },
                        enabled = clip != null && !clip.isCompound
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("قص تلقائي بالإيقاع")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.autoCutSelected(useBeatInterval = false, customIntervalMs = 2_000L) },
                        enabled = clip != null && !clip.isCompound
                    ) {
                        Text("قص كل 2ث")
                    }
                    FilledTonalButton(
                        onClick = viewModel::copySelectedClipAttributes,
                        enabled = clip != null
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("نسخ الخصائص")
                    }
                    FilledTonalButton(
                        onClick = viewModel::pasteAttributesToSelected,
                        enabled = clip != null && state.copiedAttributes != null
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("لصق الخصائص")
                    }
                    FilledTonalButton(onClick = { showOverlayDialog = true }, enabled = clip != null) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+ طبقة مرتبطة V2")
                    }
                    OutlinedButton(onClick = { viewModel.moveSelectedClip(true) }, enabled = clip != null) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "تقديم")
                    }
                    OutlinedButton(onClick = { viewModel.moveSelectedClip(false) }, enabled = clip != null) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "تأخير")
                    }
                    OutlinedButton(onClick = viewModel::deleteSelectedClip, enabled = clip != null) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المقطع", tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("حذف", color = MaterialTheme.colorScheme.error)
                    }
                }

                if (clip != null && !clip.isCompound) {
                    ClipTrimRangeCard(clip = clip, onApplyTrim = viewModel::trimSelectedClip)
                }

                // Beat Grid Controls
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("شبكة الإيقاع المغناطيسية (Beat Grid)", style = MaterialTheme.typography.titleSmall)
                            LtrContent {
                                Text("${state.project.bpm} BPM • Snap ${if (state.beatSnapEnabled) "ON" else "OFF"}", style = MonoMetricStyle)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(90, 120, 140).forEach { bpm ->
                                FilterChip(
                                    selected = state.project.bpm == bpm,
                                    onClick = { viewModel.setBpm(bpm) },
                                    label = { LtrContent { Text("$bpm") } }
                                )
                            }
                            Switch(checked = state.beatSnapEnabled, onCheckedChange = { viewModel.toggleBeatSnap() })
                        }
                    }
                }
            }

            EditorToolTab.SPEED_MOTION -> {
                if (clip != null) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("السرعة الثابتة", style = MaterialTheme.typography.titleSmall)
                                LtrContent { Text(String.format(java.util.Locale.US, "%.2fx", clip.speed), style = MonoMetricStyle) }
                            }
                            Slider(
                                value = clip.speed,
                                onValueChange = viewModel::updateSelectedClipSpeed,
                                valueRange = 0.25f..8.0f
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0.5f, 1.0f, 1.5f, 2.0f, 4.0f).forEach { spd ->
                                    FilterChip(
                                        selected = kotlin.math.abs(clip.speed - spd) < 0.05f,
                                        onClick = { viewModel.updateSelectedClipSpeed(spd) },
                                        label = { LtrContent { Text("${spd}x") } }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("سلاسة الإطارات للتصوير البطيء (Frame Blending)", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = clip.frameBlendingSlowMo, onCheckedChange = { viewModel.toggleFrameBlendingSlowMo() })
                            }
                        }
                    }

                    Text("تدرج السرعة المتغير (Speed Ramping)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpeedRampPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = clip.speedRampPreset == preset,
                                onClick = { viewModel.setSpeedRampPreset(preset) },
                                label = { Text(preset.labelAr) }
                            )
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = clip.isReversed,
                            onClick = viewModel::toggleReverseSelected,
                            leadingIcon = { Icon(Icons.Rounded.Loop, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("عكس الفيديو (Reverse)") }
                        )
                        FilterChip(
                            selected = clip.isBoomerang,
                            onClick = viewModel::toggleBoomerangSelected,
                            leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("ارتداد Boomerang") }
                        )
                        FilterChip(
                            selected = clip.isMuted,
                            onClick = viewModel::toggleMuteSelected,
                            leadingIcon = {
                                Icon(
                                    if (clip.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(if (clip.isMuted) "صامت" else "الصوت مفعل") }
                        )
                        FilledTonalButton(onClick = onAddAudioClick) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("دمج طبقة صوت A1")
                        }
                    }
                }
            }

            EditorToolTab.FRAME_STABILIZE -> {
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

            EditorToolTab.SMART_PROXY -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = viewModel::generate720pProxyForSelected,
                        enabled = clip != null
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("توليد بروكسي 720p")
                    }
                    FilterChip(
                        selected = state.project.useProxyEditing,
                        onClick = viewModel::toggleProxyEditing,
                        label = { Text("معاينة 720p سريعة (تصدير 4K)") }
                    )
                    FilledTonalButton(
                        onClick = viewModel::createCompoundClipFromSelectionOrAll,
                        enabled = state.project.clips.size >= 2
                    ) {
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
                            Button(
                                onClick = viewModel::analyzeSelectedScenesAndBlackFrames,
                                enabled = clip != null
                            ) {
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

                // FPS & HDR->SDR & Lossless Fast Trim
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

            EditorToolTab.PROJECT_TEMPLATES -> {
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
                    FilledTonalButton(onClick = { showTemplateDialog = true }) {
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
        }
    }

    if (showMiddleCutDialog && clip != null) {
        MiddleCutDialog(
            clip = clip,
            onDismiss = { showMiddleCutDialog = false },
            onConfirm = { startOffset, endOffset ->
                viewModel.deleteMiddleRangeOfSelected(startOffset, endOffset)
                showMiddleCutDialog = false
            }
        )
    }

    if (showOverlayDialog) {
        var label by remember { mutableStateOf("عنوان فرعي") }
        AlertDialog(
            onDismissRequest = { showOverlayDialog = false },
            title = { Text("إضافة طبقة مرتبطة (V2)") },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("اسم الطبقة") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addLinkedOverlayMarker(label)
                    showOverlayDialog = false
                }) { Text("إضافة") }
            },
            dismissButton = { TextButton(onClick = { showOverlayDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showTemplateDialog) {
        var name by remember { mutableStateOf("قالب مونتاجي") }
        AlertDialog(
            onDismissRequest = { showTemplateDialog = false },
            title = { Text("حفظ الإعدادات كقالب شخصي") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم القالب") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveAsPersonalTemplate(name)
                    showTemplateDialog = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showTemplateDialog = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun ClipTrimRangeCard(
    clip: EditorClip,
    onApplyTrim: (Long, Long) -> Unit
) {
    val maxDur = clip.sourceDurationMs.coerceAtLeast(500L).toFloat()
    var range by remember(clip.id, clip.trimStartMs, clip.trimEndMs) {
        mutableStateOf(clip.trimStartMs.toFloat()..clip.trimEndMs.toFloat())
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("القص الدقيق (Trim In / Out)", style = MaterialTheme.typography.titleSmall)
                LtrContent {
                    Text(
                        "${FormatUtils.formatDuration(range.start.toLong())} - ${FormatUtils.formatDuration(range.endInclusive.toLong())}",
                        style = MonoMetricStyle
                    )
                }
            }
            RangeSlider(
                value = range,
                onValueChange = { range = it },
                valueRange = 0f..maxDur,
                onValueChangeFinished = {
                    onApplyTrim(range.start.toLong(), range.endInclusive.toLong())
                }
            )
        }
    }
}

@Composable
private fun MiddleCutDialog(
    clip: EditorClip,
    onDismiss: () -> Unit,
    onConfirm: (Long, Long) -> Unit
) {
    val span = clip.sourceSpanMs.toFloat()
    var range by remember { mutableStateOf((span * 0.25f)..(span * 0.65f)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف الجزء الأوسط من المقطع") },
        text = {
            Column {
                Text("اختر المنطقة الوسطى المراد إزالتها وضم الطرفين:")
                Spacer(Modifier.height(8.dp))
                LtrContent {
                    Text(
                        "${FormatUtils.formatDuration(range.start.toLong())} → ${FormatUtils.formatDuration(range.endInclusive.toLong())}",
                        style = MonoMetricStyle
                    )
                }
                RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..span)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(range.start.toLong(), range.endInclusive.toLong()) }) {
                Text("حذف الوسط")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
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
                Text(
                    "Final: ${estimate.resolutionLabel} • ${estimate.codecSummary}",
                    style = MonoMetricStyle
                )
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
                enabled = state.selectedClip != null && state.selectedClip?.isFreezeFrame == false,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("قص سريع فوري بدون إعادة ترميز (للمقطع المحدد)")
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
