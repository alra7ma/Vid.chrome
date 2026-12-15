package com.example.feature.autocreation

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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.CollageGridLayout
import com.example.data.model.EditorAspectRatio
import com.example.data.model.ReelsTemplateStyle
import com.example.data.model.SlideshowTransitionType
import kotlin.math.roundToInt

@Composable
internal fun GlobalCreationStyleCard(
    state: AutoCreationUiState,
    onSelectRatio: (EditorAspectRatio) -> Unit,
    onSelectTemplate: (ReelsTemplateStyle) -> Unit,
    onPickMusic: () -> Unit,
    onClearMusic: () -> Unit,
    onAnalyzeBeats: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("المقاس والقالب والموسيقى الخلفية", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ratios = listOf(EditorAspectRatio.RATIO_9_16, EditorAspectRatio.RATIO_16_9, EditorAspectRatio.RATIO_1_1, EditorAspectRatio.RATIO_4_5)
                items(ratios) { ratio ->
                    FilterChip(
                        selected = state.aspectRatio == ratio,
                        onClick = { onSelectRatio(ratio) },
                        label = { LtrContent { Text(ratio.labelAr) } }
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ReelsTemplateStyle.entries) { tpl ->
                    FilterChip(
                        selected = state.reelsTemplate == tpl,
                        onClick = { onSelectTemplate(tpl) },
                        label = { Text(tpl.labelAr) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(onClick = onPickMusic, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.musicLabel.isBlank()) "إضافة موسيقى" else state.musicLabel, maxLines = 1)
                }
                if (state.musicUriString.isNotBlank()) {
                    FilledTonalButton(
                        onClick = onAnalyzeBeats,
                        enabled = !state.isBusy,
                        modifier = Modifier.testTag("beat_sync_button")
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("مزامنة الإيقاع")
                    }
                    IconButton(onClick = onClearMusic) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "إزالة الموسيقى")
                    }
                }
            }
            state.beatAnalysis?.let { beats ->
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("تمت مزامنة الشرائح مع الإيقاع", style = MaterialTheme.typography.labelMedium)
                        LtrContent {
                            Text("${beats.detectedBpm} BPM • ${beats.energyPeaksCount} beats", style = MonoMetricStyle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SlideshowAndCollageSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onAddPhotos: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
                        Text("صانع الفيديو من الصور (${state.slides.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    FilledTonalButton(onClick = onAddPhotos, modifier = Modifier.testTag("slideshow_add_photos_button")) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إضافة صور")
                    }
                }

                Text("نوع الانتقال بين الصور:", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowTransitionType.entries) { tr ->
                        FilterChip(
                            selected = state.transition == tr,
                            onClick = { viewModel.setTransition(tr) },
                            label = { Text(tr.labelAr) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("مدة كل شريحة:", style = MaterialTheme.typography.bodyMedium)
                    LtrContent { Text("${String.format(java.util.Locale.US, "%.1f", state.globalSlideDurationMs / 1000f)}s", style = MonoMetricStyle) }
                }
                Slider(
                    value = state.globalSlideDurationMs.toFloat(),
                    onValueChange = { viewModel.setGlobalSlideDurationMs(it.toLong()) },
                    valueRange = 900f..5500f
                )

                state.slides.forEachIndexed { idx, slide ->
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AsyncImage(
                                model = slide.imageUri,
                                contentDescription = "شريحة ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                LtrContent {
                                    Text("#${idx + 1} • ${slide.durationMs}ms", style = MonoMetricStyle)
                                }
                                OutlinedTextField(
                                    value = slide.caption,
                                    onValueChange = { viewModel.updateSlideCaption(slide.id, it) },
                                    placeholder = { Text("نص الشريحة (اختياري)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Column {
                                IconButton(onClick = { viewModel.moveSlideUp(idx) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.ArrowUpward, "أعلى", modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { viewModel.moveSlideDown(idx) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.ArrowDownward, "أسفل", modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { viewModel.removeSlide(slide.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, "حذف الشريحة")
                            }
                        }
                    }
                }

                Button(
                    onClick = viewModel::generateSlideshow,
                    enabled = state.slides.isNotEmpty() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_slideshow_button")
                ) {
                    Icon(Icons.Rounded.MovieCreation, null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("توليد فيديو الشرائح MP4")
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.GridView, null, tint = MaterialTheme.colorScheme.secondary)
                    Text("شبكة تجميع الصور المتحركة (Collage Grid)", style = MaterialTheme.typography.titleMedium)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CollageGridLayout.entries) { lay ->
                        FilterChip(
                            selected = state.collageLayout == lay,
                            onClick = { viewModel.setCollageLayout(lay) },
                            label = { Text(lay.labelAr) }
                        )
                    }
                }
                OutlinedTextField(
                    value = state.collageTitle,
                    onValueChange = viewModel::setCollageTitle,
                    label = { Text("عنوان الكولاج (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = viewModel::generateCollageGrid,
                    enabled = state.slides.isNotEmpty() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_collage_button")
                ) {
                    Text("إنشاء فيديو كولاج متحرك")
                }
            }
        }
    }
}

@Composable
internal fun AutoFolderHighlightSection(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onPickFolder: () -> Unit,
    onPickVideos: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.tertiary)
                Text("الملخص التلقائي من مجلد كامل", style = MaterialTheme.typography.titleMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onPickFolder,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("highlight_pick_folder_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("فحص مجلد كامل")
                }
                OutlinedButton(
                    onClick = onPickVideos,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("اختيار مقاطع")
                }
            }

            if (state.highlightFolderLabel.isNotBlank()) {
                Text(
                    "المصدر: ${state.highlightFolderLabel} • لقطات مخططة: ${state.highlightPlan.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("المدة المستهدفة للملخص:", style = MaterialTheme.typography.bodyMedium)
                LtrContent { Text("${state.highlightTargetSec} sec", style = MonoMetricStyle) }
            }
            Slider(
                value = state.highlightTargetSec.toFloat(),
                onValueChange = { viewModel.setHighlightTargetSec(it.roundToInt()) },
                valueRange = 15f..60f
            )

            Button(
                onClick = viewModel::exportHighlightReel,
                enabled = state.highlightPlan.isNotEmpty() && !state.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_highlight_reel_button")
            ) {
                Text("توليد وتصدير الملخص التلقائي")
            }
        }
    }
}
