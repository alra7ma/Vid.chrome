package com.example.ui.screens.editor

import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.EditorAspectRatio
import com.example.data.editor.EditorClip
import com.example.data.editor.EditorPipLayer
import com.example.data.editor.EditorProjectState
import com.example.data.editor.NormalizedPathPoint
import com.example.data.editor.SafeZoneOverlayMode
import com.example.data.editor.TimelineEngine
import com.example.data.editor.TransitionType
import com.example.ui.theme.MonoMetricStyle
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun EditorPreviewViewport(
    player: ExoPlayer,
    project: EditorProjectState,
    safeZoneMode: SafeZoneOverlayMode,
    playheadMs: Long,
    isPlaying: Boolean,
    splitCompareEnabled: Boolean = false,
    splitCompareX: Float = 0.5f,
    zebraWarningEnabled: Boolean = false,
    isEyedropperActive: Boolean = false,
    selectedPip: EditorPipLayer? = null,
    isCornerWarpEditActive: Boolean = false,
    isObjectTrackPickMode: Boolean = false,
    isFreehandDrawMode: Boolean = false,
    freehandPendingPoints: List<NormalizedPathPoint> = emptyList(),
    freehandDrawColorArgb: Long = 0xFFFF4D6DL,
    onSplitCompareXChange: (Float) -> Unit = {},
    onEyedropperTap: (Float, Float) -> Unit = { _, _ -> },
    onWarpCornerDrag: (Int, Float, Float) -> Unit = { _, _, _ -> },
    onObjectTrackTap: (Float, Float) -> Unit = { _, _ -> },
    onFreehandPoint: (Float, Float) -> Unit = { _, _ -> },
    onFreehandEnd: () -> Unit = {},
    onTogglePlay: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onAddClipsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalMs = project.totalTimelineDurationMs.coerceAtLeast(1L)
    val previewRatio = if (project.aspectRatio == EditorAspectRatio.FREE || project.aspectRatio.ratioFloat <= 0f) {
        16f / 9f
    } else {
        project.aspectRatio.ratioFloat
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0D14))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
            contentAlignment = Alignment.Center
        ) {
            if (project.clips.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(185.dp)
                        .clickable(onClick = onAddClipsClick)
                        .testTag("editor_empty_add_clip_box")
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("الخط الزمني فارغ — اضغط لإضافة فيديوهات", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "يدعم المسارات المتعددة، القص الذكي، والبروكسي 4K",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(previewRatio.coerceIn(0.48f, 2.4f), matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                this.player = player
                            }
                        },
                        update = { pv ->
                            if (pv.player !== player) pv.player = player
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (safeZoneMode != SafeZoneOverlayMode.NONE) {
                        SafeZoneOverlayCanvas(
                            mode = safeZoneMode,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Interactive Before/After Split Bar
                    if (splitCompareEnabled) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        val normX = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.08f, 0.92f)
                                        onSplitCompareXChange(normX)
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val x = size.width * splitCompareX.coerceIn(0.08f, 0.92f)
                                drawLine(
                                    color = Color(0xFF00E5A3),
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 3f
                                )
                                drawCircle(
                                    color = Color(0xFF00E5A3),
                                    radius = 10f,
                                    center = Offset(x, size.height / 2f)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                MiniBadge("الأصل (قبل)", Color(0xAA000000))
                                MiniBadge("المعدّل (بعد)", Color(0xAA00B894))
                            }
                        }
                    }

                    // Interactive White Balance Eyedropper Overlay
                    if (isEyedropperActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x2200E5A3))
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        onEyedropperTap(nx, ny)
                                    }
                                }
                        ) {
                            MiniBadge(
                                text = "اضغط على منطقة بيضاء لموازنة اللون",
                                bgColor = Color(0xCC0066CC)
                            )
                        }
                    }

                    // Interactive 4-Corner Keystone Perspective Handles on PIP
                    if (isCornerWarpEditActive && selectedPip != null) {
                        val w = selectedPip.perspectiveWarp
                        val corners = listOf(
                            w.topLeftX to w.topLeftY,
                            w.topRightX to w.topRightY,
                            w.bottomLeftX to w.bottomLeftY,
                            w.bottomRightX to w.bottomRightY
                        )
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                            val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val pts = corners.map { (cx, cy) -> Offset(cx * size.width, cy * size.height) }
                                val quadColor = Color(0xFFFFD166)
                                drawLine(quadColor, pts[0], pts[1], 2.5f)
                                drawLine(quadColor, pts[1], pts[3], 2.5f)
                                drawLine(quadColor, pts[3], pts[2], 2.5f)
                                drawLine(quadColor, pts[2], pts[0], 2.5f)
                            }
                            corners.forEachIndexed { idx, (cx, cy) ->
                                val px = (cx * boxW).roundToInt() - 18
                                val py = (cy * boxH).roundToInt() - 18
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(px, py) }
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFFD166))
                                        .border(2.dp, Color.Black, CircleShape)
                                        .pointerInput(idx, selectedPip.id) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val nextX = (cx + dragAmount.x / boxW).coerceIn(-0.15f, 1.15f)
                                                val nextY = (cy + dragAmount.y / boxH).coerceIn(-0.15f, 1.15f)
                                                onWarpCornerDrag(idx, nextX, nextY)
                                            }
                                        }
                                )
                            }
                        }
                    }

                    // Interactive Object Tracking Seed Tap Overlay
                    if (isObjectTrackPickMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x28FFD166))
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val nx = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        onObjectTrackTap(nx, ny)
                                    }
                                }
                        ) {
                            MiniBadge(
                                text = "اضغط على الجسم المتحرك لتتبعه",
                                bgColor = Color(0xCCD97706)
                            )
                        }
                    }

                    // Interactive Freehand Path Drawing Overlay
                    if (isFreehandDrawMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x1800E5A3))
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            onFreehandPoint(
                                                start.x / size.width.toFloat().coerceAtLeast(1f),
                                                start.y / size.height.toFloat().coerceAtLeast(1f)
                                            )
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            onFreehandPoint(
                                                change.position.x / size.width.toFloat().coerceAtLeast(1f),
                                                change.position.y / size.height.toFloat().coerceAtLeast(1f)
                                            )
                                        },
                                        onDragEnd = { onFreehandEnd() }
                                    )
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                if (freehandPendingPoints.size >= 2) {
                                    val path = Path()
                                    path.moveTo(
                                        freehandPendingPoints.first().x * size.width,
                                        freehandPendingPoints.first().y * size.height
                                    )
                                    freehandPendingPoints.drop(1).forEach { pt ->
                                        path.lineTo(pt.x * size.width, pt.y * size.height)
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(freehandDrawColorArgb),
                                        style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                            MiniBadge(
                                text = "ارسم بإصبعك على الشاشة",
                                bgColor = Color(0xCC00B894)
                            )
                        }
                    }

                    // Active technical status pills
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (project.useProxyEditing) {
                            MiniBadge("720p PROXY", Color(0xFF00B894))
                        }
                        if (project.hdrToSdr) {
                            MiniBadge("HDR→SDR", Color(0xFF6C5CE7))
                        }
                        if (zebraWarningEnabled) {
                            MiniBadge("ZEBRA", Color(0xFFD63031))
                        }
                        MiniBadge("${project.targetFps}fps", Color(0xAA000000))
                    }
                }
            }
        }

        // Transport bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = { onSeekMs(0L) },
                enabled = project.clips.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "بداية الخط الزمني", tint = Color.White)
            }

            IconButton(
                onClick = onTogglePlay,
                enabled = project.clips.isNotEmpty(),
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .testTag("editor_play_pause_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل المعاينة",
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }

            IconButton(
                onClick = { onSeekMs(totalMs) },
                enabled = project.clips.isNotEmpty(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "نهاية الخط الزمني", tint = Color.White)
            }

            Slider(
                value = (playheadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { ratio -> onSeekMs((ratio * totalMs).toLong()) },
                enabled = project.clips.isNotEmpty(),
                modifier = Modifier.weight(1f)
            )

            LtrContent {
                Text(
                    text = "${FormatUtils.formatDuration(playheadMs)} / ${FormatUtils.formatDuration(project.totalTimelineDurationMs)}",
                    style = MonoMetricStyle,
                    color = Color.White.copy(alpha = 0.88f)
                )
            }
        }
    }
}

