package com.example.feature.teleprompter

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.BadgeSuccessMintTranslucent
import com.example.core.theme.BadgeWarningAmber
import com.example.core.theme.BadgeWarningOrange
import com.example.core.theme.FilterCoolBlueTint
import com.example.core.theme.FilterNoirTint
import com.example.core.theme.FilterVividTint
import com.example.core.theme.FilterWarmTint
import com.example.core.theme.HudOverlayScrim
import com.example.data.local.stage10.CameraAndSensorTelemetryEngine
import com.example.data.model.CameraFilterPreset
import com.example.data.model.LiveCameraTelemetry
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetector
import java.util.concurrent.ExecutorService
import kotlin.math.cos
import kotlin.math.sin

@OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
fun TeleprompterCameraPreviewOverlay(
    state: TeleprompterUiState,
    hasCameraPerm: Boolean,
    faceDetector: FaceDetector,
    analysisExecutor: ExecutorService,
    onBound: (ProcessCameraProvider, Camera?, VideoCapture<Recorder>) -> Unit,
    onTelemetry: (LiveCameraTelemetry) -> Unit,
    readLatestState: () -> TeleprompterUiState
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var prevSampledY by remember { mutableStateOf<ByteArray?>(null) }
    var lastAnalysisMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(hasCameraPerm, state.useFrontCamera, previewViewRef, lifecycleOwner) {
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!hasCameraPerm) return@LaunchedEffect
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val provider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
            val selector = if (state.useFrontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
            val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD)).build()
            val vc = VideoCapture.withOutput(recorder)

            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analyzer.setAnalyzer(analysisExecutor) { proxy ->
                val now = System.currentTimeMillis()
                val curState = readLatestState()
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
                    val (motion, nextSampled) = CameraAndSensorTelemetryEngine.computeFrameMotionDelta(prevSampledY, bytes)
                    prevSampledY = nextSampled

                    if (curState.motionFaceAutoRecordEnabled) {
                        val mediaImage = proxy.image
                        if (mediaImage != null) {
                            val inputImg = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                            faceDetector.process(inputImg)
                                .addOnSuccessListener { faces ->
                                    onTelemetry(telemetry.copy(faceDetected = faces.isNotEmpty(), motionScore = motion))
                                }
                                .addOnCompleteListener { proxy.close() }
                            return@setAnalyzer
                        }
                    }
                    onTelemetry(telemetry.copy(faceDetected = false, motionScore = motion))
                }
                proxy.close()
            }

            runCatching {
                provider.unbindAll()
                val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, vc, analyzer)
                onBound(provider, cam, vc)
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

    val tintColor = when (state.filterPreset) {
        CameraFilterPreset.STANDARD -> Color.Transparent
        CameraFilterPreset.CINEMA_WARM -> FilterWarmTint
        CameraFilterPreset.NOIR_BW -> FilterNoirTint
        CameraFilterPreset.COOL_BLUE -> FilterCoolBlueTint
        CameraFilterPreset.VIVID_POP -> FilterVividTint
    }
    if (tintColor != Color.Transparent) {
        Box(modifier = Modifier.fillMaxSize().background(tintColor))
    }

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
            val eyeColor = BadgeWarningAmber.copy(alpha = 0.85f)
            drawLine(eyeColor, Offset(24f, eyeY), Offset(size.width - 24f, eyeY), 2.5f)
            drawCircle(eyeColor, radius = 9f, center = Offset(size.width * 0.5f, eyeY))
        }
        if (state.showHorizonLevel) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.52f
            val rad = Math.toRadians(state.horizonTilt.rollDegrees.toDouble())
            val halfLen = 90f
            val dx = (cos(rad) * halfLen).toFloat()
            val dy = (sin(rad) * halfLen).toFloat()
            val levelColor = if (state.horizonTilt.isLevel) BadgeSuccessMint else BadgeWarningOrange
            drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), 4.5f)
            drawCircle(levelColor, radius = 5f, center = Offset(cx, cy))
        }
    }
}

@Composable
fun LumaHistogramBadge(bins: IntArray, modifier: Modifier = Modifier) {
    Surface(
        color = HudOverlayScrim,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.size(width = 118.dp, height = 56.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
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
            drawPath(path, color = BadgeSuccessMintTranslucent)
        }
    }
}
