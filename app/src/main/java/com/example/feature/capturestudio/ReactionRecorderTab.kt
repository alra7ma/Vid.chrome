package com.example.feature.capturestudio

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.theme.HudCameraPlaceholderBg
import com.example.core.ui.SectionHeader
import com.example.data.model.ReactionLayoutMode

@SuppressLint("MissingPermission")
@Composable
fun ReactionRecorderTab(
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

    val sourcePlayer = remember { ExoPlayer.Builder(context).build() }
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

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(HudCameraPlaceholderBg),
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
                            val outFile = viewModel.createReactionCameraFile()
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
