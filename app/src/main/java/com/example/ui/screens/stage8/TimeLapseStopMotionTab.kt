package com.example.ui.screens.stage8

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.core.util.LtrContent
import com.example.ui.theme.MonoMetricStyle
import java.io.File
import kotlin.math.roundToInt

@Composable
fun TimeLapseStopMotionTab(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var useFrontCamera by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            onShowMessage("تم رفض إذن الكاميرا — يمكنك استيراد الصور من المعرض لتجميع Stop-Motion")
        }
    }

    val importPhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        viewModel.importFrames(uris)
    }

    fun captureSingleFrame() {
        val cap = imageCapture
        if (cap == null) {
            onShowMessage("الكاميرا غير جاهزة — استورد الصور من المعرض أو أعد المحاولة")
            return
        }
        val outFile = viewModel.createCaptureFrameFile()
        val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
        cap.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    viewModel.appendCapturedFrame(outFile.absolutePath)
                }

                override fun onError(exception: ImageCaptureException) {
                    onShowMessage(exception.message ?: "تعذر التقاط الإطار")
                }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopTimeLapseLoop()
            runCatching { boundProvider?.unbindAll() }
            imageCapture = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Mode Switch: Stop-Motion vs Time-Lapse
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("استوديو Time-Lapse وإيقاف الحركة (Stop-Motion)", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !state.isTimeLapseMode,
                        onClick = { viewModel.setTimeLapseMode(false) },
                        leadingIcon = { Icon(Icons.Rounded.Layers, null, modifier = Modifier.size(18.dp)) },
                        label = { Text("Stop-Motion + Onion Skin") },
                        modifier = Modifier.testTag("mode_stop_motion_chip")
                    )
                    FilterChip(
                        selected = state.isTimeLapseMode,
                        onClick = { viewModel.setTimeLapseMode(true) },
                        leadingIcon = { Icon(Icons.Rounded.Timelapse, null, modifier = Modifier.size(18.dp)) },
                        label = { Text("فاصل زمني آلي") },
                        modifier = Modifier.testTag("mode_timelapse_chip")
                    )
                }
            }
        }

        // CameraX Live Viewfinder + Onion Skin Overlay
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(310.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0A0F1A))
                ) {
                    if (hasCameraPermission && cameraError == null) {
                        LaunchedEffect(hasCameraPermission, useFrontCamera, previewViewRef, lifecycleOwner) {
                            val pv = previewViewRef ?: return@LaunchedEffect
                            val desiredFacing = if (useFrontCamera) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                            val future = ProcessCameraProvider.getInstance(context)
                            future.addListener({
                                runCatching {
                                    val provider = future.get()
                                    boundProvider = provider
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = pv.surfaceProvider
                                    }
                                    val cap = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                        .build()
                                    val selector = CameraSelector.Builder()
                                        .requireLensFacing(desiredFacing)
                                        .build()
                                    provider.unbindAll()
                                    provider.bindToLifecycle(lifecycleOwner, selector, preview, cap)
                                    imageCapture = cap
                                }.onFailure { err ->
                                    cameraError = err.message ?: "تعذر تشغيل الكاميرا"
                                }
                            }, ContextCompat.getMainExecutor(context))
                        }
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    previewViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = cameraError ?: "امنح إذن الكاميرا للتصوير الحي أو استورد صورك",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    cameraError = null
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                modifier = Modifier.testTag("grant_camera_permission_button")
                            ) {
                                Text("تفعيل الكاميرا")
                            }
                        }
                    }

                    // Onion Skin Overlay (Ghost of last captured frame!)
                    val lastFrame = state.capturedFrames.lastOrNull()
                    if (state.onionSkinEnabled && lastFrame != null) {
                        val model: Any = if (lastFrame.startsWith("/")) File(lastFrame) else Uri.parse(lastFrame)
                        AsyncImage(
                            model = model,
                            contentDescription = "طبقة البصلة الشفافة",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(state.onionSkinAlpha)
                        )
                    }

                    // Top status badges
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(shape = RoundedCornerShape(12.dp), color = Color(0xAA000000)) {
                            LtrContent {
                                Text(
                                    text = if (state.isTimeLapseRunning) "REC • ${state.timeLapseCountdownSec}s" else "${state.capturedFrames.size} إطار",
                                    style = MonoMetricStyle.copy(color = Color.White, fontWeight = FontWeight.Bold),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (hasCameraPermission) {
                            IconButton(
                                onClick = { useFrontCamera = !useFrontCamera },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x88000000))
                            ) {
                                Icon(Icons.Rounded.Cameraswitch, contentDescription = "تبديل الكاميرا", tint = Color.White)
                            }
                        }
                    }
                }

                // Controls: Capture / Time-Lapse / Import Photos
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isTimeLapseMode) {
                        Button(
                            onClick = { viewModel.toggleTimeLapseLoop(::captureSingleFrame) },
                            enabled = hasCameraPermission,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("timelapse_toggle_button")
                        ) {
                            Icon(
                                if (state.isTimeLapseRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isTimeLapseRunning) "إيقاف الفاصل الزمني" else "بدء الالتقاط الآلي")
                        }
                    } else {
                        Button(
                            onClick = ::captureSingleFrame,
                            enabled = hasCameraPermission,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stopmotion_snap_button")
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("التقاط إطار")
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            importPhotosLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("import_stopmotion_photos_button")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("استيراد صور")
                    }
                }

                if (state.isTimeLapseMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الفاصل بين اللقطات:", style = MaterialTheme.typography.bodyMedium)
                        LtrContent { Text("${state.timeLapseIntervalSec} sec", style = MonoMetricStyle) }
                    }
                    Slider(
                        value = state.timeLapseIntervalSec.toFloat(),
                        onValueChange = { viewModel.setTimeLapseIntervalSec(it.roundToInt()) },
                        valueRange = 1f..20f
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("طبقة البصلة الشفافة (Onion Skin)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = state.onionSkinEnabled, onCheckedChange = viewModel::setOnionSkinEnabled)
                    }
                    if (state.onionSkinEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("شفافية الشبح:", style = MaterialTheme.typography.bodySmall)
                            LtrContent { Text("${(state.onionSkinAlpha * 100).toInt()}%", style = MonoMetricStyle) }
                        }
                        Slider(
                            value = state.onionSkinAlpha,
                            onValueChange = viewModel::setOnionSkinAlpha,
                            valueRange = 0.1f..0.7f
                        )
                    }
                }
            }
        }

        // Captured Frames Strip & Compile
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
                    Text("الإطارات الملتقطة (${state.capturedFrames.size})", style = MaterialTheme.typography.titleSmall)
                    if (state.capturedFrames.isNotEmpty()) {
                        OutlinedButton(onClick = viewModel::clearCapturedFrames) {
                            Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("مسح الكل")
                        }
                    }
                }

                if (state.capturedFrames.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(state.capturedFrames) { idx, path ->
                            val model: Any = if (path.startsWith("/")) File(path) else Uri.parse(path)
                            Box(
                                modifier = Modifier
                                    .size(78.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            ) {
                                AsyncImage(
                                    model = model,
                                    contentDescription = "إطار ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { viewModel.removeCapturedFrame(idx) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(24.dp)
                                        .background(Color(0x99000000), CircleShape)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "حذف الإطار", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("سرعة التجميع (FPS):", style = MaterialTheme.typography.bodyMedium)
                    LtrContent { Text("${state.stopMotionFps} FPS", style = MonoMetricStyle) }
                }
                Slider(
                    value = state.stopMotionFps.toFloat(),
                    onValueChange = { viewModel.setStopMotionFps(it.roundToInt()) },
                    valueRange = 6f..60f
                )

                Button(
                    onClick = viewModel::compileTimeLapseOrStopMotion,
                    enabled = state.capturedFrames.isNotEmpty() && !state.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("compile_timelapse_button")
                ) {
                    Icon(Icons.Rounded.MovieCreation, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تجميع وحفظ كفيديو MP4")
                }
            }
        }
    }
}
