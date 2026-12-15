package com.example.feature.thumbnailstudio

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.ui.LtrContent
import com.example.core.ui.SectionHeader
import com.example.data.model.AnimatedWebpStickerSpec
import com.example.data.model.GifExportConfig
import com.example.service.VidyohatekLiveWallpaperService
import java.util.Locale

@Composable
fun GifAndWebpTab(
    state: ThumbnailGifWallpaperUiState,
    onUpdateGifConfig: ((GifExportConfig) -> GifExportConfig) -> Unit,
    onExportGif: () -> Unit,
    onUpdateWebpSpec: ((AnimatedWebpStickerSpec) -> AnimatedWebpStickerSpec) -> Unit,
    onExportWebp: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "محرر GIF المتقدم (معالجة ألوان Dithering)",
            subtitle = "تحكم في السرعة، العكس، معدل الإطارات وتوزيع Floyd-Steinberg"
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LtrContent {
                    Text(
                        text = "Speed: ${String.format(Locale.US, "%.2f", state.gifConfig.speedMultiplier)}x • FPS: ${state.gifConfig.fps} • Width: ${state.gifConfig.widthPx}px",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Text("سرعة التشغيل:")
                Slider(
                    value = state.gifConfig.speedMultiplier,
                    onValueChange = { s -> onUpdateGifConfig { it.copy(speedMultiplier = s) } },
                    valueRange = 0.5f..3.0f
                )
                Text("معدل الإطارات (FPS: ${state.gifConfig.fps}):")
                Slider(
                    value = state.gifConfig.fps.toFloat(),
                    onValueChange = { f -> onUpdateGifConfig { it.copy(fps = f.toInt()) } },
                    valueRange = 6f..24f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تشغيل عكسي (Reverse GIF)")
                    Switch(
                        checked = state.gifConfig.reverse,
                        onCheckedChange = { r -> onUpdateGifConfig { it.copy(reverse = r) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("معالجة ألوان Floyd-Steinberg Dithering")
                    Switch(
                        checked = state.gifConfig.floydSteinbergDither,
                        onCheckedChange = { d -> onUpdateGifConfig { it.copy(floydSteinbergDither = d) } }
                    )
                }
                Button(
                    onClick = onExportGif,
                    enabled = !state.isBusy && state.sourceVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("export_adv_gif_btn")
                ) {
                    Icon(Icons.Rounded.GifBox, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تصدير GIF متقدم")
                }
            }
        }

        SectionHeader(
            title = "صانع ملصقات WebP المتحركة (512×512)",
            subtitle = "حاوية RIFF VP8X ANIM قياسية متوافقة مع واتساب وتيليجرام (≤500KB)"
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("معدل الإطارات: ${state.webpSpec.fps} FPS • الجودة: ${state.webpSpec.quality}%")
                Slider(
                    value = state.webpSpec.fps.toFloat(),
                    onValueChange = { f -> onUpdateWebpSpec { it.copy(fps = f.toInt()) } },
                    valueRange = 8f..18f
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تشغيل عكسي للملصق")
                    Switch(
                        checked = state.webpSpec.reverse,
                        onCheckedChange = { r -> onUpdateWebpSpec { it.copy(reverse = r) } }
                    )
                }
                FilledTonalButton(
                    onClick = onExportWebp,
                    enabled = !state.isBusy && state.sourceVideoUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("export_webp_sticker_btn")
                ) {
                    Icon(Icons.Rounded.StickyNote2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("صناعة ملصق WebP متحرك 512×512")
                }
            }
        }
    }
}

@Composable
fun LiveWallpaperTab(
    state: ThumbnailGifWallpaperUiState,
    onSaveWallpaperConfig: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "خلفية الفيديو الحية (Live Wallpaper Service)",
            subtitle = "تعيين أي فيديو كخلفية حية صامتة عالية السلاسة للشاشة الرئيسية"
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (state.wallpaperUri.isBlank()) "اختر فيديو أولاً من الأعلى أو استخدم الفيديو الحالي" else "مسار الخلفية المحفوظ: ${state.wallpaperUri.takeLast(42)}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("كتم الصوت تلقائياً (موصى به للبطارية)")
                    Switch(
                        checked = state.wallpaperMuted,
                        onCheckedChange = { muted ->
                            onSaveWallpaperConfig(state.wallpaperUri.ifBlank { state.sourceVideoUri }, muted)
                        }
                    )
                }
                OutlinedButton(
                    onClick = {
                        onSaveWallpaperConfig(state.sourceVideoUri.ifBlank { state.wallpaperUri }, state.wallpaperMuted)
                    },
                    enabled = state.sourceVideoUri.isNotBlank() || state.wallpaperUri.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("save_live_wallpaper_btn")
                ) {
                    Text("حفظ الفيديو المختار للخلفية الحية")
                }
                Button(
                    onClick = {
                        val uri = state.sourceVideoUri.ifBlank { state.wallpaperUri }
                        if (uri.isNotBlank()) onSaveWallpaperConfig(uri, state.wallpaperMuted)
                        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                            putExtra(
                                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                ComponentName(context, VidyohatekLiveWallpaperService::class.java)
                            )
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching { context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("apply_live_wallpaper_btn")
                ) {
                    Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تعيين كخلفية حية للنظام الآن")
                }
            }
        }
    }
}
