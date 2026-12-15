package com.example.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.theme.BadgeBlueDeep
import com.example.core.theme.BadgePlayheadPink
import com.example.core.theme.BadgeSubtitleDeep
import com.example.core.theme.BadgeTealBright
import com.example.core.theme.BadgeTealDeep
import com.example.core.theme.BadgeTealTrack
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.local.editor.TimelineEngine
import com.example.data.model.EditorClip
import com.example.data.model.EditorProjectState
import com.example.data.model.TransitionType
import java.util.Locale
import kotlin.math.roundToInt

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
                    if (zoom != 1f) { liveZoom = (liveZoom * zoom).coerceIn(24f, 180f); onZoomChange(liveZoom) }
                }
            }
            .testTag("multi_track_timeline")
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("الخط الزمني (تكبير بإصبعين) • ${project.clips.size} مقاطع", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LtrContent { Text("${project.bpm} BPM ${if (beatSnapEnabled) "• Snap ON" else ""}", style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary) }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().horizontalScroll(scrollState).padding(bottom = 8.dp)) {
            Box(modifier = Modifier.width(contentWidthDp + 48.dp).padding(horizontal = 12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BeatRulerCanvas(project.beatOffsetMs, beatMs, totalMs, liveZoom, contentWidthDp, onSeekMs)

                    if (project.pipLayers.isNotEmpty()) {
                        Box(modifier = Modifier.width(contentWidthDp).height(28.dp)) {
                            project.pipLayers.forEach { pip ->
                                val pipSel = pip.id == selectedPipId
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (pipSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.offset(x = ((pip.timelineStartMs / 1000f) * liveZoom).dp).width(((pip.durationMs / 1000f) * liveZoom).coerceAtLeast(62f).dp).height(26.dp).clickable { onSelectPip(pip.id) }
                                ) {
                                    Row(modifier = Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = if (pipSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(12.dp))
                                        Text("PIP: ${pip.title}", style = MaterialTheme.typography.labelSmall, color = if (pipSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (project.overlayLayers.isNotEmpty()) {
                        Box(modifier = Modifier.width(contentWidthDp).height(26.dp)) {
                            project.overlayLayers.forEach { layer ->
                                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.offset(x = ((layer.timelineStartMs / 1000f) * liveZoom).dp).width(((layer.durationMs / 1000f) * liveZoom).coerceAtLeast(54f).dp).height(24.dp)) {
                                    Row(modifier = Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Text(layer.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (project.subtitleCues.isNotEmpty() || project.chapterMarkers.isNotEmpty() || project.textOverlays.isNotEmpty()) {
                        Box(modifier = Modifier.width(contentWidthDp).height(24.dp)) {
                            project.subtitleCues.forEach { cue ->
                                Surface(shape = RoundedCornerShape(6.dp), color = BadgeSubtitleDeep, modifier = Modifier.offset(x = ((cue.startMs / 1000f) * liveZoom).dp).width((((cue.endMs - cue.startMs) / 1000f) * liveZoom).coerceAtLeast(48f).dp).height(22.dp)) {
                                    Text(cue.text, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                }
                            }
                            project.chapterMarkers.forEach { ch ->
                                Surface(shape = RoundedCornerShape(4.dp), color = BadgeTealTrack, modifier = Modifier.offset(x = ((ch.startMs / 1000f) * liveZoom).dp).height(20.dp).clickable { onSeekMs(ch.startMs) }) {
                                    Text("★ ${ch.title}", style = MaterialTheme.typography.labelSmall, color = Color.Black, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                }
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(modifier = Modifier.width(contentWidthDp).height(62.dp)) {
                            project.clips.forEach { clip ->
                                TimelineClipBlock(
                                    clip = clip, isSelected = clip.id == selectedClipId, isMultiSelected = clip.id in multiSelectedIds,
                                    thumbnails = thumbnailsByClipId[clip.id].orEmpty(), onClick = { onSelectClip(clip.id) }, onLongPress = { onToggleMultiSelectClip(clip.id) },
                                    modifier = Modifier.offset(x = ((clip.timelineStartMs / 1000f) * liveZoom).dp).width(((clip.effectiveDurationMs / 1000f) * liveZoom).coerceAtLeast(66f).dp).height(60.dp)
                                )
                            }
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(48.dp, 56.dp).clickable(onClick = onAddVideoClick).testTag("timeline_add_video_chip")) {
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, contentDescription = "إضافة فيديو") }
                        }
                    }

                    TimelineAudioTrackRow(project, liveZoom, contentWidthDp, onAddAudioClick)
                }

                val playheadPx = with(density) { ((playheadMs / 1000f) * liveZoom).dp.toPx() }.roundToInt()
                Box(modifier = Modifier.offset { IntOffset(playheadPx, 0) }.width(2.5.dp).height(145.dp).background(BadgePlayheadPink))
            }
        }
    }
}

@Composable
private fun BeatRulerCanvas(beatOffsetMs: Long, beatMs: Long, totalMs: Long, liveZoom: Float, contentWidthDp: Dp, onSeekMs: (Long) -> Unit) {
    val density = LocalDensity.current
    Canvas(
        modifier = Modifier.width(contentWidthDp).height(24.dp).pointerInput(liveZoom, totalMs) {
            detectTapGestures { offset ->
                val pxPerMs = with(density) { (liveZoom.dp.toPx()) / 1000f }
                onSeekMs((offset.x / pxPerMs).toLong().coerceIn(0L, totalMs))
            }
        }
    ) {
        val pxPerMs = size.width / totalMs.toFloat()
        drawLine(Color.Gray.copy(alpha = 0.4f), Offset(0f, size.height), Offset(size.width, size.height), 1.5f)
        var beatPos = beatOffsetMs
        while (beatPos <= totalMs) {
            val x = beatPos * pxPerMs
            drawLine(BadgeTealBright.copy(alpha = 0.7f), Offset(x, size.height * 0.45f), Offset(x, size.height), 1.6f)
            beatPos += beatMs
        }
        var secPos = 0L
        while (secPos <= totalMs) {
            val x = secPos * pxPerMs
            drawLine(Color.LightGray.copy(alpha = 0.75f), Offset(x, 0f), Offset(x, size.height * 0.55f), 2f)
            secPos += 1_000L
        }
    }
}

@Composable
private fun TimelineAudioTrackRow(project: EditorProjectState, liveZoom: Float, contentWidthDp: Dp, onAddAudioClick: () -> Unit) {
    Box(modifier = Modifier.width(contentWidthDp).height(32.dp)) {
        if (project.audioLayers.isEmpty()) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.width(180.dp).height(30.dp).clickable(onClick = onAddAudioClick)) {
                Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("+ إضافة موسيقى / صوت (A1)", style = MaterialTheme.typography.labelSmall)
                }
            }
        } else {
            project.audioLayers.forEach { audio ->
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.offset(x = ((audio.timelineStartMs / 1000f) * liveZoom).dp).width(((audio.durationMs / 1000f) * liveZoom).coerceAtLeast(80f).dp).height(30.dp)) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Audiotrack, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(audio.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineClipBlock(
    clip: EditorClip, isSelected: Boolean, isMultiSelected: Boolean, thumbnails: List<Bitmap>,
    onClick: () -> Unit, onLongPress: () -> Unit, modifier: Modifier = Modifier
) {
    val borderColor = when { isSelected -> MaterialTheme.colorScheme.primary; isMultiSelected -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(when { clip.isProcedural -> BadgeTealDeep; clip.isCompound -> MaterialTheme.colorScheme.tertiaryContainer; clip.isFreezeFrame -> BadgeBlueDeep; else -> MaterialTheme.colorScheme.surfaceContainerHighest })
            .border(width = if (isSelected || isMultiSelected) 2.5.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(10.dp))
            .pointerInput(clip.id) { detectTapGestures(onTap = { onClick() }, onLongPress = { onLongPress() }) }
    ) {
        if (thumbnails.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxSize()) {
                thumbnails.forEach { bmp -> Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight()) }
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)).padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(clip.title, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.TopStart))
            LtrContent {
                Text(
                    buildString {
                        append(FormatUtils.formatDuration(clip.effectiveDurationMs))
                        if (clip.speed != 1f) append(" ${String.format(Locale.US, "%.1fx", clip.speed)}")
                        if (clip.isReversed) append(" REV"); if (clip.isBoomerang) append(" BOOM"); if (clip.isCompound) append(" CMP")
                        if (clip.isProcedural) append(" GL"); if (clip.keyframes.isNotEmpty()) append(" ◆${clip.keyframes.size}")
                        if (clip.transitionOut.type != TransitionType.NONE) append(" ⇄"); if (clip.shaderEffects.isNotEmpty()) append(" FX${clip.shaderEffects.size}")
                    },
                    style = MonoMetricStyle, color = Color.White, modifier = Modifier.align(Alignment.BottomStart)
                )
            }
            if (isMultiSelected) Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد للدمج المركب", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp).align(Alignment.BottomEnd))
        }
    }
}
