package com.example.feature.player

import android.app.Activity
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.theme.MonoMetricStyle
import com.example.core.theme.NightEyeComfortTint
import com.example.core.ui.LtrContent
import com.example.core.ui.PlayerWindowHelper
import com.example.core.util.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun PlayerVideoViewport(
    state: PlayerUiState,
    exoPlayer: ExoPlayer,
    containerWidthPx: Float,
    activity: Activity?,
    zoomScale: Float,
    panX: Float,
    panY: Float,
    scope: CoroutineScope,
    onToggleControls: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onGestureHud: (String?) -> Unit,
    onTransform: (Float, Float, Float) -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                if (!state.isTouchLocked && !state.isKidsLocked) {
                    detectTapGestures(
                        onTap = { onToggleControls() },
                        onDoubleTap = { offset ->
                            val isRight = offset.x > containerWidthPx / 2f
                            onSeekBy(if (isRight) 10_000L else -10_000L)
                            scope.launch { onGestureHud(if (isRight) "+10 ث" else "-10 ث"); delay(900); onGestureHud(null) }
                        }
                    )
                }
            }
            .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                if (!state.isTouchLocked && !state.isKidsLocked) {
                    detectDragGestures(onDragEnd = { scope.launch { delay(600); onGestureHud(null) } }) { change, dragAmount ->
                        change.consume()
                        val isLeftHalf = change.position.x < containerWidthPx / 2f
                        val deltaRatio = -dragAmount.y / 500f
                        if (isLeftHalf && activity != null) {
                            val pct = PlayerWindowHelper.adjustWindowBrightness(activity, deltaRatio)
                            onGestureHud("السطوع: $pct%")
                        } else if (!isLeftHalf && kotlin.math.abs(dragAmount.y) > 4f) {
                            val pct = PlayerWindowHelper.adjustMediaVolume(context, deltaRatio)
                            onGestureHud("الصوت: $pct%")
                        }
                    }
                }
            }
            .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                if (!state.isTouchLocked && !state.isKidsLocked) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (zoomScale * zoom).coerceIn(1f, 3f)
                        if (nextScale > 1.02f) onTransform(nextScale, panX + pan.x, panY + pan.y) else onTransform(nextScale, 0f, 0f)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (state.audioOnlyMode) {
            AudioOnlyPlaceholder(title = state.currentTitle)
        } else {
            val aspectModifier = if (state.aspectMode == AspectMode.RATIO_16_9) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
                update = { pv ->
                    pv.player = exoPlayer
                    pv.resizeMode = when (state.aspectMode) {
                        AspectMode.FIT, AspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val cm = ColorMatrix().apply { setSaturation(state.colorSaturation) }
                        val c = state.colorContrast; val b = state.colorBrightness * 255f
                        cm.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, b, 0f, c, 0f, 0f, b, 0f, 0f, c, 0f, b, 0f, 0f, 0f, 1f, 0f)))
                        pv.setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)))
                    }
                },
                modifier = aspectModifier.graphicsLayer {
                    scaleX = zoomScale * (if (state.isFlippedHorizontal) -1f else 1f)
                    scaleY = zoomScale; translationX = panX; translationY = panY
                }
            )
        }
        if (state.nightEyeComfortEnabled) Box(modifier = Modifier.fillMaxSize().background(NightEyeComfortTint))
        content()
    }
}

@Composable
private fun AudioOnlyPlaceholder(title: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(24.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(110.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(54.dp))
            }
        }
        Text("وضع الصوت فقط لتوفير البطارية", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(title, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
    }
}

