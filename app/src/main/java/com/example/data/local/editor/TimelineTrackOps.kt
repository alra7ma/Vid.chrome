package com.example.data.local.editor

import com.example.data.model.CopiedClipAttributes
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorAudioLayer
import com.example.data.model.EditorClip
import com.example.data.model.EditorOverlayLayer
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.RenderEstimate
import com.example.data.model.TimelineEditMode
import java.util.UUID
import kotlin.math.roundToLong

internal object TimelineTrackOps {

    fun createCompoundClip(
        project: EditorProjectState,
        clipIds: List<String>,
        compoundTitle: String = "مقطع مركب (Compound)"
    ): EditorProjectState {
        val selected = project.clips.filter { it.id in clipIds }
        if (selected.size < 2) return project
        val firstIndex = project.clips.indexOfFirst { it.id in clipIds }
        val compound = EditorClip(
            id = UUID.randomUUID().toString().take(8),
            title = compoundTitle,
            sourceUri = selected.first().sourceUri,
            isCompound = true,
            compoundChildren = selected,
            trimStartMs = 0L,
            trimEndMs = selected.sumOf { it.effectiveDurationMs },
            sourceDurationMs = selected.sumOf { it.effectiveDurationMs },
            width = selected.first().width,
            height = selected.first().height
        )
        val remaining = project.clips.filterNot { it.id in clipIds }.toMutableList()
        remaining.add(firstIndex.coerceIn(0, remaining.size), compound)
        return project.copy(
            clips = TimelineEngine.recomputeSequentialPositions(remaining),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun expandCompoundClip(project: EditorProjectState, compoundId: String): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == compoundId }
        if (idx < 0) return project
        val compound = project.clips[idx]
        if (!compound.isCompound || compound.compoundChildren.isEmpty()) return project
        val mutable = project.clips.toMutableList()
        mutable.removeAt(idx)
        mutable.addAll(idx, compound.compoundChildren)
        return project.copy(
            clips = TimelineEngine.recomputeSequentialPositions(mutable),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun moveClipOrder(project: EditorProjectState, clipId: String, moveEarlier: Boolean): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val targetIdx = if (moveEarlier) idx - 1 else idx + 1
        if (targetIdx !in project.clips.indices) return project
        val mutable = project.clips.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(targetIdx, item)
        return project.copy(
            clips = TimelineEngine.recomputeSequentialPositions(mutable),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun copyAttributes(clip: EditorClip): CopiedClipAttributes {
        return CopiedClipAttributes(
            speed = clip.speed,
            frameBlendingSlowMo = clip.frameBlendingSlowMo,
            speedRampPreset = clip.speedRampPreset,
            rotationDegrees = clip.rotationDegrees,
            flipHorizontal = clip.flipHorizontal,
            flipVertical = clip.flipVertical,
            eisSmoothingStrength = clip.eisSmoothingStrength,
            cameraMotion = clip.cameraMotion,
            cropLeft = clip.cropLeft,
            cropTop = clip.cropTop,
            cropRight = clip.cropRight,
            cropBottom = clip.cropBottom,
            volume = clip.volume,
            isMuted = clip.isMuted
        )
    }

    fun pasteAttributes(
        project: EditorProjectState,
        targetClipId: String,
        attrs: CopiedClipAttributes
    ): EditorProjectState {
        val updated = project.clips.map { clip ->
            if (clip.id == targetClipId) {
                clip.copy(
                    speed = attrs.speed,
                    frameBlendingSlowMo = attrs.frameBlendingSlowMo,
                    speedRampPreset = attrs.speedRampPreset,
                    rotationDegrees = attrs.rotationDegrees,
                    flipHorizontal = attrs.flipHorizontal,
                    flipVertical = attrs.flipVertical,
                    eisSmoothingStrength = attrs.eisSmoothingStrength,
                    cameraMotion = attrs.cameraMotion,
                    cropLeft = attrs.cropLeft,
                    cropTop = attrs.cropTop,
                    cropRight = attrs.cropRight,
                    cropBottom = attrs.cropBottom,
                    volume = attrs.volume,
                    isMuted = attrs.isMuted
                )
            } else clip
        }
        return project.copy(
            clips = if (project.editMode == TimelineEditMode.RIPPLE) {
                TimelineEngine.recomputeSequentialPositions(updated)
            } else updated,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun applyRippleLayerShifts(
        project: EditorProjectState,
        thresholdTimelineMs: Long,
        deltaMs: Long,
        deletedClipId: String?
    ): EditorProjectState {
        return project.copy(
            overlayLayers = shiftLinkedLayers(project.overlayLayers, thresholdTimelineMs, deltaMs, deletedClipId),
            audioLayers = shiftAudioLayers(project.audioLayers, thresholdTimelineMs, deltaMs),
            pipLayers = shiftPipLayers(project.pipLayers, thresholdTimelineMs, deltaMs),
            textOverlays = project.textOverlays.map { item ->
                if (item.startMs >= thresholdTimelineMs) {
                    val ns = (item.startMs + deltaMs).coerceAtLeast(0L)
                    val span = (item.endMs - item.startMs).coerceAtLeast(300L)
                    item.copy(startMs = ns, endMs = ns + span)
                } else item
            },
            motionGraphics = project.motionGraphics.map { item ->
                if (item.startMs >= thresholdTimelineMs) {
                    val ns = (item.startMs + deltaMs).coerceAtLeast(0L)
                    val span = (item.endMs - item.startMs).coerceAtLeast(300L)
                    item.copy(startMs = ns, endMs = ns + span)
                } else item
            },
            chapterMarkers = project.chapterMarkers.map { ch ->
                if (ch.startMs >= thresholdTimelineMs) {
                    ch.copy(startMs = (ch.startMs + deltaMs).coerceAtLeast(0L))
                } else ch
            },
            pathOverlays = project.pathOverlays.map { path ->
                if (path.startMs >= thresholdTimelineMs) {
                    val ns = (path.startMs + deltaMs).coerceAtLeast(0L)
                    val span = (path.endMs - path.startMs).coerceAtLeast(300L)
                    path.copy(startMs = ns, endMs = ns + span)
                } else path
            },
            subtitleCues = project.subtitleCues.map { cue ->
                if (cue.startMs >= thresholdTimelineMs) {
                    val ns = (cue.startMs + deltaMs).coerceAtLeast(0L)
                    val span = (cue.endMs - cue.startMs).coerceAtLeast(300L)
                    cue.copy(startMs = ns, endMs = ns + span)
                } else cue
            },
            updatedAt = System.currentTimeMillis()
        )
    }

    fun shiftLinkedLayers(
        overlays: List<EditorOverlayLayer>,
        thresholdTimelineMs: Long,
        deltaMs: Long,
        deletedClipId: String?
    ): List<EditorOverlayLayer> {
        return overlays
            .filterNot { deletedClipId != null && it.linkedClipId == deletedClipId }
            .map { layer ->
                if (layer.timelineStartMs >= thresholdTimelineMs) {
                    layer.copy(timelineStartMs = (layer.timelineStartMs + deltaMs).coerceAtLeast(0L))
                } else layer
            }
    }

    private fun shiftAudioLayers(
        layers: List<EditorAudioLayer>,
        thresholdTimelineMs: Long,
        deltaMs: Long
    ): List<EditorAudioLayer> {
        return layers.map { layer ->
            if (layer.timelineStartMs >= thresholdTimelineMs) {
                layer.copy(timelineStartMs = (layer.timelineStartMs + deltaMs).coerceAtLeast(0L))
            } else layer
        }
    }

    private fun shiftPipLayers(
        layers: List<EditorPipLayer>,
        thresholdTimelineMs: Long,
        deltaMs: Long
    ): List<EditorPipLayer> {
        return layers.map { layer ->
            if (layer.timelineStartMs >= thresholdTimelineMs) {
                layer.copy(timelineStartMs = (layer.timelineStartMs + deltaMs).coerceAtLeast(0L))
            } else layer
        }
    }
}

class EditorHistoryManager(private val maxSteps: Int = 40) {
    private val undoStack = ArrayDeque<EditorProjectState>()
    private val redoStack = ArrayDeque<EditorProjectState>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun pushBeforeMutation(snapshot: EditorProjectState) {
        if (undoStack.size >= maxSteps) {
            undoStack.removeFirst()
        }
        undoStack.addLast(snapshot)
        redoStack.clear()
    }

    fun undo(current: EditorProjectState): EditorProjectState? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        return prev
    }

    fun redo(current: EditorProjectState): EditorProjectState? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

object RenderEstimator {
    fun estimate(project: EditorProjectState, isProxyPreview: Boolean = false): RenderEstimate {
        val totalMs = project.totalTimelineDurationMs
        val targetW = when {
            isProxyPreview -> 1280
            project.aspectRatio != EditorAspectRatio.FREE -> project.aspectRatio.exportWidth
            else -> project.clips.firstOrNull()?.width?.coerceAtLeast(720) ?: 1920
        }
        val targetH = when {
            isProxyPreview -> 720
            project.aspectRatio != EditorAspectRatio.FREE -> project.aspectRatio.exportHeight
            else -> project.clips.firstOrNull()?.height?.coerceAtLeast(720) ?: 1080
        }
        val pixels = targetW.toLong() * targetH.toLong()
        val fpsMultiplier = project.targetFps / 30.0
        val baseBps = when {
            pixels >= 3840L * 2160L -> 24_000_000.0
            pixels >= 1920L * 1080L -> 8_500_000.0
            pixels >= 1280L * 720L -> 4_200_000.0
            else -> 2_200_000.0
        }
        val videoBps = (baseBps * fpsMultiplier.coerceIn(0.8, 1.7)).toLong()
        val audioBps = 192_000L
        val seconds = totalMs / 1000.0
        val estimatedBytes = (((videoBps + audioBps) / 8.0) * seconds).toLong().coerceAtLeast(0L)

        val heavyFxCount = project.clips.count {
            it.isReversed || it.isBoomerang || it.eisSmoothingStrength > 0.05f || it.frameBlendingSlowMo
        }
        val renderSpeedFactor = when {
            isProxyPreview -> 0.25
            pixels >= 3840L * 2160L -> 1.4
            else -> 0.55
        } + (heavyFxCount * 0.18)
        val estimatedRenderSec = (seconds * renderSpeedFactor).roundToLong().toInt().coerceAtLeast(if (totalMs > 0L) 2 else 0)

        return RenderEstimate(
            estimatedDurationMs = totalMs,
            estimatedSizeBytes = estimatedBytes,
            estimatedRenderSeconds = estimatedRenderSec,
            videoBitrateBps = videoBps,
            resolutionLabel = "${targetW}x${targetH} • ${project.targetFps}fps",
            codecSummary = if (project.hdrToSdr) "H.264/MP4 (HDR→SDR)" else "H.264/MP4"
        )
    }
}
