package com.example.feature.teleprompter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun TeleprompterCameraScreen(
    viewModel: TeleprompterViewModel,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scriptScrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasMicPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        permissionRequestedOnce = true
        hasCameraPerm = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasMicPerm = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var boundCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var videoCaptureUseCase by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var documentaryClockText by remember { mutableStateOf("") }

    var showScriptSheet by remember { mutableStateOf(false) }
    var showProToolsSheet by remember { mutableStateOf(false) }
    var showNewScriptDialog by remember { mutableStateOf(false) }
    var showEditSceneDialog by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val faceDetector = remember {
        FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { boundCameraProvider?.unbindAll() }
            cameraInstance = null
            videoCaptureUseCase = null
            runCatching { analysisExecutor.shutdownNow() }
            runCatching { faceDetector.close() }
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    LaunchedEffect(state.documentaryTimestampMode) {
        if (!state.documentaryTimestampMode) return@LaunchedEffect
        val fmt = SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US)
        while (isActive) {
            documentaryClockText = fmt.format(Date())
            delay(500L)
        }
    }

    LaunchedEffect(state.isScrolling, state.scrollSpeedWpm, state.voiceActivatedScroll, state.isVoiceCurrentlySpeaking) {
        if (!state.isScrolling) return@LaunchedEffect
        while (isActive) {
            if (!state.voiceActivatedScroll || state.isVoiceCurrentlySpeaking) {
                scriptScrollState.animateScrollBy((state.scrollSpeedWpm / 45f).coerceIn(1.2f, 12f))
            }
            delay(45L)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.scrollDeltaEvents.collect { deltaPx -> scriptScrollState.animateScrollBy(deltaPx) }
    }

    @SuppressLint("MissingPermission")
    fun toggleStartOrStopRecording() {
        val existing = activeRecording
        if (existing != null) {
            existing.stop()
            activeRecording = null
            return
        }
        val vc = videoCaptureUseCase ?: return
        val file = viewModel.createPrompterTakeFile()
        var pending = vc.output.prepareRecording(context, FileOutputOptions.Builder(file).build())
        if (hasMicPerm) pending = pending.withAudioEnabled()
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> viewModel.updateRecordingState(recording = true, paused = false, elapsedMs = 0L)
                is VideoRecordEvent.Pause -> viewModel.updateRecordingState(recording = true, paused = true)
                is VideoRecordEvent.Resume -> viewModel.updateRecordingState(recording = true, paused = false)
                is VideoRecordEvent.Status -> viewModel.updateRecordingState(
                    recording = true,
                    paused = viewModel.uiState.value.isPaused,
                    elapsedMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                )
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (!event.hasError() && file.exists()) {
                        viewModel.finalizeRecordedTake(file, event.recordingStats.recordedDurationNanos / 1_000_000L)
                    } else viewModel.updateRecordingState(recording = false, paused = false)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.recordToggleTrigger.collect { if (hasCameraPerm) toggleStartOrStopRecording() }
    }

    LaunchedEffect(cameraInstance, state.torchEnabled, state.exposureIndex, state.aeAfLockEnabled, state.awbLockEnabled) {
        val cam = cameraInstance ?: return@LaunchedEffect
        runCatching {
            if (cam.cameraInfo.hasFlashUnit() && !state.useFrontCamera) cam.cameraControl.enableTorch(state.torchEnabled)
            val expRange = cam.cameraInfo.exposureState.exposureCompensationRange
            viewModel.setExposureBounds(expRange.lower, expRange.upper)
            cam.cameraControl.setExposureCompensationIndex(state.exposureIndex.coerceIn(expRange.lower, expRange.upper))
            Camera2CameraControl.from(cam.cameraControl).captureRequestOptions = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, state.awbLockEnabled)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.aeAfLockEnabled)
                .build()
            if (state.aeAfLockEnabled) {
                val center = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f)
                cam.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(center, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
                        .disableAutoCancel().build()
                )
            } else cam.cameraControl.cancelFocusAndMetering()
        }
    }

    val activeScene = remember(state.scenes, state.selectedSceneId) {
        state.scenes.firstOrNull { it.id == state.selectedSceneId } ?: state.scenes.firstOrNull()
    }

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("teleprompter_camera_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (!hasCameraPerm) {
                TeleprompterPermissionPrompt(
                    permissionRequestedOnce = permissionRequestedOnce,
                    onRequestPermissions = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                    onOpenAppSettings = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    onBack = onBack
                )
            } else {
                TeleprompterCameraPreviewOverlay(
                    state = state,
                    hasCameraPerm = hasCameraPerm,
                    faceDetector = faceDetector,
                    analysisExecutor = analysisExecutor,
                    onBound = { provider, cam, vc ->
                        boundCameraProvider = provider
                        cameraInstance = cam
                        videoCaptureUseCase = vc
                    },
                    onTelemetry = viewModel::onLiveTelemetry,
                    readLatestState = { viewModel.uiState.value }
                )

                TeleprompterTopTelemetryBar(
                    state = state,
                    activeScene = activeScene,
                    documentaryClockText = documentaryClockText,
                    onBack = onBack,
                    onOpenScripts = { showScriptSheet = true },
                    onOpenProTools = { showProToolsSheet = true },
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                if (state.showHistogram) {
                    LumaHistogramBadge(
                        bins = state.telemetry.histogramBins,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 116.dp, end = 12.dp)
                    )
                }

                TeleprompterScriptBox(
                    activeScene = activeScene,
                    mirrorMode = state.mirrorMode,
                    fontSizeSp = state.fontSizeSp.toFloat(),
                    scriptScrollState = scriptScrollState,
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                TeleprompterBottomControlDock(
                    state = state,
                    onSelectScene = { id -> viewModel.selectScene(id); scope.launch { scriptScrollState.scrollTo(0) } },
                    onOpenScripts = { showScriptSheet = true },
                    onToggleScrolling = viewModel::toggleScrolling,
                    onToggleRecord = { toggleStartOrStopRecording() },
                    onTogglePauseRecord = { if (state.isPaused) activeRecording?.resume() else activeRecording?.pause() },
                    onToggleMirror = { viewModel.updateScriptScrollSettings(mirrorMode = !state.mirrorMode) },
                    onSwitchCamera = viewModel::onCameraSwitch,
                    onMergeTakes = viewModel::mergeAllRecordedTakes,
                    onOpenEditor = onOpenEditor,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    if (showScriptSheet) {
        TeleprompterScriptSheet(
            state = state,
            viewModel = viewModel,
            onDismiss = { showScriptSheet = false },
            onOpenNewScript = { showNewScriptDialog = true },
            onOpenEditScene = { showEditSceneDialog = true },
            onPlayVideo = onPlayVideo
        )
    }
    if (showProToolsSheet) TeleprompterProToolsSheet(state = state, viewModel = viewModel, onDismiss = { showProToolsSheet = false })
    if (showNewScriptDialog) {
        NewScriptDialog(
            onDismiss = { showNewScriptDialog = false },
            onCreate = { title, body -> viewModel.createNewScript(title, body); showNewScriptDialog = false }
        )
    }
    if (showEditSceneDialog) {
        EditSceneDialog(
            scenesCount = state.scenes.size,
            activeScene = activeScene,
            onDismiss = { showEditSceneDialog = false },
            onSave = { id, heading, body, est -> viewModel.saveScene(id, heading, body, est); showEditSceneDialog = false }
        )
    }
}