@Composable
private fun MiniBadge(text: String, bgColor: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor
    ) {
        LtrContent {
            Text(
                text = text,
                style = MonoMetricStyle,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun SafeZoneOverlayCanvas(mode: SafeZoneOverlayMode, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeColor = Color.White.copy(alpha = 0.65f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

        when (mode) {
            SafeZoneOverlayMode.RULE_OF_THIRDS -> {
                for (i in 1..2) {
                    val x = (w * i) / 3f
                    val y = (h * i) / 3f
                    drawLine(strokeColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
                    drawLine(strokeColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
                }
            }
            SafeZoneOverlayMode.GOLDEN_RATIO -> {
                val phi = 0.382f
                val x1 = w * phi
                val x2 = w * (1f - phi)
                val y1 = h * phi
                val y2 = h * (1f - phi)
                drawLine(Color(0xCCFFD166), Offset(x1, 0f), Offset(x1, h), strokeWidth = 1.8f, pathEffect = dash)
                drawLine(Color(0xCCFFD166), Offset(x2, 0f), Offset(x2, h), strokeWidth = 1.8f, pathEffect = dash)
                drawLine(Color(0xCCFFD166), Offset(0f, y1), Offset(w, y1), strokeWidth = 1.8f, pathEffect = dash)
                drawLine(Color(0xCCFFD166), Offset(0f, y2), Offset(w, y2), strokeWidth = 1.8f, pathEffect = dash)
            }
            SafeZoneOverlayMode.REELS_SAFE_ZONE -> {
                // Top 14% status + Bottom 24% caption + Right 14% action buttons safe zone
                val topMargin = h * 0.14f
                val bottomMargin = h * 0.24f
                val rightMargin = w * 0.14f
                drawRect(
                    color = Color(0x33FF5964),
                    topLeft = Offset(0f, 0f),
                    size = Size(w, topMargin)
                )
                drawRect(
                    color = Color(0x33FF5964),
                    topLeft = Offset(0f, h - bottomMargin),
                    size = Size(w, bottomMargin)
                )
                drawRect(
                    color = Color(0xCC00E5A3),
                    topLeft = Offset(w * 0.04f, topMargin),
                    size = Size(w - rightMargin - w * 0.04f, h - topMargin - bottomMargin),
                    style = Stroke(width = 2f, pathEffect = dash)
                )
            }
            SafeZoneOverlayMode.NONE -> Unit
        }
    }
}

@Composable
fun MultiTrackTimelinePanel(
    project: EditorProjectState,
    selectedClipId: String?,
    selectedPipId: String? = null,
    multiSelectedIds: Set<String>,
    playheadMs: Long,
    pxPerSec: Float,
    beatSnapEnabled: Boolean,
    thumbnailsByClipId: Map<String, List<Bitmap>>,
    onZoomChange: (Float) -> Unit,
    onSeekMs: (Long) -> Unit,
    onSelectClip: (String) -> Unit,
    onSelectPip: (String) -> Unit = {},
    onToggleMultiSelectClip: (String) -> Unit,
    onAddVideoClick: () -> Unit,
    onAddAudioClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    var liveZoom by remember(pxPerSec) { mutableFloatStateOf(pxPerSec) }
    val totalMs = project.totalTimelineDurationMs.coerceAtLeast(10_000L)
    val contentWidthDp = ((totalMs / 1000f) * liveZoom).coerceAtLeast(360f).dp
    val beatMs = TimelineEngine.beatIntervalMs(project.bpm)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    if (zoom != 1f) {
                        liveZoom = (liveZoom * zoom).coerceIn(24f, 180f)
                        onZoomChange(liveZoom)
                    }
                }
            }
            .testTag("multi_track_timeline")
    ) {
        // Timeline header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "الخط الزمني (تكبير بإصبعين) • ${project.clips.size} مقاطع",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LtrContent {
                Text(
                    text = "${project.bpm} BPM ${if (beatSnapEnabled) "• Snap ON" else ""}",
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Scrollable Multi-Track Area (Ruler + V2 Overlays + V1 Video + A1 Audio)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(bottom = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(contentWidthDp + 48.dp)
                    .padding(horizontal = 12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Beat-Locked Grid Ruler
                    Canvas(
                        modifier = Modifier
                            .width(contentWidthDp)
                            .height(24.dp)
                            .pointerInput(liveZoom, totalMs) {
                                detectTapGestures { offset ->
                                    val pxPerMs = with(density) { (liveZoom.dp.toPx()) / 1000f }
                                    val tappedMs = (offset.x / pxPerMs).toLong().coerceIn(0L, totalMs)
                                    onSeekMs(tappedMs)
                                }
                            }
                    ) {
                        val pxPerMs = size.width / totalMs.toFloat()
                        drawLine(
                            color = Color.Gray.copy(alpha = 0.4f),
                            start = Offset(0f, size.height),
                            end = Offset(size.width, size.height),
                            strokeWidth = 1.5f
                        )
                        // Beat grid ticks
                        var beatPos = project.beatOffsetMs
                        while (beatPos <= totalMs) {
                            val x = beatPos * pxPerMs
                            drawLine(
                                color = Color(0xFF00D2A0).copy(alpha = 0.7f),
                                start = Offset(x, size.height * 0.45f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.6f
                            )
                            beatPos += beatMs
                        }
                        // Second ticks
                        var secPos = 0L
                        while (secPos <= totalMs) {
                            val x = secPos * pxPerMs
                            drawLine(
                                color = Color.LightGray.copy(alpha = 0.75f),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height * 0.55f),
                                strokeWidth = 2f
                            )
                            secPos += 1_000L
                        }
                    }

                    // V2-PIP Video Layers Track
                    if (project.pipLayers.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(28.dp)
                        ) {
                            project.pipLayers.forEach { pip ->
                                val offsetDp = ((pip.timelineStartMs / 1000f) * liveZoom).dp
                                val widthDp = ((pip.durationMs / 1000f) * liveZoom).coerceAtLeast(62f).dp
                                val pipSelected = pip.id == selectedPipId
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (pipSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier
                                        .offset(x = offsetDp)
                                        .width(widthDp)
                                        .height(26.dp)
                                        .clickable { onSelectPip(pip.id) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Layers,
                                            contentDescription = null,
                                            tint = if (pipSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = "PIP: ${pip.title}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (pipSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // V2 Linked Overlay Layers Track
                    if (project.overlayLayers.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(26.dp)
                        ) {
                            project.overlayLayers.forEach { layer ->
                                val offsetDp = ((layer.timelineStartMs / 1000f) * liveZoom).dp
                                val widthDp = ((layer.durationMs / 1000f) * liveZoom).coerceAtLeast(54f).dp
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier
                                        .offset(x = offsetDp)
                                        .width(widthDp)
                                        .height(24.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Text(
                                            text = layer.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Stage 6 Subtitles / Text / Chapters Track Strip
                    if (project.subtitleCues.isNotEmpty() || project.chapterMarkers.isNotEmpty() || project.textOverlays.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(24.dp)
                        ) {
                            project.subtitleCues.forEach { cue ->
                                val offsetDp = ((cue.startMs / 1000f) * liveZoom).dp
                                val widthDp = (((cue.endMs - cue.startMs) / 1000f) * liveZoom).coerceAtLeast(48f).dp
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF1F4E5F),
                                    modifier = Modifier
                                        .offset(x = offsetDp)
                                        .width(widthDp)
                                        .height(22.dp)
                                ) {
                                    Text(
                                        text = cue.text,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            project.chapterMarkers.forEach { ch ->
                                val offsetDp = ((ch.startMs / 1000f) * liveZoom).dp
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xFF00B894),
                                    modifier = Modifier
                                        .offset(x = offsetDp)
                                        .height(20.dp)
                                        .clickable { onSeekMs(ch.startMs) }
                                ) {
                                    Text(
                                        text = "★ ${ch.title}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Black,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }

                    // V1 Video Clips Track with Filmstrips
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(62.dp)
                        ) {
                            project.clips.forEach { clip ->
                                val xOffsetDp = ((clip.timelineStartMs / 1000f) * liveZoom).dp
                                val clipWidthDp = ((clip.effectiveDurationMs / 1000f) * liveZoom).coerceAtLeast(66f).dp
                                TimelineClipBlock(
                                    clip = clip,
                                    isSelected = clip.id == selectedClipId,
                                    isMultiSelected = clip.id in multiSelectedIds,
                                    thumbnails = thumbnailsByClipId[clip.id].orEmpty(),
                                    onClick = { onSelectClip(clip.id) },
                                    onLongPress = { onToggleMultiSelectClip(clip.id) },
                                    modifier = Modifier
                                        .offset(x = xOffsetDp)
                                        .width(clipWidthDp)
                                        .height(60.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .size(width = 48.dp, height = 56.dp)
                                .clickable(onClick = onAddVideoClick)
                                .testTag("timeline_add_video_chip")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Add, contentDescription = "إضافة فيديو")
                            }
                        }
                    }

                    // A1 Audio Track
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(contentWidthDp)
                                .height(32.dp)
                        ) {
                            if (project.audioLayers.isEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .width(180.dp)
                                        .height(30.dp)
                                        .clickable(onClick = onAddAudioClick)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text("+ إضافة موسيقى / صوت (A1)", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            } else {
                                project.audioLayers.forEach { audio ->
                                    val xDp = ((audio.timelineStartMs / 1000f) * liveZoom).dp
                                    val wDp = ((audio.durationMs / 1000f) * liveZoom).coerceAtLeast(80f).dp
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier
                                            .offset(x = xDp)
                                            .width(wDp)
                                            .height(30.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Audiotrack, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = audio.title,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Red Playhead Needle across all tracks
                val playheadPx = with(density) { ((playheadMs / 1000f) * liveZoom).dp.toPx() }.roundToInt()
                Box(
                    modifier = Modifier
                        .offset { IntOffset(playheadPx, 0) }
                        .width(2.5.dp)
                        .height(145.dp)
                        .background(Color(0xFFFF4D6D))
                )
            }
        }
    }
}

@Composable
private fun TimelineClipBlock(
    clip: EditorClip,
    isSelected: Boolean,
    isMultiSelected: Boolean,
    thumbnails: List<Bitmap>,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isMultiSelected -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    clip.isProcedural -> Color(0xFF165B6D)
                    clip.isCompound -> MaterialTheme.colorScheme.tertiaryContainer
                    clip.isFreezeFrame -> Color(0xFF2B4C7E)
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                }
            )
            .border(width = if (isSelected || isMultiSelected) 2.5.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(10.dp))
            .pointerInput(clip.id) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongPress() }
                )
            }
    ) {
        if (thumbnails.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxSize()) {
                thumbnails.forEach { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }

        // Scrim & Badges
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Text(
                text = clip.title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart)
            )

            LtrContent {
                Text(
                    text = buildString {
                        append(FormatUtils.formatDuration(clip.effectiveDurationMs))
                        if (clip.speed != 1f) append(" ${String.format(java.util.Locale.US, "%.1fx", clip.speed)}")
                        if (clip.isReversed) append(" REV")
                        if (clip.isBoomerang) append(" BOOM")
                        if (clip.isCompound) append(" CMP")
                        if (clip.isProcedural) append(" GL")
                        if (clip.keyframes.isNotEmpty()) append(" ◆${clip.keyframes.size}")
                        if (clip.transitionOut.type != TransitionType.NONE) append(" ⇄")
                        if (clip.shaderEffects.isNotEmpty()) append(" FX${clip.shaderEffects.size}")
                    },
                    style = MonoMetricStyle,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            }

            if (isMultiSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "محدد للدمج المركب",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.BottomEnd)
                )
            }
        }
    }
}
