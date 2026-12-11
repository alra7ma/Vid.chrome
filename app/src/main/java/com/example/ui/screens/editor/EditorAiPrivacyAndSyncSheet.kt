package com.example.ui.screens.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.ObjectAttachMode
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorAiPrivacyAndSyncSheet(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    val clip = state.selectedClip
    var objectLabelInput by remember { mutableStateOf("عنصر متتبع") }
    var selectedAttachMode by remember { mutableStateOf(ObjectAttachMode.BLUR) }
    var blurCenterX by remember { mutableFloatStateOf(0.5f) }
    var blurCenterY by remember { mutableFloatStateOf(0.5f) }
    var blurScale by remember { mutableFloatStateOf(1.0f) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Auto Face Privacy Blur (ML Kit)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Face, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("تغبيش الوجوه للخصوصية (ML Kit)", style = MaterialTheme.typography.titleSmall)
                    }
                    Switch(
                        checked = clip?.faceBlurEnabled == true,
                        onCheckedChange = { viewModel.toggleClipFaceBlur() },
                        enabled = clip != null
                    )
                }

                Button(
                    onClick = viewModel::scanFacesForAutoBlur,
                    enabled = clip != null && !clip.isProcedural,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_scan_faces_button")
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("فحص الوجوه وتفعيل الطمس التلقائي")
                }

                if (clip != null && clip.faceTracks.isNotEmpty()) {
                    Text(
                        "اضغط على أي وجه لاستثنائه من التغبيش:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        clip.faceTracks.forEach { face ->
                            val thumb = state.faceScanThumbnails[face.faceId]
                            val excluded = face.excludedFromBlur
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (excluded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .border(
                                        1.5.dp,
                                        if (excluded) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { viewModel.toggleFaceExclusion(face.faceId) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = face.labelAr,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                        )
                                    }
                                    Column {
                                        Text(face.labelAr, style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            if (excluded) "مستثنى (ظاهر)" else "مغبّش",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (excluded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Icon(
                                        if (excluded) Icons.Rounded.Check else Icons.Rounded.BlurOn,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. ML Kit Object Tracking (Blur / Arrow / Label) & Manual Keyframed Blur
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تتبع الأجسام المتحركة وطمس يدوي", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ObjectAttachMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedAttachMode == mode,
                            onClick = { selectedAttachMode = mode },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }
                if (selectedAttachMode != ObjectAttachMode.BLUR) {
                    OutlinedTextField(
                        value = objectLabelInput,
                        onValueChange = { objectLabelInput = it },
                        label = { Text("نص الوسم فوق الجسم") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            if (state.isObjectTrackPickMode) viewModel.cancelObjectTrackPickMode()
                            else viewModel.startObjectTrackPickMode(selectedAttachMode, objectLabelInput)
                        },
                        enabled = clip != null && !clip.isProcedural,
                        modifier = Modifier.testTag("editor_track_object_button")
                    ) {
                        Icon(Icons.Rounded.TrackChanges, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.isObjectTrackPickMode) "إلغاء تحديد الجسم" else "تحديد جسم على المعاينة")
                    }
                    OutlinedButton(onClick = viewModel::addManualBlurZone, enabled = clip != null) {
                        Icon(Icons.Rounded.BlurOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+ طمس يدوي متحرك")
                    }
                }

                clip?.trackedObjects?.forEach { obj ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${obj.mode.labelAr}: ${obj.overlayText} (${obj.frames.size} نقطة)", style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { viewModel.removeTrackedObject(obj.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التتبع")
                        }
                    }
                }

                clip?.manualBlurZones?.forEach { zone ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${zone.title} (${zone.keyframes.size} مفاتيح)", style = MaterialTheme.typography.labelLarge)
                                IconButton(onClick = { viewModel.removeManualBlurZone(zone.id) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "حذف منطقة الطمس")
                                }
                            }
                            Text("الموضع أفقي (${(blurCenterX * 100).toInt()}%) / عمودي (${(blurCenterY * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                            Slider(value = blurCenterX, onValueChange = { blurCenterX = it }, valueRange = 0.08f..0.92f)
                            Slider(value = blurCenterY, onValueChange = { blurCenterY = it }, valueRange = 0.08f..0.92f)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("الحجم:", style = MaterialTheme.typography.labelSmall)
                                Slider(value = blurScale, onValueChange = { blurScale = it }, valueRange = 0.4f..2.2f, modifier = Modifier.weight(1f))
                                FilledTonalButton(onClick = { viewModel.addManualBlurKeyframe(zone.id, blurCenterX, blurCenterY, blurScale) }) {
                                    Text("تثبيت نقطة هنا")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Smart Face Reframe (16:9 -> 9:16) & Best Smiling Frame Picker
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("التأطير الذكي والمصغّر المبتسم", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::applySmartFaceReframe,
                        enabled = clip != null && !clip.isProcedural,
                        modifier = Modifier.testTag("editor_smart_reframe_button")
                    ) {
                        Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إعادة تأطير ذكي 16:9 ← 9:16")
                    }
                    if (clip?.smartReframe?.points?.isNotEmpty() == true) {
                        FilterChip(
                            selected = clip.smartReframe.enabled,
                            onClick = viewModel::toggleSmartReframeEnabled,
                            label = { Text(if (clip.smartReframe.enabled) "تتبع الوجه مفعّل" else "تتبع الوجه متوقف") }
                        )
                    }
                    FilledTonalButton(
                        onClick = viewModel::pickBestSmilingFrames,
                        enabled = clip != null && !clip.isProcedural,
                        modifier = Modifier.testTag("editor_best_smile_button")
                    ) {
                        Icon(Icons.Rounded.Mood, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("أفضل لقطة مبتسمة")
                    }
                }

                if (state.smilingCandidates.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        state.smilingCandidates.forEach { cand ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.width(142.dp)
                            ) {
                                Column(modifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Image(
                                        bitmap = cand.thumbnail.asImageBitmap(),
                                        contentDescription = "لقطة مبتسمة",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .size(width = 130.dp, height = 74.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                    LtrContent {
                                        Text(
                                            "ابتسامة ${(cand.smileScore * 100).toInt()}% • ${FormatUtils.formatDuration(cand.timestampMs)}",
                                            style = MonoMetricStyle
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { viewModel.insertSmilingFreezeFrame(cand) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("إدراج كلقطة", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Freehand Drawing & Animated Paths + Multi-Cam Audio Sync
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الرسم الحر، المسارات المتحركة، ومزامنة الصوت", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = viewModel::toggleFreehandDrawMode,
                        modifier = Modifier.testTag("editor_freehand_draw_button")
                    ) {
                        Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.isFreehandDrawMode) "إنهاء الرسم الحر" else "رسم حر بالإصبع")
                    }
                    OutlinedButton(onClick = { viewModel.addAnimatedPresetPath("ARROW") }) { Text("+ سهم متحرك") }
                    OutlinedButton(onClick = { viewModel.addAnimatedPresetPath("CIRCLE") }) { Text("+ دائرة تمييز") }
                    OutlinedButton(onClick = { viewModel.addAnimatedPresetPath("UNDERLINE") }) { Text("+ تسطير") }
                }

                state.project.pathOverlays.forEach { p ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${p.title} (${p.points.size} نقطة)", style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { viewModel.removePathOverlay(p.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المسار")
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::autoSyncAudioLayerWithClip,
                        enabled = clip != null && state.project.audioLayers.isNotEmpty(),
                        modifier = Modifier.testTag("editor_sync_mic_button")
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("مزامنة مايك خارجي (A1)")
                    }
                    FilledTonalButton(
                        onClick = viewModel::autoSyncSecondClipWithPrimary,
                        enabled = state.project.clips.size >= 2,
                        modifier = Modifier.testTag("editor_sync_multicam_button")
                    ) {
                        Text("مزامنة كاميرتين تلقائياً")
                    }
                }
                state.lastAudioSyncInfo?.let { info ->
                    LtrContent {
                        Text(
                            "Last Sync: offset ${info.offsetMs}ms • confidence ${(info.confidence * 100).toInt()}%",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
