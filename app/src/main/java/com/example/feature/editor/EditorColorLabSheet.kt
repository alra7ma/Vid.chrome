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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Filter
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.ColorWheelValue
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorColorLabSheet(
    state: EditorUiState,
    viewModel: EditorViewModel,
    onPickReferenceImage: () -> Unit,
    onImportCubeLut: () -> Unit
) {
    val clip = state.selectedClip
    if (clip == null) {
        Text("اختر مقطع فيديو أولاً لفتح مختبر الألوان", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val cg = clip.colorGrading
    var selectedWheelIdx by remember { mutableIntStateOf(1) }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = state.splitCompareEnabled,
            onClick = viewModel::toggleBeforeAfterSplit,
            leadingIcon = { Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("مقارنة قبل/بعد") },
            modifier = Modifier.testTag("color_split_compare_chip")
        )
        FilterChip(
            selected = state.zebraWarningEnabled,
            onClick = viewModel::toggleZebraWarning,
            leadingIcon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("تحذير Zebra") },
            modifier = Modifier.testTag("color_zebra_chip")
        )
        FilterChip(
            selected = state.showVideoScopes,
            onClick = viewModel::toggleVideoScopes,
            leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("مراقب Scopes") },
            modifier = Modifier.testTag("color_scopes_chip")
        )
        FilterChip(
            selected = state.isEyedropperActive,
            onClick = viewModel::toggleEyedropperMode,
            leadingIcon = { Icon(Icons.Rounded.Colorize, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("قطّارة توازن الأبيض") },
            modifier = Modifier.testTag("color_eyedropper_chip")
        )
        FilledTonalButton(
            onClick = onPickReferenceImage,
            enabled = !clip.isProcedural && !clip.isCompound,
            modifier = Modifier.testTag("color_reinhard_match_btn")
        ) {
            Icon(Icons.Rounded.ImageSearch, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("مطابقة لون صورة (Reinhard)")
        }
        OutlinedButton(onClick = viewModel::resetColorGrading) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("إعادة ضبط")
        }
    }

    if (state.showVideoScopes) {
        VideoScopesPanel(scopes = state.liveScopes)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("الضبط الأساسي للألوان (OpenGL Shader)", style = MaterialTheme.typography.titleSmall)
            ColorMetricSlider("السطوع", cg.brightness, -0.45f..0.45f, String.format(Locale.US, "%+.2f", cg.brightness)) { v ->
                viewModel.updateColorGrading { it.copy(brightness = v) }
            }
            ColorMetricSlider("التباين", cg.contrast, 0.55f..1.75f, String.format(Locale.US, "%.2fx", cg.contrast)) { v ->
                viewModel.updateColorGrading { it.copy(contrast = v) }
            }
            ColorMetricSlider("التشبع اللوني", cg.saturation, 0f..2f, String.format(Locale.US, "%.2fx", cg.saturation)) { v ->
                viewModel.updateColorGrading { it.copy(saturation = v) }
            }
            ColorMetricSlider("درجة الحرارة (دافئ/بارد)", cg.temperature, -0.9f..0.9f, String.format(Locale.US, "%+.2f", cg.temperature)) { v ->
                viewModel.updateColorGrading { it.copy(temperature = v) }
            }
            ColorMetricSlider("الصبغة (Tint)", cg.tint, -0.9f..0.9f, String.format(Locale.US, "%+.2f", cg.tint)) { v ->
                viewModel.updateColorGrading { it.copy(tint = v) }
            }
            ColorMetricSlider("الوضوح والحدة (Clarity)", cg.clarity, 0f..1f, "${(cg.clarity * 100).toInt()}%") { v ->
                viewModel.updateColorGrading { it.copy(clarity = v) }
            }
            ColorMetricSlider("تعتيم الأطراف (Vignette)", cg.vignette, 0f..1f, "${(cg.vignette * 100).toInt()}%") { v ->
                viewModel.updateColorGrading { it.copy(vignette = v) }
            }
        }
    }

    val activeWheel = when (selectedWheelIdx) {
        0 -> cg.shadowsWheel
        1 -> cg.midtonesWheel
        else -> cg.highlightsWheel
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("عجلات تصحيح الألوان الثلاثية (3-Way Wheels)", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("الظلال Shadows", "الدرجات الوسطى", "الإضاءة Highlights").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = selectedWheelIdx == idx,
                        onClick = { selectedWheelIdx = idx },
                        label = { Text(label) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                InteractiveColorWheel(
                    wheel = activeWheel,
                    onChange = { nextWheel ->
                        viewModel.updateColorGrading { cur ->
                            when (selectedWheelIdx) {
                                0 -> cur.copy(shadowsWheel = nextWheel)
                                1 -> cur.copy(midtonesWheel = nextWheel)
                                else -> cur.copy(highlightsWheel = nextWheel)
                            }
                        }
                    },
                    modifier = Modifier.size(116.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LtrContent {
                        Text(
                            "Hue ${activeWheel.hueDeg.toInt()}° • Sat ${(activeWheel.saturation * 100).toInt()}%",
                            style = MonoMetricStyle
                        )
                    }
                    ColorMetricSlider("الرفع (Lift)", activeWheel.lift, -0.35f..0.35f, String.format(Locale.US, "%+.2f", activeWheel.lift)) { lift ->
                        val nextW = activeWheel.copy(lift = lift)
                        viewModel.updateColorGrading { cur ->
                            when (selectedWheelIdx) {
                                0 -> cur.copy(shadowsWheel = nextW)
                                1 -> cur.copy(midtonesWheel = nextW)
                                else -> cur.copy(highlightsWheel = nextW)
                            }
                        }
                    }
                    OutlinedButton(onClick = {
                        viewModel.updateColorGrading { cur ->
                            when (selectedWheelIdx) {
                                0 -> cur.copy(shadowsWheel = ColorWheelValue())
                                1 -> cur.copy(midtonesWheel = ColorWheelValue())
                                else -> cur.copy(highlightsWheel = ColorWheelValue())
                            }
                        }
                    }) {
                        Text("تصفير العجلة")
                    }
                }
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
                Text("فلاتر السينما (.cube 3D LUTs)", style = MaterialTheme.typography.titleSmall)
                FilledTonalButton(onClick = onImportCubeLut, modifier = Modifier.testTag("import_cube_lut_btn")) {
                    Icon(Icons.Rounded.Filter, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استيراد .cube")
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "" to "بدون LUT",
                    "TEAL_ORANGE" to "Teal & Orange",
                    "WARM_VINTAGE" to "كلاسيكي دافئ",
                    "NORDIC_NOIR" to "نوار بارد",
                    "CYBER_NEON" to "سايبر نيون"
                ).forEach { (id, title) ->
                    FilterChip(
                        selected = cg.customLutRaw.isBlank() && cg.lutPresetId == id,
                        onClick = { viewModel.setLutPreset(id) },
                        label = { Text(title) }
                    )
                }
            }
            if (cg.customLutName.isNotBlank()) {
                Text("LUT المستورد: ${cg.customLutName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (cg.lutPresetId.isNotBlank() || cg.customLutRaw.isNotBlank()) {
                ColorMetricSlider("شدة الـ LUT", cg.lutIntensity, 0f..1f, "${(cg.lutIntensity * 100).toInt()}%") { v ->
                    viewModel.updateColorGrading { it.copy(lutIntensity = v) }
                }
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("العزل اللوني الانتقائي (Color Splash)", style = MaterialTheme.typography.titleSmall)
                }
                Switch(
                    checked = cg.colorSplashEnabled,
                    onCheckedChange = { on -> viewModel.updateColorGrading { it.copy(colorSplashEnabled = on) } }
                )
            }
            if (cg.colorSplashEnabled) {
                ColorMetricSlider("الدرجة اللونية المعزولة (Hue)", cg.colorSplashHueDeg, 0f..360f, "${cg.colorSplashHueDeg.toInt()}°") { v ->
                    viewModel.updateColorGrading { it.copy(colorSplashHueDeg = v) }
                }
                ColorMetricSlider("نطاق التسامح", cg.colorSplashTolerance, 8f..75f, "${cg.colorSplashTolerance.toInt()}°") { v ->
                    viewModel.updateColorGrading { it.copy(colorSplashTolerance = v) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("التلوين الثنائي السينمائي (Duotone)", style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = cg.duotoneEnabled,
                    onCheckedChange = { on -> viewModel.updateColorGrading { it.copy(duotoneEnabled = on) } }
                )
            }
            if (cg.duotoneEnabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple("أزرق × ذهبي", 0xFF141B4DL, 0xFFFFB703L),
                        Triple("أرجواني × فيروزي", 0xFF3A0CA3L, 0xFF4CC9F0L),
                        Triple("نبيذي × عاجي", 0xFF590D22L, 0xFFFFCCD5L)
                    ).forEach { (label, shadowRgb, hiRgb) ->
                        FilterChip(
                            selected = cg.duotoneShadowRgb == shadowRgb && cg.duotoneHighlightRgb == hiRgb,
                            onClick = {
                                viewModel.updateColorGrading {
                                    it.copy(duotoneShadowRgb = shadowRgb, duotoneHighlightRgb = hiRgb)
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    }
}
