package com.example.data.editor

import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

object TimelineEngine {

    fun beatIntervalMs(bpm: Int): Long {
        val safeBpm = bpm.coerceIn(40, 240)
        return (60_000.0 / safeBpm).roundToLong().coerceAtLeast(250L)
    }

    fun snapToBeatGrid(
        positionMs: Long,
        bpm: Int,
        beatOffsetMs: Long = 0L,
        thresholdMs: Long = 160L
    ): Long {
        val step = beatIntervalMs(bpm)
        val relative = (positionMs - beatOffsetMs).coerceAtLeast(0L)
        val nearestIndex = (relative.toDouble() / step.toDouble()).roundToLong()
        val snapped = beatOffsetMs + (nearestIndex * step)
        return if (abs(snapped - positionMs) <= thresholdMs) snapped else positionMs
    }

    fun recomputeSequentialPositions(
        clips: List<EditorClip>
    ): List<EditorClip> {
        var cursor = 0L
        return clips.map { clip ->
            val updated = clip.copy(timelineStartMs = cursor)
            cursor += updated.effectiveDurationMs
            updated
        }
    }

    fun addClipAtEnd(
        project: EditorProjectState,
        newClip: EditorClip
    ): EditorProjectState {
        val startMs = project.clips.maxOfOrNull { it.timelineStartMs + it.effectiveDurationMs } ?: 0L
        val positioned = newClip.copy(timelineStartMs = startMs)
        return project.copy(
            clips = project.clips + positioned,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun trimClip(
        project: EditorProjectState,
        clipId: String,
        newTrimStartMs: Long,
        newTrimEndMs: Long
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val target = project.clips[idx]
        val clampedStart = newTrimStartMs.coerceIn(0L, (target.sourceDurationMs - 250L).coerceAtLeast(0L))
        val clampedEnd = newTrimEndMs.coerceIn(clampedStart + 250L, target.sourceDurationMs.coerceAtLeast(clampedStart + 250L))
        val oldDur = target.effectiveDurationMs
        val trimmed = target.copy(trimStartMs = clampedStart, trimEndMs = clampedEnd)
        val delta = trimmed.effectiveDurationMs - oldDur

        val updatedClips = project.clips.toMutableList()
        updatedClips[idx] = trimmed

        if (project.editMode == TimelineEditMode.RIPPLE) {
            val rebased = recomputeSequentialPositions(updatedClips)
            val threshold = target.timelineStartMs + oldDur
            return applyRippleLayerShifts(
                project = project.copy(clips = rebased),
                thresholdTimelineMs = threshold,
                deltaMs = delta,
                deletedClipId = null
            )
        }

        return project.copy(clips = updatedClips, updatedAt = System.currentTimeMillis())
    }

    fun splitClipAt(
        project: EditorProjectState,
        clipId: String,
        splitTimelineMs: Long,
        snapToBeat: Boolean = false
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val clip = project.clips[idx]
        if (clip.isCompound || clip.isBoomerang) return project

        val candidateMs = if (snapToBeat) {
            snapToBeatGrid(splitTimelineMs, project.bpm, project.beatOffsetMs)
        } else splitTimelineMs

        val clipStart = clip.timelineStartMs
        val clipEnd = clipStart + clip.effectiveDurationMs
        if (candidateMs <= clipStart + 200L || candidateMs >= clipEnd - 200L) return project

        val ratio = (candidateMs - clipStart).toDouble() / clip.effectiveDurationMs.toDouble()
        val splitSourceMs = clip.trimStartMs + (clip.sourceSpanMs * ratio).roundToLong()
        if (splitSourceMs <= clip.trimStartMs + 150L || splitSourceMs >= clip.trimEndMs - 150L) {
            return project
        }

        val left = clip.copy(
            id = UUID.randomUUID().toString().take(8),
            title = "${clip.title} (1)",
            trimEndMs = splitSourceMs
        )
        val right = clip.copy(
            id = UUID.randomUUID().toString().take(8),
            title = "${clip.title} (2)",
            trimStartMs = splitSourceMs,
            timelineStartMs = candidateMs
        )

        val mutable = project.clips.toMutableList()
        mutable.removeAt(idx)
        mutable.add(idx, right)
        mutable.add(idx, left)

        val finalClips = if (project.editMode == TimelineEditMode.RIPPLE) {
            recomputeSequentialPositions(mutable)
        } else mutable

        return project.copy(clips = finalClips, updatedAt = System.currentTimeMillis())
    }

    fun deleteClip(
        project: EditorProjectState,
        clipId: String
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val target = project.clips[idx]
        val remaining = project.clips.filterNot { it.id == clipId }

        return if (project.editMode == TimelineEditMode.RIPPLE) {
            val rebased = recomputeSequentialPositions(remaining)
            applyRippleLayerShifts(
                project = project.copy(clips = rebased),
                thresholdTimelineMs = target.timelineStartMs + target.effectiveDurationMs,
                deltaMs = -target.effectiveDurationMs,
                deletedClipId = clipId
            )
        } else {
            project.copy(
                clips = remaining,
                overlayLayers = project.overlayLayers.filterNot { it.linkedClipId == clipId },
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun deleteMiddleRange(
        project: EditorProjectState,
        clipId: String,
        cutStartOffsetMs: Long,
        cutEndOffsetMs: Long
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val clip = project.clips[idx]
        val span = clip.sourceSpanMs
        if (cutStartOffsetMs <= 200L || cutEndOffsetMs >= span - 200L || cutEndOffsetMs <= cutStartOffsetMs + 200L) {
            return project
        }
        val leftPart = clip.copy(
            id = UUID.randomUUID().toString().take(8),
            title = "${clip.title} [أ]",
            trimEndMs = clip.trimStartMs + cutStartOffsetMs
        )
        val rightPart = clip.copy(
            id = UUID.randomUUID().toString().take(8),
            title = "${clip.title} [ب]",
            trimStartMs = clip.trimStartMs + cutEndOffsetMs
        )
        val mutable = project.clips.toMutableList()
        mutable.removeAt(idx)
        mutable.add(idx, rightPart)
        mutable.add(idx, leftPart)

        val finalClips = if (project.editMode == TimelineEditMode.RIPPLE) {
            recomputeSequentialPositions(mutable)
        } else mutable
        return project.copy(clips = finalClips, updatedAt = System.currentTimeMillis())
    }

    fun insertFreezeFrame(
        project: EditorProjectState,
        clipId: String,
        playheadTimelineMs: Long,
        freezeDurationMs: Long = 2_000L,
        freezeImageUri: String
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val clip = project.clips[idx]
        val splitResult = splitClipAt(project, clipId, playheadTimelineMs, snapToBeat = false)

        val freezeClip = EditorClip(
            id = UUID.randomUUID().toString().take(8),
            title = "تجميد لقطة (${freezeDurationMs / 1000}ث)",
            sourceUri = clip.sourceUri,
            isFreezeFrame = true,
            freezeImageUri = freezeImageUri,
            trimStartMs = 0L,
            trimEndMs = freezeDurationMs,
            sourceDurationMs = freezeDurationMs,
            width = clip.width,
            height = clip.height,
            isMuted = true
        )

        val mutable = splitResult.clips.toMutableList()
        val insertIndex = if (splitResult.clips.size > project.clips.size) idx + 1 else idx + 1
        mutable.add(insertIndex.coerceIn(0, mutable.size), freezeClip)
        val rebased = recomputeSequentialPositions(mutable)
        val shiftedOverlays = if (project.editMode == TimelineEditMode.RIPPLE) {
            shiftLinkedLayers(
                overlays = splitResult.overlayLayers,
                thresholdTimelineMs = playheadTimelineMs,
                deltaMs = freezeDurationMs,
                deletedClipId = null
            )
        } else splitResult.overlayLayers

        return splitResult.copy(
            clips = rebased,
            overlayLayers = shiftedOverlays,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun autoCutByBeatOrInterval(
        project: EditorProjectState,
        clipId: String,
        useBeatInterval: Boolean,
        customIntervalMs: Long = 2_000L
    ): EditorProjectState {
        val idx = project.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return project
        val clip = project.clips[idx]
        if (clip.isCompound || clip.isFreezeFrame) return project

        val stepSourceMs = if (useBeatInterval) {
            (beatIntervalMs(project.bpm) * clip.speed).roundToLong().coerceAtLeast(300L)
        } else {
            (customIntervalMs * clip.speed).roundToLong().coerceAtLeast(300L)
        }

        val generated = mutableListOf<EditorClip>()
        var cursor = clip.trimStartMs
        var piece = 1
        while (cursor < clip.trimEndMs - 200L && piece <= 24) {
            val end = minOf(clip.trimEndMs, cursor + stepSourceMs)
            generated += clip.copy(
                id = UUID.randomUUID().toString().take(8),
                title = "${clip.title} #$piece",
                trimStartMs = cursor,
                trimEndMs = end
            )
            cursor = end
            piece++
        }
        if (generated.size <= 1) return project

        val mutable = project.clips.toMutableList()
        mutable.removeAt(idx)
        mutable.addAll(idx, generated)
        return project.copy(
            clips = recomputeSequentialPositions(mutable),
            updatedAt = System.currentTimeMillis()
        )
    }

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
            clips = recomputeSequentialPositions(remaining),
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
            clips = recomputeSequentialPositions(mutable),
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
            clips = recomputeSequentialPositions(mutable),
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
            clips = if (project.editMode == TimelineEditMode.RIPPLE) recomputeSequentialPositions(updated) else updated,
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun applyRippleLayerShifts(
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

    private fun shiftLinkedLayers(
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
