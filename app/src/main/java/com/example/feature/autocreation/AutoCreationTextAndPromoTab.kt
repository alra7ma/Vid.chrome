package com.example.feature.autocreation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.local.stage8.CanvasVideoCreationEngine
import com.example.data.model.OverlayBgTheme
import com.example.data.model.OverlayGeneratorMode
import kotlin.math.roundToInt

@Composable
internal fun TextToVideoAndPromoSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onPickPromoImages: () -> Unit
) {
    val cardCountPreview = remember(state.textScript) {
        CanvasVideoCreationEngine.splitScriptIntoCards(state.textScript).size
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.TextFields, null, tint = MaterialTheme.colorScheme.primary)
                    Text("محوّل النصوص والمقالات إلى ريلز ($cardCountPreview شرائح)", style = MaterialTheme.typography.titleMedium)
                }
                OutlinedTextField(
                    value = state.textTitle,
                    onValueChange = viewModel::setTextTitle,
                    label = { Text("عنوان الريلز") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.textScript,
                    onValueChange = viewModel::setTextScript,
                    label = { Text("النص أو المقال (كل جملة/سطر يصبح شريحة متزامنة)") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("text_to_video_script_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تعليق صوتي تلقائي (TTS)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.textUseTts, onCheckedChange = viewModel::setTextUseTts)
                }
                Button(
                    onClick = viewModel::generateTextToVideoReels,
                    enabled = state.textScript.isNotBlank() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_text_reels_button")
                ) {
                    Text("صناعة فيديو الريلز من النص")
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Campaign, null, tint = MaterialTheme.colorScheme.secondary)
                        Text("صانع الملخص التشويقي والبرومو", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(onClick = onPickPromoImages) {
                        Text("صور (${state.slides.size})")
                    }
                }
                OutlinedTextField(
                    value = state.promoBadge,
                    onValueChange = viewModel::setPromoBadge,
                    label = { Text("شارة العرض") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.promoHeadline,
                    onValueChange = viewModel::setPromoHeadline,
                    label = { Text("العنوان التشويقي الرئيسي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.promoCta,
                    onValueChange = viewModel::setPromoCta,
                    label = { Text("نص زر الدعوة للإجراء (CTA)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = viewModel::generateFastPromo,
                    enabled = state.promoHeadline.isNotBlank() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_fast_promo_button")
                ) {
                    Text("إنتاج البرومو السريع MP4")
                }
            }
        }
    }
}

@Composable
internal fun ProgressAndCountdownSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.tertiary)
                Text("مولد أشرطة التقدم والعدادات التنازلية", style = MaterialTheme.typography.titleMedium)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OverlayGeneratorMode.entries) { m ->
                    FilterChip(
                        selected = state.overlayMode == m,
                        onClick = { viewModel.setOverlayMode(m) },
                        label = { Text(m.labelAr) }
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OverlayBgTheme.entries) { bg ->
                    FilterChip(
                        selected = state.overlayBgTheme == bg,
                        onClick = { viewModel.setOverlayBgTheme(bg) },
                        label = { Text(bg.labelAr) }
                    )
                }
            }
            if (state.overlayMode == OverlayGeneratorMode.PROGRESS_BAR_LINEAR || state.overlayMode == OverlayGeneratorMode.PROGRESS_CIRCLE_RING) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("المدة:", style = MaterialTheme.typography.bodyMedium)
                    LtrContent { Text("${state.overlayDurationSec} sec", style = MonoMetricStyle) }
                }
                Slider(
                    value = state.overlayDurationSec.toFloat(),
                    onValueChange = { viewModel.setOverlayDurationSec(it.roundToInt()) },
                    valueRange = 3f..45f
                )
            }
            Button(
                onClick = viewModel::generateProgressOrCountdownOverlay,
                enabled = !state.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("generate_overlay_timer_button")
            ) {
                Text("توليد وحفظ ملف العداد / شريط التقدم")
            }
        }
    }
}
