package com.example.ui.screens.stage10

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.stage10.CameraAndSensorTelemetryEngine
import com.example.data.stage10.CameraFilterPreset
import com.example.ui.theme.MonoMetricStyle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@kotlin.OptIn(ExperimentalMaterial3Api::class)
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
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraPerm = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasMicPerm = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var boundCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var videoCaptureUseCase by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var recordingStartPath by remember { mutableStateOf("") }
    var documentaryClockText by remember { mutableStateOf("") }

    var showScriptSheet by remember { mutableStateOf(false) }
    var showProToolsSheet by remember { mutableStateOf(false) }
    var showNewScriptDialog by remember { mutableStateOf(false) }
    var showEditSceneDialog by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val faceDetector = remember {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build()
        )
    }
    var prevSampledY by remember { mutableStateOf<ByteArray?>(null) }
    var lastAnalysisMs by remember { mutableLongStateOf(0L) }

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

    // Documentary live clock
    LaunchedEffect(state.documentaryTimestampMode) {
        if (!state.documentaryTimestampMode) return@LaunchedEffect
        val fmt = SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US)
        while (isActive) {
            documentaryClockText = fmt.format(Date())
            delay(500L)
        }
    }

    // Smooth WPM / Voice-Activated Teleprompter auto-scrolling
    LaunchedEffect(state.isScrolling, state.scrollSpeedWpm, state.voiceActivatedScroll, state.isVoiceCurrentlySpeaking) {
        if (!state.isScrolling) return@LaunchedEffect
        while (isActive) {
            val shouldAdvance = !state.voiceActivatedScroll || state.isVoiceCurrentlySpeaking
            if (shouldAdvance) {
                val pxPerTick = (state.scrollSpeedWpm / 45f).coerceIn(1.2f, 12f)
                scriptScrollState.animateScrollBy(pxPerTick)
            }
            delay(45L)
        }
    }

    // Hardware Volume Buttons scrolling listener
    LaunchedEffect(Unit) {
        viewModel.scrollDeltaEvents.collect { deltaPx ->
            scriptScrollState.animateScrollBy(deltaPx)
        }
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
        val outDir = File(context.filesDir, "prompter_raw_takes").apply { mkdirs() }
        val file = File(outDir, "Take_${System.currentTimeMillis()}.mp4")
        recordingStartPath = file.absolutePath
        val outputOptions = FileOutputOptions.Builder(file).build()

        var pending = vc.output.prepareRecording(context, outputOptions)
        if (hasMicPerm) {
            pending = pending.withAudioEnabled()
        }
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    viewModel.updateRecordingState(recording = true, paused = false, elapsedMs = 0L)
                }
                is VideoRecordEvent.Pause -> {
                    viewModel.updateRecordingState(recording = true, paused = true)
                }
                is VideoRecordEvent.Resume -> {
                    viewModel.updateRecordingState(recording = true, paused = false)
                }
                is VideoRecordEvent.Status -> {
                    val ms = event.recordingStats.recordedDurationNanos / 1_000_000L
                    viewModel.updateRecordingState(
                        recording = true,
                        paused = state.isPaused,
                        elapsedMs = ms
                    )
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (!event.hasError() && file.exists()) {
                        val contentUri = publishMp4ToMediaStore(context, file)
                        val durMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                        viewModel.onSceneTakeFinalized(
                            filePath = file.absolutePath,
                            contentUriString = (contentUri ?: android.net.Uri.fromFile(file)).toString(),
                            durationMs = durMs
                        )
                    } else {
                        viewModel.updateRecordingState(recording = false, paused = false)
                    }
                }
            }
        }
    }

    // Clap-to-Record & Face/Motion auto-record trigger collector
    LaunchedEffect(Unit) {
        viewModel.recordToggleTrigger.collect {
            if (hasCameraPerm) {
                toggleStartOrStopRecording()
            }
        }
    }

    // Sync Camera2 Torch, Exposure & AE/AF/AWB Locks dynamically
    LaunchedEffect(cameraInstance, state.torchEnabled, state.exposureIndex, state.aeAfLockEnabled, state.awbLockEnabled) {
        val cam = cameraInstance ?: return@LaunchedEffect
        runCatching {
            if (cam.cameraInfo.hasFlashUnit() && !state.useFrontCamera) {
                cam.cameraControl.enableTorch(state.torchEnabled)
            }
            val expRange = cam.cameraInfo.exposureState.exposureCompensationRange
            viewModel.setExposureBounds(expRange.lower, expRange.upper)
            cam.cameraControl.setExposureCompensationIndex(
                state.exposureIndex.coerceIn(expRange.lower, expRange.upper)
            )

            val c2Control = Camera2CameraControl.from(cam.cameraControl)
            c2Control.captureRequestOptions = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, state.awbLockEnabled)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.aeAfLockEnabled)
                .build()

            if (state.aeAfLockEnabled) {
                val factory = androidx.camera.core.SurfaceOrientedMeteringPointFactory(1f, 1f)
                val center = factory.createPoint(0.5f, 0.5f)
                val action = FocusMeteringAction.Builder(
                    center,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
                ).disableAutoCancel().build()
                cam.cameraControl.startFocusAndMetering(action)
            } else {
                cam.cameraControl.cancelFocusAndMetering()
            }
        }
    }

    val activeScene = remember(state.scenes, state.selectedSceneId) {
        state.scenes.firstOrNull { it.id == state.selectedSceneId } ?: state.scenes.firstOrNull()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("teleprompter_camera_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!hasCameraPerm) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "كاميرا المُلَقّن الاحترافية (Teleprompter Pro)",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "يتطلب المُلَقّن صلاحية الكاميرا والميكروفون للتسجيل الاحترافي والإملاء الصوتي بالعربية.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        },
                        modifier = Modifier.testTag("teleprompter_grant_camera_button")
                    ) {
                        Text("منح صلاحية الكاميرا والصوت")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onBack) {
                        Text("رجوع")
                    }
                }
            } else {
                // 1. Live CameraX Preview + VideoCapture + ImageAnalysis (bound via LaunchedEffect, never per-recomposition)
                LaunchedEffect(hasCameraPerm, state.useFrontCamera, previewViewRef, lifecycleOwner) {
                    val pv = previewViewRef ?: return@LaunchedEffect
                    if (!hasCameraPerm) return@LaunchedEffect
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    cameraProviderFuture.addListener({
                        val provider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                        boundCameraProvider = provider
                        val selector = if (state.useFrontCamera) {
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        } else {
                            CameraSelector.DEFAULT_BACK_CAMERA
                        }

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = pv.surfaceProvider
                        }
                        val recorder = Recorder.Builder()
                            .setQualitySelector(QualitySelector.from(Quality.FHD))
                            .build()
                        val vc = VideoCapture.withOutput(recorder)
                        videoCaptureUseCase = vc

                        val analyzer = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analyzer.setAnalyzer(analysisExecutor) { proxy ->
                            val now = System.currentTimeMillis()
                            val curState = viewModel.uiState.value
                            val needPixelAnalysis = curState.showHistogram || curState.enableZebra ||
                                curState.enableFocusPeaking || curState.motionFaceAutoRecordEnabled
                            if (needPixelAnalysis && now - lastAnalysisMs >= 180L) {
                                lastAnalysisMs = now
                                val yPlaneBuf = proxy.planes[0].buffer
                                val bytes = ByteArray(yPlaneBuf.remaining())
                                yPlaneBuf.get(bytes)

                                val telemetry = CameraAndSensorTelemetryEngine.analyzeLumaHistogramZebraAndSobelFocus(
                                    yPlane = bytes,
                                    width = proxy.width,
                                    height = proxy.height,
                                    enableZebra = curState.enableZebra,
                                    enableFocusPeaking = curState.enableFocusPeaking,
                                    generateOverlayBitmap = curState.enableZebra || curState.enableFocusPeaking
                                )
                                val (motion, nextSampled) = CameraAndSensorTelemetryEngine.computeFrameMotionDelta(
                                    prevSampledY,
                                    bytes
                                )
                                prevSampledY = nextSampled

                                if (curState.motionFaceAutoRecordEnabled) {
                                    @OptIn(androidx.camera.core.ExperimentalGetImage::class)
                                    val mediaImage = proxy.image
                                    if (mediaImage != null) {
                                        val inputImg = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                                        faceDetector.process(inputImg)
                                            .addOnSuccessListener { faces ->
                                                viewModel.onLiveTelemetry(
                                                    telemetry.copy(
                                                        faceDetected = faces.isNotEmpty(),
                                                        motionScore = motion
                                                    )
                                                )
                                            }
                                            .addOnCompleteListener { proxy.close() }
                                        return@setAnalyzer
                                    }
                                }
                                viewModel.onLiveTelemetry(telemetry.copy(faceDetected = false, motionScore = motion))
                            }
                            proxy.close()
                        }

                        runCatching {
                            provider.unbindAll()
                            cameraInstance = provider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                vc,
                                analyzer
                            )
                        }
                    }, ContextCompat.getMainExecutor(context))
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            previewViewRef = this
                        }
                    }
                )

                // 2. Real-time Filter Overlay Tint
                val tintColor = when (state.filterPreset) {
                    CameraFilterPreset.STANDARD -> Color.Transparent
                    CameraFilterPreset.CINEMA_WARM -> Color(0x28FF8A3D)
                    CameraFilterPreset.NOIR_BW -> Color(0x45121418)
                    CameraFilterPreset.COOL_BLUE -> Color(0x262589FF)
                    CameraFilterPreset.VIVID_POP -> Color(0x1EE91E63)
                }
                if (tintColor != Color.Transparent) {
                    Box(modifier = Modifier.fillMaxSize().background(tintColor))
                }

                // 3. Live Zebra + Sobel Focus Peaking Overlay Bitmap
                state.telemetry.overlayBitmap?.let { bmp ->
                    if (!bmp.isRecycled && (state.enableZebra || state.enableFocusPeaking)) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "تغطية التركيز والتعريض",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }

                // 4. Rule of Thirds + Eye-Line Guide + Real Horizon Tilt Indicator
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (state.showRuleOfThirds) {
                        val gridColor = Color.White.copy(alpha = 0.25f)
                        drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.5f)
                        drawLine(gridColor, Offset(2f * size.width / 3f, 0f), Offset(2f * size.width / 3f, size.height), 1.5f)
                        drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.5f)
                        drawLine(gridColor, Offset(0f, 2f * size.height / 3f), Offset(size.width, 2f * size.height / 3f), 1.5f)
                    }
                    if (state.showEyeLineGuide) {
                        val eyeY = size.height * state.eyeLineYFraction
                        val eyeColor = Color(0xFFFFD166).copy(alpha = 0.85f)
                        drawLine(eyeColor, Offset(24f, eyeY), Offset(size.width - 24f, eyeY), 2.5f)
                        drawCircle(eyeColor, radius = 9f, center = Offset(size.width * 0.5f, eyeY))
                    }
                    if (state.showHorizonLevel) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.52f
                        val rad = Math.toRadians(state.horizonTilt.rollDegrees.toDouble())
                        val halfLen = 90f
                        val dx = (kotlin.math.cos(rad) * halfLen).toFloat()
                        val dy = (kotlin.math.sin(rad) * halfLen).toFloat()
                        val levelColor = if (state.horizonTilt.isLevel) Color(0xFF00E5A3) else Color(0xFFFF9F1C)
                        drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), 4.5f)
                        drawCircle(levelColor, radius = 5f, center = Offset(cx, cy))
                    }
                }

                // 5. Top Bar: Back, Script Title, Target Duration Meter, Locks & Telemetry Badges
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color(0x880B0F17))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("teleprompter_back_btn")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showScriptSheet = true },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = state.activeScript?.title ?: "المُلَقّن الذكي",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1
                            )
                            Text(
                                text = activeScene?.heading ?: "انقر لاختيار أو تعديل السكريبت",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF00E5A3)
                            )
                        }
                        IconButton(onClick = { showProToolsSheet = true }, modifier = Modifier.testTag("teleprompter_pro_tools_btn")) {
                            Icon(Icons.Rounded.Tune, contentDescription = "أدوات الكاميرا الاحترافية", tint = Color.White)
                        }
                    }

                    // Target Duration Countdown / Recording Progress Bar
                    val elapsedSec = (state.recordingElapsedMs / 1000f)
                    val targetSec = state.targetDurationSec.coerceAtLeast(1).toFloat()
                    val progress = (elapsedSec / targetSec).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LtrContent {
                            Text(
                                text = "${FormatUtils.formatDuration(state.recordingElapsedMs)} / ${FormatUtils.formatDuration(state.targetDurationSec * 1000L)}",
                                style = MonoMetricStyle.copy(fontSize = 11.sp),
                                color = if (elapsedSec > targetSec) Color(0xFFFF5252) else Color.White
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = if (elapsedSec > targetSec) Color(0xFFFF5252) else Color(0xFF00E5A3),
                            trackColor = Color.White.copy(alpha = 0.25f)
                        )
                        LtrContent {
                            Text(
                                text = "${String.format(Locale.US, "%.1f", abs(state.horizonTilt.rollDegrees))}°",
                                style = MonoMetricStyle.copy(fontSize = 11.sp),
                                color = if (state.horizonTilt.isLevel) Color(0xFF00E5A3) else Color(0xFFFFD166)
                            )
                        }
                    }

                    // Documentary Timestamp Overlay + Active Triggers Badges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.documentaryTimestampMode && documentaryClockText.isNotBlank()) {
                            Surface(color = Color(0xAA000000), shape = RoundedCornerShape(6.dp)) {
                                LtrContent {
                                    Text(
                                        text = "REC • $documentaryClockText",
                                        style = MonoMetricStyle.copy(fontSize = 11.sp),
                                        color = Color(0xFFFFD166),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.voiceActivatedScroll) {
                                BadgePill(
                                    text = if (state.isVoiceCurrentlySpeaking) "الصوت نشط" else "تمرير صوتي",
                                    color = if (state.isVoiceCurrentlySpeaking) Color(0xFF00E5A3) else Color(0xFF64748B)
                                )
                            }
                            if (state.clapToRecordEnabled) {
                                BadgePill("تصفيق للتسجيل", Color(0xFFFF9F1C))
                            }
                            if (state.motionFaceAutoRecordEnabled) {
                                BadgePill("رصد وجه تلقائي", Color(0xFF38BDF8))
                            }
                        }
                    }
                }

                // 6. Floating Live 256-Bin Luma Histogram
                if (state.showHistogram) {
                    Surface(
                        color = Color(0xAA0B0F17),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 116.dp, end = 12.dp)
                            .size(width = 118.dp, height = 56.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                            val bins = state.telemetry.histogramBins
                            val maxVal = (bins.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
                            val path = Path()
                            path.moveTo(0f, size.height)
                            for (i in bins.indices step 4) {
                                val x = (i / 255f) * size.width
                                val avg = (bins[i] + bins.getOrElse(i + 1) { 0 } + bins.getOrElse(i + 2) { 0 } + bins.getOrElse(i + 3) { 0 }) / 4f
                                val hNorm = (avg / maxVal).coerceIn(0f, 1f)
                                path.lineTo(x, size.height * (1f - hNorm))
                            }
                            path.lineTo(size.width, size.height)
                            path.close()
                            drawPath(path, color = Color(0xCC00E5A3))
                        }
                    }
                }

                // 7. Glassmorphic Scrolling Teleprompter Script Box (Positioned near top Eye-Line)
                BoxWithConstraints(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 122.dp, start = 18.dp, end = 18.dp)
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0x9A070B12))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scriptScrollState)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .graphicsLayer {
                                scaleX = if (state.mirrorMode) -1f else 1f
                            }
                    ) {
                        Text(
                            text = activeScene?.bodyText?.ifBlank { "انقر على زر 'النصوص والمشاهد' لكتابة النص أو الإملاء بالعربية." }
                                ?: "اكتب السكريبت الخاص بك للبدء...",
                            color = Color.White,
                            fontSize = state.fontSizeSp.sp,
                            lineHeight = (state.fontSizeSp * 1.42f).sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Start
                        )
                        Spacer(modifier = Modifier.height(140.dp))
                    }
                }

                // 8. Bottom Studio Controls: Takes Strip, Scroll, Pause/Resume, Record, Flip Camera
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color(0xC80B0F17))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Multi-Take Scenes Strip
                    if (state.scenes.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            items(state.scenes, key = { it.id }) { sc ->
                                val recordedTake = state.takes.firstOrNull { it.sceneId == sc.id }
                                FilterChip(
                                    selected = sc.id == state.selectedSceneId,
                                    onClick = {
                                        viewModel.selectScene(sc.id)
                                        scope.launch { scriptScrollState.scrollTo(0) }
                                    },
                                    label = {
                                        Text(
                                            text = if (recordedTake != null) "${sc.heading} ✓" else sc.heading,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = if (recordedTake != null) {
                                        {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = Color(0xFF00E5A3)
                                            )
                                        }
                                    } else null
                                )
                            }
                        }
                    }

                    // Primary Camera & Prompter Action Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(onClick = { showScriptSheet = true }) {
                            Icon(Icons.Rounded.EditNote, contentDescription = "النصوص والمشاهد")
                        }

                        FilledTonalIconButton(onClick = viewModel::toggleScrolling) {
                            Icon(
                                imageVector = if (state.isScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isScrolling) "إيقاف التمرير" else "بدء التمرير"
                            )
                        }

                        // Record / Stop Main Trigger
                        Surface(
                            shape = CircleShape,
                            color = if (state.isRecording) Color(0xFFFF3B30) else Color.White,
                            modifier = Modifier
                                .size(66.dp)
                                .clickable { toggleStartOrStopRecording() }
                                .testTag("teleprompter_record_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                    contentDescription = if (state.isRecording) "إنهاء اللقطة" else "تسجيل اللقطة",
                                    tint = if (state.isRecording) Color.White else Color(0xFFFF3B30),
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        // Pause / Resume CameraX Recording seamlessly into same file
                        if (state.isRecording) {
                            FilledTonalIconButton(
                                onClick = {
                                    if (state.isPaused) activeRecording?.resume() else activeRecording?.pause()
                                }
                            ) {
                                Icon(
                                    imageVector = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (state.isPaused) "استئناف التسجيل" else "إيقاف مؤقت للتسجيل"
                                )
                            }
                        } else {
                            FilledTonalIconButton(onClick = {
                                viewModel.updateScriptScrollSettings(mirrorMode = !state.mirrorMode)
                            }) {
                                Icon(Icons.Rounded.Flip, contentDescription = "وضع المرآة")
                            }
                        }

                        FilledTonalIconButton(onClick = viewModel::onCameraSwitch) {
                            Icon(Icons.Rounded.Cameraswitch, contentDescription = "تبديل الكاميرا")
                        }
                    }

                    // Quick Post-Take & Multi-Take Merge Action Bar
                    if (state.takes.isNotEmpty() || state.lastSavedVideoUri.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.takes.size >= 2) {
                                Button(
                                    onClick = viewModel::mergeAllRecordedTakes,
                                    enabled = !state.isMergingTakes,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (state.isMergingTakes) "جاري دمج ${state.takes.size} لقطات..." else "دمج اللقطات (${state.takes.size})",
                                        maxLines = 1
                                    )
                                }
                            }
                            if (state.lastSavedVideoUri.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = { onOpenEditor(state.lastSavedVideoUri) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("إرسال للمحرر", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Modal Sheet 1: Scripts, Multi-Scenes & Arabic Dictation ----
    if (showScriptSheet) {
        ModalBottomSheet(onDismissRequest = { showScriptSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("إدارة السكريبت والمشاهد (Room)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { showNewScriptDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("سكريبت")
                        }
                        if (state.scripts.size > 1) {
                            IconButton(onClick = viewModel::deleteActiveScript) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف السكريبت")
                            }
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.scripts, key = { it.id }) { s ->
                        FilterChip(
                            selected = s.id == state.activeScript?.id,
                            onClick = { viewModel.selectScript(s) },
                            label = { Text(s.title) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = viewModel::toggleArabicDictation,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isDictatingArabic) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isDictatingArabic) "إيقاف الإملاء" else "إملاء صوتي عربي")
                    }
                    FilledTonalButton(
                        onClick = { showEditSceneDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تعديل / إضافة مشهد")
                    }
                }

                Text("سرعة التمرير: ${state.scrollSpeedWpm} كلمة/دقيقة", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.scrollSpeedWpm.toFloat(),
                    onValueChange = { viewModel.updateScriptScrollSettings(wpm = it.toInt()) },
                    valueRange = 40f..300f
                )

                Text("حجم الخط: ${state.fontSizeSp} sp", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.fontSizeSp.toFloat(),
                    onValueChange = { viewModel.updateScriptScrollSettings(fontSizeSp = it.toInt()) },
                    valueRange = 18f..52f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("وضع المرآة للزجاج العاكس (Mirror Text)")
                    Switch(
                        checked = state.mirrorMode,
                        onCheckedChange = { viewModel.updateScriptScrollSettings(mirrorMode = it) }
                    )
                }

                if (state.takes.isNotEmpty()) {
                    Text("اللقطات المسجلة (${state.takes.size})", style = MaterialTheme.typography.titleSmall)
                    state.takes.forEach { take ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(take.sceneTitle, style = MaterialTheme.typography.titleSmall)
                                    LtrContent {
                                        Text(
                                            FormatUtils.formatDuration(take.durationMs),
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = { onPlayVideo(take.videoUriString, take.sceneTitle) }) {
                                    Text("تشغيل")
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // ---- Modal Sheet 2: CameraX Pro Locks, Exposure, Mic Device, Scopes & Auto-Triggers ----
    if (showProToolsSheet) {
        ModalBottomSheet(onDismissRequest = { showProToolsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("أدوات الكاميرا والمستشعرات الاحترافية", style = MaterialTheme.typography.titleMedium)

                // Locks & Torch Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.aeAfLockEnabled,
                        onClick = viewModel::toggleAeAfLock,
                        label = { Text("قفل AF/AE") },
                        leadingIcon = {
                            Icon(
                                if (state.aeAfLockEnabled) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    FilterChip(
                        selected = state.awbLockEnabled,
                        onClick = viewModel::toggleAwbLock,
                        label = { Text("قفل AWB") }
                    )
                    FilterChip(
                        selected = state.torchEnabled,
                        onClick = viewModel::toggleTorch,
                        enabled = !state.useFrontCamera,
                        label = { Text("فلاش") },
                        leadingIcon = {
                            Icon(
                                if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                Text("تعويض التعريض (EV Index: ${state.exposureIndex})", style = MaterialTheme.typography.labelLarge)
                if (state.exposureMax > state.exposureMin) {
                    Slider(
                        value = state.exposureIndex.toFloat(),
                        onValueChange = { viewModel.setExposureIndex(it.toInt()) },
                        valueRange = state.exposureMin.toFloat()..state.exposureMax.toFloat()
                    )
                }

                Text("فلتر الصورة الفوري", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CameraFilterPreset.entries) { preset ->
                        FilterChip(
                            selected = state.filterPreset == preset,
                            onClick = { viewModel.setFilterPreset(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                // Scopes & Guides Toggles
                ToggleRow("تغطية Zebra للإضاءة الزائدة (Y≥245)", state.enableZebra) {
                    viewModel.toggleOverlayOptions(zebra = it)
                }
                ToggleRow("تحديد الحواف بالليزر (Sobel Focus Peaking)", state.enableFocusPeaking) {
                    viewModel.toggleOverlayOptions(focusPeaking = it)
                }
                ToggleRow("الهيستوجرام الحي 256 مستوى", state.showHistogram) {
                    viewModel.toggleOverlayOptions(histogram = it)
                }
                ToggleRow("مؤشر توازن الأفق (Horizon Sensor)", state.showHorizonLevel) {
                    viewModel.toggleOverlayOptions(horizonLevel = it)
                }
                ToggleRow("دليل خط النظر للكاميرا (Eye-Line Guide)", state.showEyeLineGuide) {
                    viewModel.toggleOverlayOptions(eyeLine = it)
                }
                ToggleRow("شبكة التثليث (Rule of Thirds)", state.showRuleOfThirds) {
                    viewModel.toggleOverlayOptions(ruleOfThirds = it)
                }
                ToggleRow("الوضع الوثائقي (طابع التاريخ والوقت المباشر)", state.documentaryTimestampMode) {
                    viewModel.toggleOverlayOptions(docTimestamp = it)
                }

                // Hands-Free Smart Triggers
                ToggleRow("التمرير التلقائي عند الكلام (Voice-Activated)", state.voiceActivatedScroll, viewModel::toggleVoiceActivatedScroll)
                ToggleRow("تمرير النص بأزرار رفع/خفض الصوت", state.volumeButtonScrollEnabled, viewModel::toggleVolumeButtonScroll)
                ToggleRow("بدء/إيقاف التسجيل بالتصفيق (Clap Trigger)", state.clapToRecordEnabled, viewModel::toggleClapToRecord)
                ToggleRow("تسجيل تلقائي عند دخول الوجه أو الحركة", state.motionFaceAutoRecordEnabled, viewModel::toggleMotionFaceAutoRecord)

                Text("المدة المستهدفة للتسجيل (${state.targetDurationSec} ثانية)", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.targetDurationSec.toFloat(),
                    onValueChange = { viewModel.setTargetDurationSec(it.toInt()) },
                    valueRange = 15f..300f
                )

                // External Mic Device Picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("مصدر الميكروفون (USB / بلوتوث / داخلي)", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = viewModel::refreshAudioDevices) { Text("تحديث") }
                }
                state.inputDevices.forEach { dev ->
                    FilterChip(
                        selected = state.selectedDeviceId == dev.id,
                        onClick = { viewModel.selectAudioDevice(dev.id) },
                        label = { Text("${dev.name} (${dev.typeLabel})") }
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // Dialogs for New Script / Edit Scene
    if (showNewScriptDialog) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewScriptDialog = false },
            title = { Text("إنشاء سكريبت جديد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان السكريبت") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("نص المشهد الأول") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.createNewScript(title, body)
                    showNewScriptDialog = false
                }, enabled = title.isNotBlank()) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showNewScriptDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showEditSceneDialog) {
        var heading by remember { mutableStateOf(activeScene?.heading ?: "المشهد ${state.scenes.size + 1}") }
        var body by remember { mutableStateOf(activeScene?.bodyText ?: "") }
        var isNew by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showEditSceneDialog = false },
            title = { Text("تحرير نص المشهد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("إضافة كمشهد جديد")
                        Switch(checked = isNew, onCheckedChange = {
                            isNew = it
                            if (it) {
                                heading = "المشهد ${state.scenes.size + 1}"
                                body = ""
                            } else {
                                heading = activeScene?.heading ?: ""
                                body = activeScene?.bodyText ?: ""
                            }
                        })
                    }
                    OutlinedTextField(value = heading, onValueChange = { heading = it }, label = { Text("عنوان المشهد") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("النص العربي") }, minLines = 4)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val targetId = if (isNew) 0L else (activeScene?.id ?: 0L)
                    viewModel.saveScene(targetId, heading, body, 30)
                    showEditSceneDialog = false
                }, enabled = body.isNotBlank()) { Text("حفظ المشهد") }
            },
            dismissButton = { TextButton(onClick = { showEditSceneDialog = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun BadgePill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.25f), shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun publishMp4ToMediaStore(context: android.content.Context, file: File): android.net.Uri? {
    return runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Teleprompter")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { inp -> inp.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }.getOrNull()
}
