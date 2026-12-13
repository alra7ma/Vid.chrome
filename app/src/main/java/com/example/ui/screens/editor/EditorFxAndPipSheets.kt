package com.example.ui.screens.editor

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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.BlendMode
import com.example.data.editor.EasingCurve
import com.example.data.editor.GlShaderEffectType
import com.example.data.editor.KeyframeProperty
import com.example.data.editor.ProceduralGeneratorType
import com.example.data.editor.ShapeMaskType
import com.example.data.editor.TransitionType
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorShadersSheet(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("اختر مقطع فيديو أولاً لتطبيق فلاتر OpenGL Shaders", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val activeEffects = clip.shaderEffects

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("23 فلتر OpenGL ES Shader فوري", style = MaterialTheme.typography.titleSmall)
        if (activeEffects.isNotEmpty()) {
            OutlinedButton(onClick = viewModel::clearShaderEffects) {
                Text("مسح الكل (${activeEffects.size})")
            }
        }
    }

    // Active Shaders Intensity Controls
    if (activeEffects.isNotEmpty()) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("الفلاتر المفعلة على المقطع:", style = MaterialTheme.typography.labelLarge)
                activeEffects.forEach { layer ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(layer.type.labelAr, style = MaterialTheme.typography.bodySmall)
                        LtrContent {
                            Text("${(layer.intensity * 100).toInt()}%", style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Slider(
                        value = layer.intensity,
                        onValueChange = { viewModel.setShaderEffectIntensity(layer.type, it) },
                        valueRange = 0.05f..1f
                    )
                }
            }
        }
    }

    val categories = GlShaderEffectType.entries.groupBy { it.categoryAr }
    categories.forEach { (category, list) ->
        Text(category, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            list.forEach { fx ->
                val isSelected = activeEffects.any { it.type == fx }
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.toggleShaderEffect(fx) },
                    label = { Text(fx.labelAr) },
                    modifier = Modifier.testTag("shader_chip_${fx.name.lowercase()}")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorProceduralBgSheet(
    viewModel: EditorViewModel
) {
    var selectedDurationMs by remember { mutableLongStateOf(4_000L) }
    Text(
        "الخلفيات المتحركة والعد التنازلي السينمائي (GLSL Procedural)",
        style = MaterialTheme.typography.titleSmall
    )
    Text(
        "تُولّد هذه المقاطع مباشرة عبر معالج الرسوميات OpenGL ES ويمكن قصها ودمجها مثل أي فيديو.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("مدة المقطع:", style = MaterialTheme.typography.labelLarge)
        listOf(3_000L, 4_000L, 6_000L, 10_000L).forEach { dur ->
            FilterChip(
                selected = selectedDurationMs == dur,
                onClick = { selectedDurationMs = dur },
                label = { LtrContent { Text("${dur / 1000}s") } }
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProceduralGeneratorType.entries
            .filter { it != ProceduralGeneratorType.NONE }
            .forEach { gen ->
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(gen.labelAr, style = MaterialTheme.typography.titleSmall)
                        }
                        FilledTonalButton(
                            onClick = { viewModel.addProceduralClip(gen, selectedDurationMs) },
                            modifier = Modifier.testTag("add_procedural_${gen.name.lowercase()}")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إدراج بالخط الزمني")
                        }
                    }
                }
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPipAndChromaSheet(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onAddPipClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(onClick = onAddPipClick, modifier = Modifier.testTag("add_pip_layer_button")) {
            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("+ إضافة طبقة فيديو (PIP)")
        }
        val selectedPip = state.selectedPip
        if (selectedPip != null) {
            OutlinedButton(onClick = viewModel::deleteSelectedPip) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("حذف الطبقة", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (state.project.pipLayers.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.project.pipLayers.forEach { pip ->
                FilterChip(
                    selected = pip.id == state.selectedPip?.id,
                    onClick = { viewModel.selectPipLayer(pip.id) },
                    label = { Text(pip.title.take(18)) }
                )
            }
        }
    }

    val pip = state.selectedPip
    if (pip == null) {
        Text(
            "أضف طبقة PIP لتفعيل إزالة الكروما الخضراء، أوضاع المزج، أقنعة القص الهندسية، والتشويه المنظوري بـ 4 زوايا.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    // Transform & Opacity
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("الموضع والحجم والتدوير", style = MaterialTheme.typography.titleSmall)
            PipSliderRow("الموضع الأفقي X", pip.posX, 0f..0.85f, "${(pip.posX * 100).toInt()}%") { v ->
                viewModel.updateSelectedPip { it.copy(posX = v) }
            }
            PipSliderRow("الموضع العمودي Y", pip.posY, 0f..0.85f, "${(pip.posY * 100).toInt()}%") { v ->
                viewModel.updateSelectedPip { it.copy(posY = v) }
            }
            PipSliderRow("الحجم Scale", pip.scale, 0.15f..1.0f, "${(pip.scale * 100).toInt()}%") { v ->
                viewModel.updateSelectedPip { it.copy(scale = v) }
            }
            PipSliderRow("الدوران", pip.rotationDegrees, -180f..180f, "${pip.rotationDegrees.toInt()}°") { v ->
                viewModel.updateSelectedPip { it.copy(rotationDegrees = v) }
            }
            PipSliderRow("الشفافية", pip.opacity, 0.05f..1.0f, "${(pip.opacity * 100).toInt()}%") { v ->
                viewModel.updateSelectedPip { it.copy(opacity = v) }
            }
        }
    }

    // Blend Modes & Shape Masks
    Text("وضع المزج السينمائي (Blend Mode)", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BlendMode.entries.forEach { mode ->
            FilterChip(
                selected = pip.blendMode == mode,
                onClick = { viewModel.updateSelectedPip("وضع المزج: ${mode.labelAr}") { it.copy(blendMode = mode) } },
                label = { Text(mode.labelAr) }
            )
        }
    }

    Text("أقنعة القص الهندسية (Shape Masks)", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ShapeMaskType.entries.forEach { mask ->
            FilterChip(
                selected = pip.shapeMask == mask,
                onClick = { viewModel.updateSelectedPip("القناع: ${mask.labelAr}") { it.copy(shapeMask = mask) } },
                label = { Text(mask.labelAr) }
            )
        }
    }
    if (pip.shapeMask != ShapeMaskType.NONE) {
        PipSliderRow("تنعيم حواف القناع (Feather)", pip.maskFeather, 0.01f..0.3f, "${(pip.maskFeather * 100).toInt()}%") { v ->
            viewModel.updateSelectedPip { it.copy(maskFeather = v) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("عكس القناع (Invert Mask)", style = MaterialTheme.typography.bodySmall)
            Switch(
                checked = pip.maskInvert,
                onCheckedChange = { inv -> viewModel.updateSelectedPip { it.copy(maskInvert = inv) } }
            )
        }
    }

    // Chroma Key + Spill Suppression + Edge Feather
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("إزالة الكروما وتخفيف الانعكاس (Chroma Key + Spill)", style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = pip.chromaKey.enabled,
                    onCheckedChange = { on ->
                        viewModel.updateSelectedPip("تبديل الكروما") { it.copy(chromaKey = it.chromaKey.copy(enabled = on)) }
                    }
                )
            }
            if (pip.chromaKey.enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = pip.chromaKey.keyColorRgb == 0xFF00D830L,
                        onClick = {
                            viewModel.updateSelectedPip { it.copy(chromaKey = it.chromaKey.copy(keyColorRgb = 0xFF00D830L)) }
                        },
                        label = { Text("كروما خضراء") }
                    )
                    FilterChip(
                        selected = pip.chromaKey.keyColorRgb == 0xFF0055FFL,
                        onClick = {
                            viewModel.updateSelectedPip { it.copy(chromaKey = it.chromaKey.copy(keyColorRgb = 0xFF0055FFL)) }
                        },
                        label = { Text("كروما زرقاء") }
                    )
                }
                PipSliderRow("نطاق التشابه (Similarity)", pip.chromaKey.similarity, 0.05f..0.7f, String.format(java.util.Locale.US, "%.2f", pip.chromaKey.similarity)) { v ->
                    viewModel.updateSelectedPip { it.copy(chromaKey = it.chromaKey.copy(similarity = v)) }
                }
                PipSliderRow("تنعيم الحواف (Edge Feather)", pip.chromaKey.smoothness, 0.01f..0.4f, String.format(java.util.Locale.US, "%.2f", pip.chromaKey.smoothness)) { v ->
                    viewModel.updateSelectedPip { it.copy(chromaKey = it.chromaKey.copy(smoothness = v)) }
                }
                PipSliderRow("إزالة انعكاس اللون (Spill Suppression)", pip.chromaKey.spillSuppression, 0f..1f, "${(pip.chromaKey.spillSuppression * 100).toInt()}%") { v ->
                    viewModel.updateSelectedPip { it.copy(chromaKey = it.chromaKey.copy(spillSuppression = v)) }
                }
            }
        }
    }

    // 4-Corner Perspective / Keystone Warp
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("التشويه المنظوري بـ 4 زوايا (4-Corner Keystone Warp)", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = viewModel::toggleCornerWarpEdit,
                    modifier = Modifier.testTag("toggle_4corner_warp_btn")
                ) {
                    Icon(Icons.Rounded.Transform, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.isCornerWarpEditActive) "إخفاء مقابض الزوايا" else "تحريك الزوايا الـ 4 على الشاشة")
                }
                if (pip.perspectiveWarp.enabled) {
                    OutlinedButton(onClick = viewModel::resetPipPerspectiveCorners) {
                        Text("إعادة ضبط")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorKeyframesAndTransitionsSheet(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    val clip = state.selectedClip
    val pip = state.selectedPip
    var targetIsPip by remember(pip?.id) { mutableStateOf(false) }
    var selectedProperty by remember { mutableStateOf(KeyframeProperty.SCALE) }
    var selectedEasing by remember { mutableStateOf(EasingCurve.EASE_IN_OUT) }
    var kfValue by remember(selectedProperty) { mutableFloatStateOf(selectedProperty.defaultVal) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("محرك النقاط المفتاحية (Keyframes & Easing)", style = MaterialTheme.typography.titleSmall)
            if (pip != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !targetIsPip,
                        onClick = { targetIsPip = false },
                        label = { Text("على المقطع المحدد") }
                    )
                    FilterChip(
                        selected = targetIsPip,
                        onClick = { targetIsPip = true },
                        label = { Text("على طبقة PIP (${pip.title.take(10)})") }
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyframeProperty.entries.forEach { prop ->
                    FilterChip(
                        selected = selectedProperty == prop,
                        onClick = {
                            selectedProperty = prop
                            kfValue = prop.defaultVal
                        },
                        label = { Text(prop.labelAr) }
                    )
                }
            }

            val range = when (selectedProperty) {
                KeyframeProperty.POS_X, KeyframeProperty.POS_Y -> -0.6f..0.8f
                KeyframeProperty.SCALE -> 0.2f..2.5f
                KeyframeProperty.ROTATION -> -180f..180f
                KeyframeProperty.OPACITY -> 0f..1f
            }
            PipSliderRow("القيمة عند المؤشر", kfValue, range, String.format(java.util.Locale.US, "%.2f", kfValue)) { kfValue = it }

            Text("منحنى نعومة الحركة (Easing Curve):", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EasingCurve.entries.forEach { curve ->
                    FilterChip(
                        selected = selectedEasing == curve,
                        onClick = { selectedEasing = curve },
                        label = { Text(curve.labelAr) }
                    )
                }
            }

            Button(
                onClick = { viewModel.addKeyframe(selectedProperty, kfValue, selectedEasing, targetIsPip && pip != null) },
                enabled = (clip != null && !targetIsPip) || (pip != null && targetIsPip),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_keyframe_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("+ إضافة نقطة مفتاحية عند ${FormatUtils.formatDuration(state.playheadMs)}")
            }

            val activeKeyframes = if (targetIsPip && pip != null) pip.keyframes else clip?.keyframes.orEmpty()
            if (activeKeyframes.isNotEmpty()) {
                activeKeyframes.forEach { kf ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${kf.property.labelAr} = ${String.format(java.util.Locale.US, "%.2f", kf.value)} (${kf.easing.labelAr}) @ ${FormatUtils.formatDuration(kf.timeOffsetMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.removeKeyframe(kf.id, targetIsPip && pip != null) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف النقطة", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // Clip Transitions
    if (clip != null) {
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الانتقال السينمائي بنهاية المقطع (Transitions)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransitionType.entries.forEach { tr ->
                        FilterChip(
                            selected = clip.transitionOut.type == tr,
                            onClick = { viewModel.setSelectedClipTransition(tr, clip.transitionOut.durationMs) },
                            label = { Text(tr.labelAr) }
                        )
                    }
                }
                if (clip.transitionOut.type != TransitionType.NONE) {
                    PipSliderRow(
                        label = "مدة الانتقال",
                        value = clip.transitionOut.durationMs.toFloat(),
                        range = 250f..2500f,
                        formattedLtr = String.format(java.util.Locale.US, "%.2fs", clip.transitionOut.durationMs / 1000f)
                    ) { dur ->
                        viewModel.setSelectedClipTransition(clip.transitionOut.type, dur.toLong())
                    }
                }
            }
        }
    }
}

@Composable
private fun PipSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    formattedLtr: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            LtrContent {
                Text(formattedLtr, style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
            }
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
    }
}