@Composable
fun BoxScope.PlayerSubtitlesAndLocksOverlay(
    state: PlayerUiState,
    controlsVisible: Boolean,
    isInPictureInPicture: Boolean,
    gestureHudText: String?,
    kidsUnlockProgress: Float,
    scope: CoroutineScope,
    onKidsUnlockProgress: (Float) -> Unit,
    onUnlockKids: () -> Unit,
    onToggleTouchLock: () -> Unit
) {
    if (!isInPictureInPicture && (state.activePrimaryText != null || state.activeSecondaryText != null)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (controlsVisible) 168.dp else 32.dp, start = 20.dp, end = 20.dp)
        ) {
            state.activePrimaryText?.let { line1 ->
                Surface(shape = RoundedCornerShape(10.dp), color = Color.Black.copy(alpha = 0.72f)) {
                    Text(line1, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            state.activeSecondaryText?.let { line2 ->
                Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.6f)) {
                    Text(line2, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
    }
    gestureHudText?.let { hud ->
        Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.78f), modifier = Modifier.align(Alignment.Center)) {
            Text(hud, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
    if ((state.isTouchLocked || state.isKidsLocked) && !isInPictureInPicture) {
        Box(modifier = Modifier.align(Alignment.TopStart).padding(16.dp)) {
            if (state.isKidsLocked) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.75f),
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            val job = scope.launch {
                                for (i in 1..20) { delay(100L); onKidsUnlockProgress(i / 20f) }
                                onUnlockKids(); onKidsUnlockProgress(0f)
                            }
                            tryAwaitRelease(); job.cancel(); onKidsUnlockProgress(0f)
                        })
                    }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(progress = { kidsUnlockProgress }, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            Icon(Icons.Rounded.ChildCare, contentDescription = "قفل الأطفال", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        Text("اضغط مطولاً لفك قفل الأطفال", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }
            } else {
                IconButton(onClick = onToggleTouchLock, modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.7f))) {
                    Icon(Icons.Rounded.Lock, contentDescription = "فك قفل اللمس", tint = Color.White)
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.PlayerControlsOverlay(
    state: PlayerUiState,
    visible: Boolean,
    isScrubbing: Boolean,
    scrubSliderMs: Float,
    viewModel: VideoPlayerViewModel,
    onEnterPip: () -> Unit,
    onOpenDlnaCast: (String, String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onOpenVideoDoctor: (String) -> Unit,
    onBack: () -> Unit,
    onOpenSheet: (PlayerSheetType) -> Unit,
    onScrubChange: (Boolean, Float) -> Unit
) {
    AnimatedVisibility(visible = visible, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.currentTitle, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LtrContent {
                        Text("${state.playbackSpeed}x • ${state.aspectMode.labelAr}" + if (state.isAbLoopEnabled) " • A-B" else "", style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(onClick = { onOpenDlnaCast(state.currentUri, state.currentTitle) }, modifier = Modifier.testTag("player_dlna_cast_button")) {
                    Icon(Icons.Rounded.Cast, contentDescription = "البث للتلفاز DLNA", tint = Color.White)
                }
                IconButton(onClick = onEnterPip, modifier = Modifier.testTag("player_pip_button")) {
                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "نافذة عائمة PiP", tint = Color.White)
                }
            }

            Row(modifier = Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = viewModel::playPrevious, modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "السابق", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = viewModel::togglePlayPause, modifier = Modifier.size(68.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).testTag("player_play_pause_button")) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (state.isPlaying) "إيقاف مؤقت" else "تشغيل", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = viewModel::playNext, modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "التالي", tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                state.scrubPreviewMs?.let { previewMs ->
                    Surface(shape = RoundedCornerShape(12.dp), color = Color.Black.copy(alpha = 0.85f), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                            state.scrubPreviewBitmap?.let { bmp ->
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "معاينة اللقطة", contentScale = ContentScale.Crop, modifier = Modifier.size(width = 148.dp, height = 84.dp).clip(RoundedCornerShape(8.dp)))
                            }
                            LtrContent { Text(FormatUtils.formatDuration(previewMs), style = MonoMetricStyle, color = Color.White) }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                val duration = state.durationMs.coerceAtLeast(1L).toFloat()
                val sliderVal = if (isScrubbing) scrubSliderMs else state.positionMs.toFloat()
                LtrContent {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(FormatUtils.formatDuration(sliderVal.toLong()), style = MonoMetricStyle, color = Color.White)
                        Slider(
                            value = sliderVal.coerceIn(0f, duration),
                            onValueChange = { v -> onScrubChange(true, v); viewModel.requestScrubPreview(v.toLong()) },
                            onValueChangeFinished = { onScrubChange(false, scrubSliderMs); viewModel.seekTo(scrubSliderMs.toLong()); viewModel.clearScrubPreview() },
                            valueRange = 0f..duration,
                            modifier = Modifier.weight(1f)
                        )
                        Text(FormatUtils.formatDuration(state.durationMs), style = MonoMetricStyle, color = Color.White.copy(alpha = 0.8f))
                    }
                }
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlayerActionPill(Icons.Rounded.GraphicEq, "صوت/EQ") { onOpenSheet(PlayerSheetType.AUDIO_EQ) }
                    PlayerActionPill(Icons.Rounded.Subtitles, "الترجمة") { onOpenSheet(PlayerSheetType.SUBTITLES_TRANSCRIPT) }
                    PlayerActionPill(Icons.Rounded.School, "مذاكرة/A-B") { onOpenSheet(PlayerSheetType.STUDY_AB_EXPORT) }
                    PlayerActionPill(Icons.Rounded.ContentCut, "قص 15ث") { viewModel.exportInstantClip(15) }
                    PlayerActionPill(Icons.Rounded.GifBox, "GIF") { viewModel.exportInstantGif() }
                    PlayerActionPill(Icons.Rounded.Palette, "ألوان") { onOpenSheet(PlayerSheetType.COLORS_PALETTE) }
                    PlayerActionPill(Icons.Rounded.PlaylistPlay, "قائمة/نوم") { onOpenSheet(PlayerSheetType.PLAYLIST_SLEEP) }
                    PlayerActionPill(Icons.Rounded.Headphones, if (state.audioOnlyMode) "فيديو" else "صوت فقط") { viewModel.toggleAudioOnlyMode() }
                    PlayerActionPill(Icons.Rounded.AspectRatio, state.aspectMode.name) { viewModel.cycleAspectMode() }
                    PlayerActionPill(Icons.Rounded.Flip, "قلب") { viewModel.toggleFlipHorizontal() }
                    PlayerActionPill(Icons.Rounded.ScreenRotation, "تدوير") { viewModel.toggleLandscapePreferred() }
                    PlayerActionPill(Icons.Rounded.LockOpen, "قفل") { viewModel.toggleTouchLock() }
                    PlayerActionPill(Icons.Rounded.ChildCare, "أطفال") { viewModel.setKidsLock(true) }
                    if (state.currentUri.isNotBlank()) {
                        PlayerActionPill(Icons.Rounded.MovieCreation, "مونتاج") { onOpenEditor(state.currentUri) }
                        PlayerActionPill(Icons.Rounded.MedicalServices, "طبيب") { onOpenVideoDoctor(state.currentUri) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerActionPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.14f), modifier = Modifier.clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}
