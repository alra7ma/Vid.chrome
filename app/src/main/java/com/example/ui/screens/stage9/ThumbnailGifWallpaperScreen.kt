package com.example.ui.screens.stage9

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.LtrContent
import com.example.data.stage9.ThumbnailLayoutMode
import com.example.service.VidyohatekLiveWallpaperService
import com.example.ui.components.SectionHeader

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThumbnailGifWallpaperScreen(
    viewModel: ThumbnailGifWallpaperViewModel,
    initialVideoUri: String = "",
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSourceVideo(uri.toString(), uri.lastPathSegment ?: "فيديو")
    }

    val splitSecondPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSecondaryVideo(uri.toString())
    }

    LaunchedEffect(initialVideoUri) {
        if (initialVideoUri.isNotBlank() && state.sourceVideoUri.isBlank()) {
            viewModel.setSourceVideo(initialVideoUri)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("استوديو المصغرات وGIF والخلفية الحية") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("thumb_studio_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = state.selectedTab) {
                Tab(
                    selected = state.selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    text = { Text("مصغرات 16:9") },
                    modifier = Modifier.testTag("stage9_tab_thumbnail")
                )
                Tab(
                    selected = state.selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    text = { Text("GIF وملصق WebP") },
                    modifier = Modifier.testTag("stage9_tab_gif_webp")
                )
                Tab(
                    selected = state.selectedTab == 2,
                    onClick = { viewModel.selectTab(2) },
                    text = { Text("خلفية الفيديو الحية") },
                    modifier = Modifier.testTag("stage9_tab_wallpaper")
                )
            }

            if (state.isBusy) {
                LinearProgressIndicator(
                    progress = { (state.progressPct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = state.busyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.sourceVideoTitle.ifBlank { "اختر فيديو للبدء" },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (state.sourceVideoUri.isBlank()) "اضغط لاختيار مقطع للمصغرة أو GIF أو الخلفية" else "تم التحميل وجاهز للتخصيص",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                },
                                modifier = Modifier.testTag("thumb_pick_video_btn")
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("اختيار فيديو")
                            }
                        }
                    }
                }

                when (state.selectedTab) {
                    0 -> {
                        // TAB 0: 16:9 Thumbnail Studio (ML Kit Smiling + Palette API + Standard/Split/Phone Mockup + QR)
                        item {
                            SectionHeader(
                                title = "معاينة الصورة المصغرة (1280×720 — 16:9)",
                                subtitle = "نص عربي، QR، لوحة Palette API، شاشة مقسومة وإطار هاتف"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF0B1120)),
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
                        }

                        item {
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
                                                onClick = {
                                                    viewModel.updateDesignSpec { it.copy(layoutMode = mode) }
                                                },
                                                label = { Text(mode.labelAr) }
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = viewModel::findBestSmilingFrames,
                                            enabled = !state.isBusy && state.sourceVideoUri.isNotBlank(),
                                            modifier = Modifier.weight(1f).testTag("thumb_smiling_picker_btn")
                                        ) {
                                            Icon(Icons.Rounded.SentimentVerySatisfied, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("أفضل لقطة مبتسمة ML Kit")
                                        }
                                        if (state.designSpec.layoutMode == ThumbnailLayoutMode.SPLIT_SCREEN) {
                                            OutlinedButton(
                                                onClick = {
                                                    splitSecondPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("إطار القسم الثاني")
                                            }
                                        }
                                    }

                                    if (state.smilingCandidates.isNotEmpty()) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(state.smilingCandidates) { cand ->
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier.clickable { viewModel.applySmilingFrameCandidate(cand) }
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
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            listOf(sw.vibrantInt, sw.dominantInt, sw.darkVibrantInt, 0xFFF59E0BL.toInt(), 0xFF00E5A3L.toInt()).forEach { col ->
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
                                                        .clickable {
                                                            viewModel.updateDesignSpec { it.copy(accentColorInt = col) }
                                                        }
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = state.designSpec.headlineAr,
                                        onValueChange = { v -> viewModel.updateDesignSpec { it.copy(headlineAr = v) } },
                                        label = { Text("العنوان الرئيسي العريض") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = state.designSpec.subheadAr,
                                        onValueChange = { v -> viewModel.updateDesignSpec { it.copy(subheadAr = v) } },
                                        label = { Text("العنوان الفرعي") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = state.designSpec.badgeText,
                                            onValueChange = { v -> viewModel.updateDesignSpec { it.copy(badgeText = v) } },
                                            label = { Text("الشارة") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = state.designSpec.qrPayload,
                                            onValueChange = { v -> viewModel.updateDesignSpec { it.copy(qrPayload = v) } },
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
                                            onCheckedChange = { c -> viewModel.updateDesignSpec { it.copy(useCairoFont = c) } }
                                        )
                                    }
                                    Button(
                                        onClick = viewModel::saveThumbnail16x9,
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

                    1 -> {
                        // TAB 1: Advanced GIF Editor + 512x512 Animated WebP Stickers
                        item {
                            SectionHeader(
                                title = "محرر GIF المتقدم (معالجة ألوان Dithering)",
                                subtitle = "تحكم في السرعة، العكس، معدل الإطارات وتوزيع Floyd-Steinberg"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LtrContent {
                                        Text(
                                            text = "Speed: ${String.format(java.util.Locale.US, "%.2f", state.gifConfig.speedMultiplier)}x • FPS: ${state.gifConfig.fps} • Width: ${state.gifConfig.widthPx}px",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    Text("سرعة التشغيل:")
                                    Slider(
                                        value = state.gifConfig.speedMultiplier,
                                        onValueChange = { s -> viewModel.updateGifConfig { it.copy(speedMultiplier = s) } },
                                        valueRange = 0.5f..3.0f
                                    )
                                    Text("معدل الإطارات (FPS: ${state.gifConfig.fps}):")
                                    Slider(
                                        value = state.gifConfig.fps.toFloat(),
                                        onValueChange = { f -> viewModel.updateGifConfig { it.copy(fps = f.toInt()) } },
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
                                            onCheckedChange = { r -> viewModel.updateGifConfig { it.copy(reverse = r) } }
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
                                            onCheckedChange = { d -> viewModel.updateGifConfig { it.copy(floydSteinbergDither = d) } }
                                        )
                                    }
                                    Button(
                                        onClick = viewModel::exportAdvancedGif,
                                        enabled = !state.isBusy && state.sourceVideoUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("export_adv_gif_btn")
                                    ) {
                                        Icon(Icons.Rounded.GifBox, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("تصدير GIF متقدم")
                                    }
                                }
                            }
                        }

                        item {
                            SectionHeader(
                                title = "صانع ملصقات WebP المتحركة (512×512)",
                                subtitle = "حاوية RIFF VP8X ANIM قياسية متوافقة مع واتساب وتيليجرام (≤500KB)"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("معدل الإطارات: ${state.webpSpec.fps} FPS • الجودة: ${state.webpSpec.quality}%")
                                    Slider(
                                        value = state.webpSpec.fps.toFloat(),
                                        onValueChange = { f -> viewModel.updateWebpSpec { it.copy(fps = f.toInt()) } },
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
                                            onCheckedChange = { r -> viewModel.updateWebpSpec { it.copy(reverse = r) } }
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = viewModel::exportAnimatedWebpSticker,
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

                    2 -> {
                        // TAB 2: Video Live Wallpaper Service
                        item {
                            SectionHeader(
                                title = "خلفية الفيديو الحية (Live Wallpaper Service)",
                                subtitle = "تعيين أي فيديو كخلفية حية صامتة عالية السلاسة للشاشة الرئيسية"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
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
                                                val uri = state.wallpaperUri.ifBlank { state.sourceVideoUri }
                                                viewModel.saveLiveWallpaperConfig(uri, muted)
                                            }
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val uri = state.sourceVideoUri.ifBlank { state.wallpaperUri }
                                            viewModel.saveLiveWallpaperConfig(uri, state.wallpaperMuted)
                                        },
                                        enabled = state.sourceVideoUri.isNotBlank() || state.wallpaperUri.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth().testTag("save_live_wallpaper_btn")
                                    ) {
                                        Text("حفظ الفيديو المختار للخلفية الحية")
                                    }
                                    Button(
                                        onClick = {
                                            val uri = state.sourceVideoUri.ifBlank { state.wallpaperUri }
                                            if (uri.isNotBlank()) {
                                                viewModel.saveLiveWallpaperConfig(uri, state.wallpaperMuted)
                                            }
                                            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                                putExtra(
                                                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                                    ComponentName(context, VidyohatekLiveWallpaperService::class.java)
                                                )
                                            }
                                            runCatching { context.startActivity(intent) }.onFailure {
                                                runCatching {
                                                    context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                                                }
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
                }
            }
        }
    }
}
