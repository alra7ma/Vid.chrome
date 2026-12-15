package com.example.feature.editor

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.theme.BadgeDangerCrimson
import com.example.core.theme.BadgeIndigo
import com.example.core.theme.BadgeTealTrack
import com.example.core.theme.HudBlackScrim
import com.example.core.theme.HudViewerBackground
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.SafeZoneOverlayMode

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
    val previewRatio = if (project.aspectRatio == EditorAspectRatio.FREE || project.aspectRatio.ratioFloat <= 0f) 16f / 9f else project.aspectRatio.ratioFloat

    Column(
        modifier = modifier.fillMaxWidth().background(HudViewerBackground).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(210.dp), contentAlignment = Alignment.Center) {
            if (project.clips.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().height(185.dp).clickable(onClick = onAddClipsClick).testTag("editor_empty_add_clip_box")
                ) {
                    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("الخط الزمني فارغ — اضغط لإضافة فيديوهات", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("يدعم المسارات المتعددة، القص الذكي، والبروكسي 4K", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                this.player = player
                            }
                        },
                        update = { pv -> if (pv.player !== player) pv.player = player },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (safeZoneMode != SafeZoneOverlayMode.NONE) SafeZoneOverlayCanvas(safeZoneMode, Modifier.fillMaxSize())
                    if (splitCompareEnabled) SplitCompareOverlay(splitCompareX, onSplitCompareXChange)
                    if (isEyedropperActive) EyedropperTapOverlay(onEyedropperTap)
                    if (isCornerWarpEditActive && selectedPip != null) CornerWarpOverlay(selectedPip, onWarpCornerDrag)
                    if (isObjectTrackPickMode) ObjectTrackPickOverlay(onObjectTrackTap)
                    if (isFreehandDrawMode) FreehandDrawOverlay(freehandPendingPoints, freehandDrawColorArgb, onFreehandPoint, onFreehandEnd)

                    Row(modifier = Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (project.useProxyEditing) MiniBadge("720p PROXY", BadgeTealTrack)
                        if (project.hdrToSdr) MiniBadge("HDR→SDR", BadgeIndigo)
                        if (zebraWarningEnabled) MiniBadge("ZEBRA", BadgeDangerCrimson)
                        MiniBadge("${project.targetFps}fps", HudBlackScrim)
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { onSeekMs(0L) }, enabled = project.clips.isNotEmpty(), modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "بداية الخط الزمني", tint = Color.White)
            }
            IconButton(onClick = onTogglePlay, enabled = project.clips.isNotEmpty(), modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.primary, CircleShape).testTag("editor_play_pause_button")) {
                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل المعاينة", tint = MaterialTheme.colorScheme.onPrimary)
            }
            IconButton(onClick = { onSeekMs(totalMs) }, enabled = project.clips.isNotEmpty(), modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "نهاية الخط الزمني", tint = Color.White)
            }
            Slider(value = (playheadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f), onValueChange = { r -> onSeekMs((r * totalMs).toLong()) }, enabled = project.clips.isNotEmpty(), modifier = Modifier.weight(1f))
            LtrContent {
                Text("${FormatUtils.formatDuration(playheadMs)} / ${FormatUtils.formatDuration(project.totalTimelineDurationMs)}", style = MonoMetricStyle, color = Color.White.copy(alpha = 0.88f))
            }
        }
    }
}
