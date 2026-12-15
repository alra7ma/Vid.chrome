package com.example.feature.thumbnailstudio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.core.theme.HudThumbnailBg
import com.example.core.ui.SectionHeader
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.ThumbnailDesignSpec
import com.example.data.model.ThumbnailLayoutMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThumbnailCreatorTab(
    state: ThumbnailGifWallpaperUiState,
    onPickSplitSecondVideo: () -> Unit,
    onFindBestSmiling: () -> Unit,
    onApplySmilingCandidate: (SmilingFrameCandidate) -> Unit,
    onUpdateDesignSpec: ((ThumbnailDesignSpec) -> ThumbnailDesignSpec) -> Unit,
    onSaveThumbnail: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "معاينة الصورة المصغرة (1280×720 — 16:9)",
            subtitle = "نص عربي، QR، لوحة Palette API، شاشة مقسومة وإطار هاتف"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(HudThumbnailBg),
            contentAlignment = Alignment.Center
        ) {
            val thumb = state.thumbnailPreview
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = "معاينة الصورة المصغرة 16:9",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text("اختر فيديو لتوليد المعاينة الحية", color = Color.White.copy(alpha = 0.7f))
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("نمط التخطيط:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThumbnailLayoutMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.designSpec.layoutMode == mode,
                            onClick = { onUpdateDesignSpec { it.copy(layoutMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onFindBestSmiling,
                        enabled = !state.isBusy && state.sourceVideoUri.isNotBlank(),
                        modifier = Modifier.weight(1f).testTag("thumb_smiling_picker_btn")
                    ) {
                        Icon(Icons.Rounded.SentimentVerySatisfied, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("أفضل لقطة مبتسمة ML Kit")
                    }
                    if (state.designSpec.layoutMode == ThumbnailLayoutMode.SPLIT_SCREEN) {
                        OutlinedButton(onClick = onPickSplitSecondVideo, modifier = Modifier.weight(1f)) {
                            Text("إطار القسم الثاني")
                        }
                    }
                }

                if (state.smilingCandidates.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.smilingCandidates) { cand ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { onApplySmilingCandidate(cand) }
                            ) {
                                Image(
                                    bitmap = cand.thumbnail.asImageBitmap(),
                                    contentDescription = "لقطة مبتسمة",
                                    modifier = Modifier.size(100.dp, 64.dp).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Text("ابتسامة ${(cand.smileScore * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                state.paletteSwatches?.let { sw ->
                    Text("الألوان المستخرجة عبر Palette API:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(sw.vibrantInt, sw.dominantInt, sw.darkVibrantInt, 0xFFF59E0BL.toInt(), 0xFF00E5A3L.toInt()).forEachIndexed { idx, col ->
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { onUpdateDesignSpec { it.copy(accentColorInt = col) } }
                                    .semantics { contentDescription = "لون تمييز المصغرة ${idx + 1}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(col))
                                        .border(
                                            width = if (state.designSpec.accentColorInt == col) 3.dp else 1.dp,
                                            color = Color.White,
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.designSpec.headlineAr,
                    onValueChange = { v -> onUpdateDesignSpec { it.copy(headlineAr = v) } },
                    label = { Text("العنوان الرئيسي العريض") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.designSpec.subheadAr,
                    onValueChange = { v -> onUpdateDesignSpec { it.copy(subheadAr = v) } },
                    label = { Text("العنوان الفرعي") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.designSpec.badgeText,
                        onValueChange = { v -> onUpdateDesignSpec { it.copy(badgeText = v) } },
                        label = { Text("الشارة") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.designSpec.qrPayload,
                        onValueChange = { v -> onUpdateDesignSpec { it.copy(qrPayload = v) } },
                        label = { Text("رابط QR (اختياري)") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("استخدام خط Cairo (أو Tajawal)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.designSpec.useCairoFont,
                        onCheckedChange = { c -> onUpdateDesignSpec { it.copy(useCairoFont = c) } }
                    )
                }
                Button(
                    onClick = onSaveThumbnail,
                    enabled = !state.isBusy && state.thumbnailPreview != null,
                    modifier = Modifier.fillMaxWidth().testTag("save_thumb_16x9_btn")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("حفظ المصغرة 1280×720 PNG")
                }
            }
        }
    }
}
