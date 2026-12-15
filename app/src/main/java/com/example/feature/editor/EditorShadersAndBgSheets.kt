package com.example.feature.editor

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
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.GlShaderEffectType
import com.example.data.model.ProceduralGeneratorType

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
