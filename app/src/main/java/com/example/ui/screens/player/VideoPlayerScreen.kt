package com.example.ui.screens.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.media.AudioManager
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MovieCreation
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.ui.theme.MonoMetricStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.compose.foundation.layout.PaddingValues

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoPlayerScreen(
    viewModel: VideoPlayerViewModel,
    initialUri: String,
    initialTitle: String,
    isInPictureInPicture: Boolean,
    onEnterPip: () -> Unit,
    onOpenDlnaCast: (String, String) -> Unit,
    onOpenEditor: (String) -> Unit = {},
    onOpenVideoDoctor: (String) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var activeSheet by remember { mutableStateOf(PlayerSheetType.NONE) }
    var controlsVisible by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var kidsUnlockProgress by remember { mutableFloatStateOf(0f) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubSliderMs by remember { mutableFloatStateOf(0f) }

    val primarySubPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.loadPrimarySubtitle(uri)
    }

    val secondarySubPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.loadSecondarySubtitle(uri)
    }

    LaunchedEffect(initialUri) {
        viewModel.loadVideo(initialUri, initialTitle)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    // Apply temporary orientation when toggled
    DisposableEffect(state.isLandscapePreferred) {
        if (activity != null && state.isLandscapePreferred) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else if (activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Block back press while Kids Lock is active
    BackHandler(enabled = state.isKidsLocked) {
        scope.launch {
            gestureHudText = "قفل الأطفال مفعّل — اضغط مطولاً لفك القفل"
            delay(1500)
            gestureHudText = null
        }
    }

    val ambientBase by animateColorAsState(
        targetValue = if (state.ambientLightingEnabled && state.paletteSwatches != null) {
            Color(state.paletteSwatches!!.vibrantInt).copy(alpha = 0.55f)
        } else {
            Color(0xFF06080D)
        },
        label = "ambientColor"
    )
    val ambientSecondary by animateColorAsState(
        targetValue = if (state.ambientLightingEnabled && state.paletteSwatches != null) {
            Color(state.paletteSwatches!!.darkVibrantInt).copy(alpha = 0.85f)
        } else {
            Color.Black
        },
        label = "ambientSecondary"
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(ambientBase, ambientSecondary)))
                .padding(if (isInPictureInPicture) PaddingValues(0.dp) else innerPadding)
        ) {
            val containerWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

            // Video / Audio-Only Surface
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                        if (!state.isTouchLocked && !state.isKidsLocked) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = { offset ->
                                    val isRight = offset.x > containerWidthPx / 2f
                                    // In RTL layout visually right is forward or backward; keep spatial intuition:
                                    // Right side +10s, Left side -10s
                                    viewModel.seekBy(if (isRight) 10_000L else -10_000L)
                                    scope.launch {
                                        gestureHudText = if (isRight) "+10 ث" else "-10 ث"
                                        delay(900)
                                        gestureHudText = null
                                    }
                                }
                            )
                        }
                    }
                    .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                        if (!state.isTouchLocked && !state.isKidsLocked) {
                            detectDragGestures(
                                onDragEnd = {
                                    scope.launch {
                                        delay(600)
                                        gestureHudText = null
                                    }
                                }
                            ) { change, dragAmount ->
                                change.consume()
                                val isLeftHalf = change.position.x < containerWidthPx / 2f
                                val deltaRatio = -dragAmount.y / 500f
                                if (isLeftHalf && activity != null) {
                                    val lp = activity.window.attributes
                                    val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                    val next = (cur + deltaRatio).coerceIn(0.05f, 1f)
                                    lp.screenBrightness = next
                                    activity.window.attributes = lp
                                    gestureHudText = "السطوع: ${(next * 100).toInt()}%"
                                } else {
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (dragAmount.y < -12f) 1 else if (dragAmount.y > 12f) -1 else 0
                                    if (step != 0) {
                                        val nextVol = (curVol + step).coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        gestureHudText = "الصوت: ${((nextVol.toFloat() / maxVol) * 100).toInt()}%"
                                    }
                                }
                            }
                        }
                    }
                    .pointerInput(state.isTouchLocked, state.isKidsLocked) {
                        if (!state.isTouchLocked && !state.isKidsLocked) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (zoomScale * zoom).coerceIn(1f, 3f)
                                zoomScale = nextScale
                                if (nextScale > 1.02f) {
                                    panX += pan.x
                                    panY += pan.y
                                } else {
                                    panX = 0f
                                    panY = 0f
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (state.audioOnlyMode) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(110.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(54.dp)
                                )
                            }
                        }
                        Text(
                            text = "وضع الصوت فقط لتوفير البطارية",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = state.currentTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val aspectModifier = when (state.aspectMode) {
                        AspectMode.RATIO_16_9 -> Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                        else -> Modifier.fillMaxSize()
                    }
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { pv ->
                            pv.player = viewModel.exoPlayer
                            pv.resizeMode = when (state.aspectMode) {
                                AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val cm = ColorMatrix().apply { setSaturation(state.colorSaturation) }
                                val c = state.colorContrast
                                val b = state.colorBrightness * 255f
                                val contrastMatrix = ColorMatrix(
                                    floatArrayOf(
                                        c, 0f, 0f, 0f, b,
                                        0f, c, 0f, 0f, b,
                                        0f, 0f, c, 0f, b,
                                        0f, 0f, 0f, 1f, 0f
                                    )
                                )
                                cm.postConcat(contrastMatrix)
                                pv.setRenderEffect(
                                    RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm))
                                )
                            }
                        },
                        modifier = aspectModifier.graphicsLayer {
                            scaleX = zoomScale * (if (state.isFlippedHorizontal) -1f else 1f)
                            scaleY = zoomScale
                            translationX = panX
                            translationY = panY
                        }
                    )
                }

                // Night Eye Comfort Warm Overlay
                if (state.nightEyeComfortEnabled) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x33FF9800))
                    )
                }

                // Dual Subtitles Overlay
                if (!isInPictureInPicture && (state.activePrimaryText != null || state.activeSecondaryText != null)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (controlsVisible) 168.dp else 32.dp, start = 20.dp, end = 20.dp)
                    ) {
                        state.activePrimaryText?.let { line1 ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.72f)
                            ) {
                                Text(
                                    text = line1,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        state.activeSecondaryText?.let { line2 ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.6f)
                            ) {
                                Text(
                                    text = line2,
                                    color = MaterialTheme.colorScheme.secondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Gesture HUD Feedback
                if (gestureHudText != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.78f),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            text = gestureHudText!!,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }

                // Kids Lock / Touch Lock Overlay
                if ((state.isTouchLocked || state.isKidsLocked) && !isInPictureInPicture) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(16.dp)
                    ) {
                        if (state.isKidsLocked) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.Black.copy(alpha = 0.75f),
                                modifier = Modifier.pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            val job = scope.launch {
                                                val steps = 20
                                                for (i in 1..steps) {
                                                    delay(100L)
                                                    kidsUnlockProgress = i / steps.toFloat()
                                                }
                                                viewModel.setKidsLock(false)
                                                kidsUnlockProgress = 0f
                                            }
                                            tryAwaitRelease()
                                            job.cancel()
                                            kidsUnlockProgress = 0f
                                        }
                                    )
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(
                                            progress = { kidsUnlockProgress },
                                            modifier = Modifier.size(28.dp),
                                            strokeWidth = 3.dp
                                        )
                                        Icon(
                                            Icons.Rounded.ChildCare,
                                            contentDescription = "قفل الأطفال",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "اضغط مطولاً لفك قفل الأطفال",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = viewModel::toggleTouchLock,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.7f))
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = "فك قفل اللمس", tint = Color.White)
                            }
                        }
                    }
                }

                // Main Player Controls Overlay
                AnimatedVisibility(
                    visible = controlsVisible && !state.isTouchLocked && !state.isKidsLocked && !isInPictureInPicture,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Top Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)
                                    )
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.currentTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LtrContent {
                                    Text(
                                        text = "${state.playbackSpeed}x • ${state.aspectMode.labelAr}" +
                                            if (state.isAbLoopEnabled) " • A-B" else "",
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onOpenDlnaCast(state.currentUri, state.currentTitle) },
                                modifier = Modifier.testTag("player_dlna_cast_button")
                            ) {
                                Icon(Icons.Rounded.Cast, contentDescription = "البث للتلفاز DLNA", tint = Color.White)
                            }
                            IconButton(
                                onClick = onEnterPip,
                                modifier = Modifier.testTag("player_pip_button")
                            ) {
                                Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "نافذة عائمة PiP", tint = Color.White)
                            }
                        }

                        // Center Transport Controls
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = viewModel::playPrevious,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.5f))
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "السابق", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = viewModel::togglePlayPause,
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .testTag("player_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "إيقاف مؤقت" else "تشغيل",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            IconButton(
                                onClick = viewModel::playNext,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.5f))
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "التالي", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        }

                        // Bottom Scrubbing Preview + Timeline + Quick Action Strip
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                    )
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (state.scrubPreviewMs != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Black.copy(alpha = 0.85f),
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(6.dp)
                                    ) {
                                        state.scrubPreviewBitmap?.let { bmp ->
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "معاينة اللقطة",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(width = 148.dp, height = 84.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                            )
                                        }
                                        LtrContent {
                                            Text(
                                                text = FormatUtils.formatDuration(state.scrubPreviewMs ?: 0L),
                                                style = MonoMetricStyle,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }

                            val duration = state.durationMs.coerceAtLeast(1L).toFloat()
                            val sliderVal = if (isScrubbing) scrubSliderMs else state.positionMs.toFloat()

                            LtrContent {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = FormatUtils.formatDuration(sliderVal.toLong()),
                                        style = MonoMetricStyle,
                                        color = Color.White
                                    )
                                    Slider(
                                        value = sliderVal.coerceIn(0f, duration),
                                        onValueChange = { v ->
                                            isScrubbing = true
                                            scrubSliderMs = v
                                            viewModel.requestScrubPreview(v.toLong())
                                        },
                                        onValueChangeFinished = {
                                            isScrubbing = false
                                            viewModel.seekTo(scrubSliderMs.toLong())
                                            viewModel.clearScrubPreview()
                                        },
                                        valueRange = 0f..duration,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = FormatUtils.formatDuration(state.durationMs),
                                        style = MonoMetricStyle,
                                        color = Color.White.copy(alpha = 0.8f)
                                    )
                                }
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PlayerActionPill(Icons.Rounded.GraphicEq, "صوت/EQ") {
                                    activeSheet = PlayerSheetType.AUDIO_EQ
                                }
                                PlayerActionPill(Icons.Rounded.Subtitles, "الترجمة") {
                                    activeSheet = PlayerSheetType.SUBTITLES_TRANSCRIPT
                                }
                                PlayerActionPill(Icons.Rounded.School, "مذاكرة/A-B") {
                                    activeSheet = PlayerSheetType.STUDY_AB_EXPORT
                                }
                                PlayerActionPill(Icons.Rounded.ContentCut, "قص 15ث") {
                                    viewModel.exportInstantClip(15)
                                }
                                PlayerActionPill(Icons.Rounded.GifBox, "GIF") {
                                    viewModel.exportInstantGif()
                                }
                                PlayerActionPill(Icons.Rounded.Palette, "ألوان") {
                                    activeSheet = PlayerSheetType.COLORS_PALETTE
                                }
                                PlayerActionPill(Icons.Rounded.PlaylistPlay, "قائمة/نوم") {
                                    activeSheet = PlayerSheetType.PLAYLIST_SLEEP
                                }
                                PlayerActionPill(Icons.Rounded.Headphones, if (state.audioOnlyMode) "فيديو" else "صوت فقط") {
                                    viewModel.toggleAudioOnlyMode()
                                }
                                PlayerActionPill(Icons.Rounded.AspectRatio, state.aspectMode.name) {
                                    viewModel.cycleAspectMode()
                                }
                                PlayerActionPill(Icons.Rounded.Flip, "قلب") {
                                    viewModel.toggleFlipHorizontal()
                                }
                                PlayerActionPill(Icons.Rounded.ScreenRotation, "تدوير") {
                                    viewModel.toggleLandscapePreferred()
                                }
                                PlayerActionPill(Icons.Rounded.LockOpen, "قفل") {
                                    viewModel.toggleTouchLock()
                                }
                                PlayerActionPill(Icons.Rounded.ChildCare, "أطفال") {
                                    viewModel.setKidsLock(true)
                                }
                                if (state.currentUri.isNotBlank()) {
                                    PlayerActionPill(Icons.Rounded.MovieCreation, "مونتاج") {
                                        onOpenEditor(state.currentUri)
                                    }
                                    PlayerActionPill(Icons.Rounded.MedicalServices, "طبيب") {
                                        onOpenVideoDoctor(state.currentUri)
                                    }
                                }
                            }
                        }
                    }
                }

                // Eyedropper Full Overlay
                if (state.eyedropperBitmap != null) {
                    Box(modifier = Modifier.align(Alignment.Center)) {
                        EyedropperOverlay(
                            bitmap = state.eyedropperBitmap!!,
                            selectedHex = state.eyedropperHex,
                            selectedColorInt = state.eyedropperColorInt,
                            onSampleNormalized = viewModel::sampleEyedropperPixel,
                            onClose = viewModel::closeEyedropper
                        )
                    }
                }
            }
        }
    }

    when (activeSheet) {
        PlayerSheetType.AUDIO_EQ -> AudioAndEqSheet(
            state = state,
            onDismiss = { activeSheet = PlayerSheetType.NONE },
            onSpeedSelected = viewModel::setPlaybackSpeed,
            onToggleSkipSilence = viewModel::toggleSkipSilence,
            onToggleNightDialogue = viewModel::toggleNightDialogueBoost,
            onLoudnessChange = viewModel::setLoudnessGain,
            onPresetSelected = viewModel::applyEqPreset,
            onBandLevelChange = viewModel::setEqBand,
            onSelectAudioTrack = viewModel::selectAudioTrack
        )

        PlayerSheetType.COLORS_PALETTE -> ColorPaletteAndEyeSheet(
            state = state,
            onDismiss = { activeSheet = PlayerSheetType.NONE },
            onToggleAmbient = viewModel::toggleAmbientLighting,
            onToggleNightEye = viewModel::toggleNightEyeComfort,
            onColorChange = viewModel::updateColorAdjustments,
            onOpenEyedropper = viewModel::openEyedropperForCurrentFrame
        )

        PlayerSheetType.SUBTITLES_TRANSCRIPT -> SubtitlesAndTranscriptSheet(
            state = state,
            onDismiss = { activeSheet = PlayerSheetType.NONE },
            onPickPrimarySub = { primarySubPicker.launch(arrayOf("*/*")) },
            onPickSecondarySub = { secondarySubPicker.launch(arrayOf("*/*")) },
            onAdjustOffset = viewModel::adjustSubtitleOffset,
            onSearchChange = viewModel::updateTranscriptSearch,
            onJumpToTime = { pos ->
                viewModel.seekTo(pos)
                activeSheet = PlayerSheetType.NONE
            }
        )

        PlayerSheetType.PLAYLIST_SLEEP -> PlaylistAndSleepSheet(
            state = state,
            onDismiss = { activeSheet = PlayerSheetType.NONE },
            onSelectIndex = { idx ->
                viewModel.playPlaylistIndex(idx)
                activeSheet = PlayerSheetType.NONE
            },
            onSetSleepMinutes = viewModel::setSleepTimerMinutes,
            onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback
        )

        PlayerSheetType.STUDY_AB_EXPORT -> StudyAndAbSheet(
            state = state,
            onDismiss = { activeSheet = PlayerSheetType.NONE },
            onToggleStudyMode = viewModel::toggleStudyMode,
            onSetA = viewModel::setAbPointA,
            onSetB = viewModel::setAbPointB,
            onClearAb = viewModel::clearAbLoop,
            onSaveAbBookmark = viewModel::saveCurrentAbBookmark,
            onJumpToAb = viewModel::jumpToAbBookmark,
            onExportAllReviewClips = viewModel::exportAllStudyReviewClips
        )

        PlayerSheetType.NONE -> Unit
    }
}

@Composable
private fun PlayerActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.14f),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}
