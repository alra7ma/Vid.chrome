package com.example.feature.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.theme.HudDeepNavyBg
import com.example.core.ui.PlayerWindowHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val activity = LocalActivity.current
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

    val primarySubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::loadPrimarySubtitle)
    }
    val secondarySubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::loadSecondarySubtitle)
    }

    LaunchedEffect(initialUri) { viewModel.loadVideo(initialUri, initialTitle) }
    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    DisposableEffect(state.isLandscapePreferred) {
        PlayerWindowHelper.applyPreferredOrientation(activity, state.isLandscapePreferred)
        onDispose { PlayerWindowHelper.resetOrientation(activity) }
    }

    BackHandler(enabled = state.isKidsLocked) {
        scope.launch { gestureHudText = "قفل الأطفال مفعّل — اضغط مطولاً لفك القفل"; delay(1500); gestureHudText = null }
    }

    val swatches = state.paletteSwatches
    val ambientBase by animateColorAsState(
        targetValue = if (state.ambientLightingEnabled && swatches != null) Color(swatches.vibrantInt).copy(alpha = 0.55f) else HudDeepNavyBg,
        label = "ambientColor"
    )
    val ambientSecondary by animateColorAsState(
        targetValue = if (state.ambientLightingEnabled && swatches != null) Color(swatches.darkVibrantInt).copy(alpha = 0.85f) else Color.Black,
        label = "ambientSecondary"
    )

    Scaffold(modifier = modifier.fillMaxSize(), snackbarHost = { SnackbarHost(snackbarHostState) }, containerColor = Color.Black) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(ambientBase, ambientSecondary)))
                .padding(if (isInPictureInPicture) PaddingValues(0.dp) else innerPadding)
        ) {
            val containerWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            PlayerVideoViewport(
                state = state,
                exoPlayer = viewModel.exoPlayer,
                containerWidthPx = containerWidthPx,
                activity = activity,
                zoomScale = zoomScale,
                panX = panX,
                panY = panY,
                scope = scope,
                onToggleControls = { controlsVisible = !controlsVisible },
                onSeekBy = viewModel::seekBy,
                onGestureHud = { gestureHudText = it },
                onTransform = { z, px, py -> zoomScale = z; panX = px; panY = py }
            ) {
                PlayerSubtitlesAndLocksOverlay(
                    state = state,
                    controlsVisible = controlsVisible,
                    isInPictureInPicture = isInPictureInPicture,
                    gestureHudText = gestureHudText,
                    kidsUnlockProgress = kidsUnlockProgress,
                    scope = scope,
                    onKidsUnlockProgress = { kidsUnlockProgress = it },
                    onUnlockKids = { viewModel.setKidsLock(false) },
                    onToggleTouchLock = viewModel::toggleTouchLock
                )
                PlayerControlsOverlay(
                    state = state,
                    visible = controlsVisible && !state.isTouchLocked && !state.isKidsLocked && !isInPictureInPicture,
                    isScrubbing = isScrubbing,
                    scrubSliderMs = scrubSliderMs,
                    viewModel = viewModel,
                    onEnterPip = onEnterPip,
                    onOpenDlnaCast = onOpenDlnaCast,
                    onOpenEditor = onOpenEditor,
                    onOpenVideoDoctor = onOpenVideoDoctor,
                    onBack = onBack,
                    onOpenSheet = { activeSheet = it },
                    onScrubChange = { scrubbing, pos -> isScrubbing = scrubbing; scrubSliderMs = pos }
                )
                state.eyedropperBitmap?.let { bmp ->
                    Box(modifier = Modifier.align(Alignment.Center)) {
                        EyedropperOverlay(
                            bitmap = bmp,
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
            state = state, onDismiss = { activeSheet = PlayerSheetType.NONE },
            onSpeedSelected = viewModel::setPlaybackSpeed, onToggleSkipSilence = viewModel::toggleSkipSilence,
            onToggleNightDialogue = viewModel::toggleNightDialogueBoost, onLoudnessChange = viewModel::setLoudnessGain,
            onPresetSelected = viewModel::applyEqPreset, onBandLevelChange = viewModel::setEqBand,
            onSelectAudioTrack = viewModel::selectAudioTrack
        )
        PlayerSheetType.COLORS_PALETTE -> ColorPaletteAndEyeSheet(
            state = state, onDismiss = { activeSheet = PlayerSheetType.NONE },
            onToggleAmbient = viewModel::toggleAmbientLighting, onToggleNightEye = viewModel::toggleNightEyeComfort,
            onColorChange = viewModel::updateColorAdjustments, onOpenEyedropper = viewModel::openEyedropperForCurrentFrame
        )
        PlayerSheetType.SUBTITLES_TRANSCRIPT -> SubtitlesAndTranscriptSheet(
            state = state, onDismiss = { activeSheet = PlayerSheetType.NONE },
            onPickPrimarySub = { primarySubPicker.launch(arrayOf("*/*")) },
            onPickSecondarySub = { secondarySubPicker.launch(arrayOf("*/*")) },
            onAdjustOffset = viewModel::adjustSubtitleOffset, onSearchChange = viewModel::updateTranscriptSearch,
            onJumpToTime = { pos -> viewModel.seekTo(pos); activeSheet = PlayerSheetType.NONE }
        )
        PlayerSheetType.PLAYLIST_SLEEP -> PlaylistAndSleepSheet(
            state = state, onDismiss = { activeSheet = PlayerSheetType.NONE },
            onSelectIndex = { idx -> viewModel.playPlaylistIndex(idx); activeSheet = PlayerSheetType.NONE },
            onSetSleepMinutes = viewModel::setSleepTimerMinutes, onToggleBackgroundPlayback = viewModel::toggleBackgroundPlayback
        )
        PlayerSheetType.STUDY_AB_EXPORT -> StudyAndAbSheet(
            state = state, onDismiss = { activeSheet = PlayerSheetType.NONE },
            onToggleStudyMode = viewModel::toggleStudyMode, onSetA = viewModel::setAbPointA,
            onSetB = viewModel::setAbPointB, onClearAb = viewModel::clearAbLoop,
            onSaveAbBookmark = viewModel::saveCurrentAbBookmark, onJumpToAb = viewModel::jumpToAbBookmark,
            onExportAllReviewClips = viewModel::exportAllStudyReviewClips
        )
        PlayerSheetType.NONE -> Unit
    }
}
