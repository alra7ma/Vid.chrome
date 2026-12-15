package com.example.data.local.editor

import com.example.data.model.CopiedClipAttributes
import com.example.data.model.EditorClip
import com.example.data.model.EditorProjectState
import com.example.data.model.TimelineEditMode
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
            return TimelineTrackOps.applyRippleLayerShifts(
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
            TimelineTrackOps.applyRippleLayerShifts(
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
        val insertIndex = idx + 1
        mutable.add(insertIndex.coerceIn(0, mutable.size), freezeClip)
        val rebased = recomputeSequentialPositions(mutable)
        val shiftedOverlays = if (project.editMode == TimelineEditMode.RIPPLE) {
            TimelineTrackOps.shiftLinkedLayers(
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
    ): EditorProjectState = TimelineTrackOps.createCompoundClip(project, clipIds, compoundTitle)

    fun expandCompoundClip(project: EditorProjectState, compoundId: String): EditorProjectState =
        TimelineTrackOps.expandCompoundClip(project, compoundId)

    fun moveClipOrder(project: EditorProjectState, clipId: String, moveEarlier: Boolean): EditorProjectState =
        TimelineTrackOps.moveClipOrder(project, clipId, moveEarlier)

    fun copyAttributes(clip: EditorClip): CopiedClipAttributes =
        TimelineTrackOps.copyAttributes(clip)

    fun pasteAttributes(
        project: EditorProjectState,
        targetClipId: String,
        attrs: CopiedClipAttributes
    ): EditorProjectState = TimelineTrackOps.pasteAttributes(project, targetClipId, attrs)
}
