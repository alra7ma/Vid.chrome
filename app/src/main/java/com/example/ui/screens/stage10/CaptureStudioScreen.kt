package com.example.ui.screens.stage10

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoCall
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.stage10.ReactionLayoutMode
import com.example.data.stage10.ScreenRecordAudioSource
import com.example.data.stage10.ScreenRecordResolution
import com.example.data.stage10.ScreenRecordStatus
import com.example.data.stage10.SelfieSegMode
import com.example.service.ScreenRecordService
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoMetricStyle
import java.io.File
import kotlin.math.roundToInt

/**
 * In-app draggable Floating Control Pill HUD shown while Screen Recording is active/paused.
 */
@Composable
fun GlobalScreenRecordFloatingHud(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val session by ScreenRecordService.sessionState.collectAsStateWithLifecycle()
    val showHud = session.config.showFloatingHud &&
        (session.status == ScreenRecordStatus.RECORDING || session.status == ScreenRecordStatus.PAUSED)

    var offsetX by remember { mutableFloatStateOf(20f) }
    var offsetY by remember { mutableFloatStateOf(160f) }

    AnimatedVisibility(visible = showHud, modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xEE101722),
            shadowElevation = 8.dp,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX += dragAmount.x
                        offsetY += dragAmount.y
                    }
                }
                .testTag("screen_record_floating_hud")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (session.status == ScreenRecordStatus.PAUSED) Color(0xFFFFD166) else Color(0xFFFF3B30)
                        )
                )
                LtrContent {
                    Text(
                        text = FormatUtils.formatDuration(session.elapsedMs),
                        style = MonoMetricStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
                IconButton(
                    onClick = {
                        val action = if (session.status == ScreenRecordStatus.PAUSED) {
                            ScreenRecordService.ACTION_RESUME
                        } else {
                            ScreenRecordService.ACTION_PAUSE
                        }
                        ScreenRecordService.sendCommand(context, action)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (session.status == ScreenRecordStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = "إيقاف/استئناف تسجيل الشاشة",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { ScreenRecordService.sendCommand(context, ScreenRecordService.ACTION_STOP) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "إنهاء تسجيل الشاشة",
                        tint = Color(0xFFFF5252),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureStudioScreen(
    viewModel: CaptureStudioViewModel,
    initialTab: Int = 0,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onOpenTeleprompter: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val screenSession by viewModel.screenSessionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        viewModel.startScreenRecordingFromProjection(res.resultCode, res.data)
    }

    val audioNotifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val tabs = listOf("مسجل الشاشة", "ردة الفعل", "الكلاكيت 1kHz", "عزل الخلفية")

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("capture_studio_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("استوديو التصوير والتسجيل (المرحلة 10)") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("capture_back_btn")) {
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
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) }
                    )
                }
            }

            when (selectedTab) {
                0 -> ScreenRecorderTab(
                    state = state,
                    session = screenSession,
                    viewModel = viewModel,
                    onLaunchMediaProjection = {
                        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            perms += Manifest.permission.POST_NOTIFICATIONS
                        }
                        val needsPrompt = perms.any {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (needsPrompt) {
                            audioNotifPermLauncher.launch(perms.toTypedArray())
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo,
                    onOpenTeleprompter = onOpenTeleprompter
                )
                1 -> ReactionRecorderTab(
                    state = state,
                    viewModel = viewModel,
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo
                )
                2 -> ClapperboardSlateTab(
                    state = state,
                    viewModel = viewModel
                )
                else -> SelfieSegmentationTab(
                    state = state,
                    viewModel = viewModel,
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenRecorderTab(
    state: CaptureStudioUiState,
    session: com.example.data.stage10.ScreenRecordSessionState,
    viewModel: CaptureStudioViewModel,
    onLaunchMediaProjection: () -> Unit,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onOpenTeleprompter: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = "مسجل الشاشة الاحترافي (MediaProjection)",
                        subtitle = "خدمة Foreground مستقرة مع زر تحكم عائم وإرسال مباشر للمحرر"
                    )

                    Text("الدقة:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScreenRecordResolution.entries.forEach { res ->
                            FilterChip(
                                selected = state.screenConfig.resolution == res,
                                onClick = { viewModel.updateScreenResolution(res) },
                                label = { Text(res.label) }
                            )
                        }
                    }

                    Text("معدل الإطارات (FPS):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = state.screenConfig.fps == fps,
                                onClick = { viewModel.updateScreenFps(fps) },
                                label = { LtrContent { Text("$fps FPS") } }
                            )
                        }
                    }

                    Text("مصدر الصوت:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScreenRecordAudioSource.entries.forEach { src ->
                            FilterChip(
                                selected = state.screenConfig.audioSource == src,
                                onClick = { viewModel.updateScreenAudioSource(src) },
                                label = { Text(src.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("إظهار شريط التحكم العائم داخل التطبيق", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.screenConfig.showFloatingHud,
                            onCheckedChange = viewModel::toggleFloatingHud
                        )
                    }

                    // Active session controls or Start button
                    when (session.status) {
                        ScreenRecordStatus.RECORDING, ScreenRecordStatus.PAUSED -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LtrContent {
                                    Text(
                                        text = FormatUtils.formatDuration(session.elapsedMs),
                                        style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (session.status == ScreenRecordStatus.PAUSED) {
                                            viewModel.resumeScreenRecording()
                                        } else {
                                            viewModel.pauseScreenRecording()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (session.status == ScreenRecordStatus.PAUSED) "استئناف" else "إيقاف مؤقت")
                                }
                                Button(
                                    onClick = viewModel::stopScreenRecording,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("إنهاء وحفظ")
                                }
                            }
                        }
                        ScreenRecordStatus.SAVING -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("جاري حفظ ملف التسجيل...", style = MaterialTheme.typography.bodySmall)
                        }
                        else -> {
                            Button(
                                onClick = onLaunchMediaProjection,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("start_screen_record_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ScreenShare, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء تسجيل الشاشة الآن")
                            }
                        }
                    }

                    if (session.status == ScreenRecordStatus.ERROR && !session.errorMessage.isNullOrBlank()) {
                        Text(
                            text = session.errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (session.status == ScreenRecordStatus.COMPLETED && session.outputUriString.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("تم حفظ تسجيل الشاشة بنجاح!", style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    FilledTonalButton(
                                        onClick = { onPlayVideo(session.outputUriString, "تسجيل الشاشة") },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("تشغيل")
                                    }
                                    Button(
                                        onClick = { onOpenEditor(session.outputUriString) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("إرسال للمحرر")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.clickable(onClick = onOpenTeleprompter)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.VideoCall, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("الانتقال إلى كاميرا المُلَقّن الاحترافية (Teleprompter)", style = MaterialTheme.typography.titleSmall)
                        Text("نصوص عربية مع الإملاء الصوتي، المرآة، التصفيق، الزيبرا، وFocus Peaking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun ReactionRecorderTab(
    state: CaptureStudioUiState,
    viewModel: CaptureStudioViewModel,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCamMic by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCamMic = grants.values.all { it }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.setReactionSourceVideo(uri.toString())
        }
    }

    val sourcePlayer = remember {
        ExoPlayer.Builder(context).build()
    }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRec by remember { mutableStateOf<Recording?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var reactionPreviewView by remember { mutableStateOf<PreviewView?>(null) }

    LaunchedEffect(state.sourceReactionVideoUri) {
        if (state.sourceReactionVideoUri.isNotBlank()) {
            sourcePlayer.setMediaItem(MediaItem.fromUri(Uri.parse(state.sourceReactionVideoUri)))
            sourcePlayer.prepare()
            sourcePlayer.playWhenReady = false
        }
    }

    LaunchedEffect(hasCamMic, reactionPreviewView, lifecycleOwner) {
        val pv = reactionPreviewView ?: return@LaunchedEffect
        if (!hasCamMic) return@LaunchedEffect
        val fut = ProcessCameraProvider.getInstance(context)
        fut.addListener({
            val provider = runCatching { fut.get() }.getOrNull() ?: return@addListener
            boundProvider = provider
            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
            val vc = VideoCapture.withOutput(
                Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
            )
            videoCapture = vc
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    vc
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRec?.stop() }
            runCatching { boundProvider?.unbindAll() }
            videoCapture = null
            sourcePlayer.release()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "مسجل فيديو ردة الفعل (Reaction Video)",
                subtitle = "شغّل الفيديو الأصلي مع تسجيل الكاميرا الأمامية وصوتك ثم ادمجهما في MP4"
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("اختيار فيديو محلي")
                }
                if (!hasCamMic) {
                    Button(
                        onClick = {
                            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تفعيل الكاميرا")
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Left/Top: Source Video ExoPlayer
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = sourcePlayer
                                useController = true
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Right/Bottom: Live Front CameraX Preview
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF141820)),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCamMic) {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    reactionPreviewView = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("الكاميرا الأمامية", color = Color.White.copy(alpha = 0.7f))
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReactionLayoutMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.reactionLayout == mode,
                        onClick = { viewModel.setReactionLayout(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val existing = activeRec
                        if (existing != null) {
                            existing.stop()
                            activeRec = null
                            sourcePlayer.pause()
                        } else {
                            val vc = videoCapture ?: return@Button
                            val outFile = File(context.cacheDir, "ReactionCam_${System.currentTimeMillis()}.mp4")
                            sourcePlayer.seekTo(0)
                            sourcePlayer.play()
                            activeRec = vc.output.prepareRecording(context, FileOutputOptions.Builder(outFile).build())
                                .withAudioEnabled()
                                .start(ContextCompat.getMainExecutor(context)) { ev ->
                                    when (ev) {
                                        is VideoRecordEvent.Start -> viewModel.setReactionRecordingActive(true)
                                        is VideoRecordEvent.Finalize -> {
                                            activeRec = null
                                            if (!ev.hasError()) {
                                                viewModel.onReactionCameraRecorded(outFile.absolutePath)
                                            } else {
                                                viewModel.setReactionRecordingActive(false)
                                            }
                                        }
                                    }
                                }
                        }
                    },
                    enabled = hasCamMic && state.sourceReactionVideoUri.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isRecordingReaction) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        if (state.isRecordingReaction) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isRecordingReaction) "إيقاف التسجيل" else "بدء تسجيل ردة الفعل")
                }

                FilledTonalButton(
                    onClick = viewModel::mergeReactionVideoNow,
                    enabled = !state.isMergingReaction && state.recordedReactionCameraPath.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Merge, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isMergingReaction) "جاري الدمج..." else "دمج المقطعين")
                }
            }

            if (state.isMergingReaction) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { state.reactionMergeProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (state.reactionOutputUri.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onPlayVideo(state.reactionOutputUri, "فيديو ردة الفعل") },
                        modifier = Modifier.weight(1f)
                    ) { Text("تشغيل النتيجة") }
                    Button(
                        onClick = { onOpenEditor(state.reactionOutputUri) },
                        modifier = Modifier.weight(1f)
                    ) { Text("فتح في المحرر") }
                }
            }
        }
    }
}

@Composable
private fun ClapperboardSlateTab(
    state: CaptureStudioUiState,
    viewModel: CaptureStudioViewModel
) {
    val armRotation by animateFloatAsState(
        targetValue = if (state.slateClapClosed) 0f else -24f,
        label = "clapperArm"
    )

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (state.slateFlashActive) Color.White else Color(0xFF111622)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Animated Black & White Cinema Clapper Arm
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .graphicsLayer {
                                rotationZ = armRotation
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A1F2C))
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stripes = 7
                            val sw = size.width / stripes
                            for (i in 0 until stripes) {
                                if (i % 2 == 0) {
                                    drawLine(
                                        color = Color.White,
                                        start = Offset(i * sw, size.height),
                                        end = Offset((i + 0.7f) * sw, 0f),
                                        strokeWidth = sw * 0.45f
                                    )
                                }
                            }
                        }
                    }

                    // Slate Info Grid
                    Surface(
                        color = Color(0xFF0A0D14),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = state.slate.productionTitle,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF00E5A3)
                            )
                            LtrContent {
                                Text(
                                    text = state.slateClockText,
                                    style = MonoMetricStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                SlateCell("SCENE", state.slate.sceneNumber)
                                SlateCell("TAKE", state.slate.takeNumber.toString())
                                SlateCell("ROLL", state.slate.rollName)
                                SlateCell("FPS", state.slate.fpsLabel)
                            }
                            Text(
                                text = "المخرج: ${state.slate.directorName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Button(
                        onClick = viewModel::triggerClapWith1KhzBeep,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E5A3), contentColor = Color.Black),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("clapperboard_clap_button")
                    ) {
                        Text("نقرة الكلاكيت + نبضة المزامنة 1kHz", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("تعديل بيانات اللوح السينمائي", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = state.slate.productionTitle,
                        onValueChange = { viewModel.updateSlate(production = it) },
                        label = { Text("اسم الإنتاج") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.slate.sceneNumber,
                            onValueChange = { viewModel.updateSlate(scene = it) },
                            label = { Text("رقم المشهد") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = state.slate.takeNumber.toString(),
                            onValueChange = { viewModel.updateSlate(take = it.toIntOrNull() ?: 1) },
                            label = { Text("رقم اللقطة Take") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = state.slate.directorName,
                        onValueChange = { viewModel.updateSlate(director = it) },
                        label = { Text("المخرج / المصور") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SlateCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
        LtrContent {
            Text(value, style = MonoMetricStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = Color(0xFFFFD166))
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelfieSegmentationTab(
    state: CaptureStudioUiState,
    viewModel: CaptureStudioViewModel,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationTarget(uri.toString(), isVideo = false)
    }
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationTarget(uri.toString(), isVideo = true)
    }
    val bgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationCustomBg(uri.toString())
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = "عزل وتفريغ الخلفية محلياً (Google ML Kit Selfie Segmentation)",
                        subtitle = "يعمل 100% بدون إنترنت: تمويه الخلفية، استبدالها بصورة، أو تصدير PNG شفاف"
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("صورة سيلفي")
                        }
                        FilledTonalButton(
                            onClick = {
                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("فيديو متكلم")
                        }
                    }

                    Text("وضع العزل:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelfieSegMode.entries.forEach { m ->
                            FilterChip(
                                selected = state.segMode == m,
                                onClick = { viewModel.setSegmentationMode(m) },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    if (state.segMode == SelfieSegMode.BLUR_BACKGROUND) {
                        Text("شدة تمويه الخلفية: ${state.segBlurRadius}", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = state.segBlurRadius.toFloat(),
                            onValueChange = { viewModel.setSegmentationBlurRadius(it.toInt()) },
                            valueRange = 4f..24f
                        )
                    }

                    if (state.segMode == SelfieSegMode.CUSTOM_BACKGROUND) {
                        FilledTonalButton(
                            onClick = {
                                bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (state.segCustomBgUri.isBlank()) "اختيار صورة الخلفية الجديدة" else "تم اختيار الخلفية البديلة ✓"
                            )
                        }
                    }

                    Button(
                        onClick = viewModel::runOfflineSelfieSegmentation,
                        enabled = !state.isSegmenting && state.segTargetUri.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("run_selfie_seg_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (state.isSegmenting) "جاري المعالجة المحلية..." else "تنفيذ عزل الخلفية بالذكاء المحلي")
                    }

                    if (state.isSegmenting && state.segIsVideo) {
                        LinearProgressIndicator(
                            progress = { state.segProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    state.segPreviewBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "نتيجة عزل الخلفية",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1C2331)),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }

                    if (state.segOutputUri.isNotBlank() && state.segIsVideo) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { onPlayVideo(state.segOutputUri, "فيديو بعزل الخلفية") },
                                modifier = Modifier.weight(1f)
                            ) { Text("تشغيل الفيديو") }
                            Button(
                                onClick = { onOpenEditor(state.segOutputUri) },
                                modifier = Modifier.weight(1f)
                            ) { Text("فتح في المحرر") }
                        }
                    }
                }
            }
        }
    }
}
