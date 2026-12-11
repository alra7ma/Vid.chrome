package com.example.data.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class FaceScanResult(
    val tracks: List<FaceTrackGroup>,
    val faceThumbnails: Map<Int, Bitmap>
)

object MlKitVisionEngine {

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
    }

    /**
     * Scans frames of [clip] using on-device ML Kit Face Detection with tracking enabled
     * to build per-face normalized bounding-box trajectories and cropped face previews
     * so users can choose which specific faces to exclude from Auto Privacy Blur.
     */
    suspend fun scanFacesForPrivacyBlur(
        context: Context,
        clip: EditorClip,
        onProgress: (Int) -> Unit = {}
    ): FaceScanResult = withContext(Dispatchers.IO) {
        if (clip.isProcedural || clip.sourceUri.isBlank()) {
            return@withContext FaceScanResult(emptyList(), emptyMap())
        }
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .enableTracking()
            .setMinFaceSize(0.06f)
            .build()
        val detector = FaceDetection.getClient(options)
        val retriever = MediaMetadataRetriever()
        val tracksMap = linkedMapOf<Int, MutableList<TrackedBoxFrame>>()
        val thumbs = linkedMapOf<Int, Bitmap>()
        var syntheticIdCounter = 100

        try {
            retriever.setDataSource(context, Uri.parse(clip.sourceUri))
            val spanMs = clip.sourceSpanMs.coerceAtLeast(500L)
            val sampleCount = (spanMs / 450L).toInt().coerceIn(4, 24)
            for (i in 0 until sampleCount) {
                onProgress(((i * 100) / sampleCount).coerceIn(5, 95))
                val progressRatio = if (sampleCount == 1) 0f else i.toFloat() / (sampleCount - 1).toFloat()
                val sourceMs = clip.trimStartMs + (spanMs * progressRatio).roundToLong()
                val timelineOffsetMs = (clip.effectiveDurationMs * progressRatio).roundToLong()

                val raw = retriever.getFrameAtTime(sourceMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val bmp = scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val faces: List<Face> = runCatching {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                }.getOrDefault(emptyList())

                val w = bmp.width.toFloat().coerceAtLeast(1f)
                val h = bmp.height.toFloat().coerceAtLeast(1f)

                faces.forEach { face ->
                    val box = face.boundingBox
                    val normLeft = (box.left / w).coerceIn(0f, 1f)
                    val normTop = (box.top / h).coerceIn(0f, 1f)
                    val normRight = (box.right / w).coerceIn(0f, 1f)
                    val normBottom = (box.bottom / h).coerceIn(0f, 1f)

                    val trackId = face.trackingId ?: run {
                        // Fallback spatial match across samples when trackingId is null
                        matchNearestFaceTrack(tracksMap, normLeft, normTop, normRight, normBottom)
                            ?: (syntheticIdCounter++)
                    }

                    tracksMap.getOrPut(trackId) { mutableListOf() }.add(
                        TrackedBoxFrame(
                            timeOffsetMs = timelineOffsetMs,
                            left = normLeft,
                            top = normTop,
                            right = normRight,
                            bottom = normBottom
                        )
                    )

                    if (!thumbs.containsKey(trackId)) {
                        cropThumbnail(bmp, box)?.let { thumbs[trackId] = it }
                    }
                }
                bmp.recycle()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
            runCatching { detector.close() }
        }

        val trackList = tracksMap.entries.mapIndexed { idx, (faceId, frames) ->
            FaceTrackGroup(
                faceId = faceId,
                labelAr = "وجه #${idx + 1}",
                excludedFromBlur = false,
                frames = frames.sortedBy { it.timeOffsetMs }
            )
        }
        onProgress(100)
        FaceScanResult(trackList, thumbs)
    }

    /**
     * Picks the best smiling & eyes-open frames using ML Kit Face Classification.
     */
    suspend fun pickBestSmilingFrames(
        context: Context,
        clip: EditorClip,
        maxCandidates: Int = 5
    ): List<SmilingFrameCandidate> = withContext(Dispatchers.IO) {
        if (clip.isProcedural || clip.sourceUri.isBlank()) return@withContext emptyList()
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        val detector = FaceDetection.getClient(options)
        val retriever = MediaMetadataRetriever()
        val results = mutableListOf<SmilingFrameCandidate>()

        try {
            retriever.setDataSource(context, Uri.parse(clip.sourceUri))
            val spanMs = clip.sourceSpanMs.coerceAtLeast(500L)
            val sampleCount = 12
            for (i in 0 until sampleCount) {
                val ratio = i.toFloat() / (sampleCount - 1).toFloat()
                val sourceMs = clip.trimStartMs + (spanMs * ratio).roundToLong()
                val raw = retriever.getFrameAtTime(sourceMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val bmp = scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val faces = runCatching {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                }.getOrDefault(emptyList())

                val bestFace = faces.maxByOrNull { f ->
                    (f.smilingProbability ?: 0f) * 0.7f +
                        (((f.leftEyeOpenProbability ?: 0.5f) + (f.rightEyeOpenProbability ?: 0.5f)) * 0.15f)
                }

                if (bestFace != null) {
                    val smile = (bestFace.smilingProbability ?: 0.1f).coerceIn(0f, 1f)
                    val eyes = (
                        ((bestFace.leftEyeOpenProbability ?: 0.5f) + (bestFace.rightEyeOpenProbability ?: 0.5f)) * 0.5f
                        ).coerceIn(0f, 1f)
                    val combined = (smile * 0.75f + eyes * 0.25f).coerceIn(0f, 1f)
                    val thumb = Bitmap.createScaledBitmap(bmp, 220, max(124, (220 * bmp.height) / bmp.width.coerceAtLeast(1)), true)
                    results += SmilingFrameCandidate(
                        timestampMs = sourceMs,
                        smileScore = smile,
                        eyesOpenScore = eyes,
                        combinedScore = combined,
                        thumbnail = thumb
                    )
                }
                bmp.recycle()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
            runCatching { detector.close() }
        }

        val sorted = results.sortedByDescending { it.combinedScore }
        sorted.drop(maxCandidates).forEach { it.thumbnail.recycle() }
        sorted.take(maxCandidates)
    }

    /**
     * Tracks faces across clip and builds smoothed normalized focal X trajectory
     * for Smart 16:9 -> 9:16 Face-Centered Auto Reframe.
     */
    suspend fun computeSmartFaceReframe(
        context: Context,
        clip: EditorClip
    ): SmartReframeConfig = withContext(Dispatchers.IO) {
        val scan = scanFacesForPrivacyBlur(context, clip)
        val primaryTrack = scan.tracks.maxByOrNull { it.frames.size }
        scan.faceThumbnails.values.forEach { runCatching { it.recycle() } }
        if (primaryTrack == null || primaryTrack.frames.isEmpty()) {
            return@withContext SmartReframeConfig(
                enabled = true,
                points = listOf(
                    SmartReframePoint(0L, 0.5f),
                    SmartReframePoint(clip.effectiveDurationMs, 0.5f)
                )
            )
        }
        val rawPts = primaryTrack.frames.map { frame ->
            val cx = ((frame.left + frame.right) * 0.5f).coerceIn(0.18f, 0.82f)
            SmartReframePoint(frame.timeOffsetMs, cx)
        }
        val smoothed = smoothReframeTrajectory(rawPts)
        SmartReframeConfig(enabled = true, points = smoothed)
    }

    /**
     * Detects and tracks a moving object selected near normalized (seedX, seedY) across the clip.
     */
    suspend fun trackMovingObject(
        context: Context,
        clip: EditorClip,
        seedNormX: Float = 0.5f,
        seedNormY: Float = 0.5f,
        attachMode: ObjectAttachMode = ObjectAttachMode.BLUR,
        overlayText: String = "هدف متتبع"
    ): TrackedObjectAttachment? = withContext(Dispatchers.IO) {
        if (clip.isProcedural || clip.sourceUri.isBlank()) return@withContext null
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
        val detector = ObjectDetection.getClient(options)
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<TrackedBoxFrame>()
        var detectedLabel = "جسم متحرك"
        var lastAnchorX = seedNormX.coerceIn(0.05f, 0.95f)
        var lastAnchorY = seedNormY.coerceIn(0.05f, 0.95f)
        var targetTrackingId: Int? = null

        try {
            retriever.setDataSource(context, Uri.parse(clip.sourceUri))
            val spanMs = clip.sourceSpanMs.coerceAtLeast(500L)
            val sampleCount = (spanMs / 400L).toInt().coerceIn(5, 22)
            for (i in 0 until sampleCount) {
                val ratio = i.toFloat() / (sampleCount - 1).toFloat()
                val sourceMs = clip.trimStartMs + (spanMs * ratio).roundToLong()
                val timelineOffsetMs = (clip.effectiveDurationMs * ratio).roundToLong()

                val raw = retriever.getFrameAtTime(sourceMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val bmp = scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val objects: List<DetectedObject> = runCatching {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                }.getOrDefault(emptyList())

                val w = bmp.width.toFloat().coerceAtLeast(1f)
                val h = bmp.height.toFloat().coerceAtLeast(1f)

                val chosen = if (targetTrackingId != null) {
                    objects.firstOrNull { it.trackingId == targetTrackingId }
                        ?: findClosestObject(objects, w, h, lastAnchorX, lastAnchorY)
                } else {
                    findClosestObject(objects, w, h, lastAnchorX, lastAnchorY)
                }

                if (chosen != null) {
                    if (targetTrackingId == null) {
                        targetTrackingId = chosen.trackingId
                    }
                    chosen.labels.firstOrNull()?.text?.takeIf { it.isNotBlank() }?.let {
                        detectedLabel = it
                    }
                    val b = chosen.boundingBox
                    val nl = (b.left / w).coerceIn(0f, 1f)
                    val nt = (b.top / h).coerceIn(0f, 1f)
                    val nr = (b.right / w).coerceIn(0f, 1f)
                    val nb = (b.bottom / h).coerceIn(0f, 1f)
                    lastAnchorX = (nl + nr) * 0.5f
                    lastAnchorY = (nt + nb) * 0.5f
                    frames += TrackedBoxFrame(timelineOffsetMs, nl, nt, nr, nb)
                }
                bmp.recycle()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
            runCatching { detector.close() }
        }

        if (frames.isEmpty()) return@withContext null
        TrackedObjectAttachment(
            id = UUID.randomUUID().toString().take(8),
            label = detectedLabel,
            mode = attachMode,
            overlayText = overlayText.ifBlank { detectedLabel },
            frames = frames.sortedBy { it.timeOffsetMs }
        )
    }

    fun interpolateBoxAt(frames: List<TrackedBoxFrame>, timeOffsetMs: Long): TrackedBoxFrame? {
        if (frames.isEmpty()) return null
        if (timeOffsetMs <= frames.first().timeOffsetMs) return frames.first()
        if (timeOffsetMs >= frames.last().timeOffsetMs) return frames.last()
        val idx = frames.indexOfLast { it.timeOffsetMs <= timeOffsetMs }.coerceIn(0, frames.lastIndex - 1)
        val a = frames[idx]
        val b = frames[idx + 1]
        if (abs(timeOffsetMs - a.timeOffsetMs) > 1_200L && abs(b.timeOffsetMs - timeOffsetMs) > 1_200L) {
            return null
        }
        val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
        val t = ((timeOffsetMs - a.timeOffsetMs) / span).coerceIn(0f, 1f)
        return TrackedBoxFrame(
            timeOffsetMs = timeOffsetMs,
            left = a.left + (b.left - a.left) * t,
            top = a.top + (b.top - a.top) * t,
            right = a.right + (b.right - a.right) * t,
            bottom = a.bottom + (b.bottom - a.bottom) * t
        )
    }

    fun interpolateReframeX(points: List<SmartReframePoint>, timeOffsetMs: Long): Float {
        if (points.isEmpty()) return 0.5f
        if (timeOffsetMs <= points.first().timeOffsetMs) return points.first().focalCenterX
        if (timeOffsetMs >= points.last().timeOffsetMs) return points.last().focalCenterX
        val idx = points.indexOfLast { it.timeOffsetMs <= timeOffsetMs }.coerceIn(0, points.lastIndex - 1)
        val a = points[idx]
        val b = points[idx + 1]
        val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
        val t = KeyframeEngine.evaluateEasing(EasingCurve.EASE_IN_OUT, (timeOffsetMs - a.timeOffsetMs) / span)
        return (a.focalCenterX + (b.focalCenterX - a.focalCenterX) * t).coerceIn(0.18f, 0.82f)
    }

    fun smoothReframeTrajectory(points: List<SmartReframePoint>): List<SmartReframePoint> {
        if (points.size <= 2) return points
        return points.mapIndexed { idx, pt ->
            val from = max(0, idx - 1)
            val to = min(points.lastIndex, idx + 1)
            val avg = (from..to).map { points[it].focalCenterX }.average().toFloat()
            pt.copy(focalCenterX = avg.coerceIn(0.18f, 0.82f))
        }
    }

    private fun scaleFrameForMlKit(src: Bitmap): Bitmap {
        val maxDim = max(src.width, src.height)
        if (maxDim <= 640) return src
        val ratio = 640f / maxDim.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            max(1, (src.width * ratio).toInt()),
            max(1, (src.height * ratio).toInt()),
            true
        )
    }

    private fun cropThumbnail(bmp: Bitmap, box: Rect): Bitmap? {
        val left = box.left.coerceIn(0, bmp.width - 2)
        val top = box.top.coerceIn(0, bmp.height - 2)
        val right = box.right.coerceIn(left + 2, bmp.width)
        val bottom = box.bottom.coerceIn(top + 2, bmp.height)
        return runCatching {
            val sub = Bitmap.createBitmap(bmp, left, top, right - left, bottom - top)
            val scaled = Bitmap.createScaledBitmap(sub, 96, 96, true)
            if (scaled !== sub) sub.recycle()
            scaled
        }.getOrNull()
    }

    private fun matchNearestFaceTrack(
        tracksMap: Map<Int, MutableList<TrackedBoxFrame>>,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): Int? {
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        var bestId: Int? = null
        var bestDist = 0.18f
        tracksMap.forEach { (id, list) ->
            val last = list.lastOrNull() ?: return@forEach
            val d = hypot(cx - ((last.left + last.right) * 0.5f), cy - ((last.top + last.bottom) * 0.5f))
            if (d < bestDist) {
                bestDist = d
                bestId = id
            }
        }
        return bestId
    }

    private fun findClosestObject(
        objects: List<DetectedObject>,
        w: Float,
        h: Float,
        anchorX: Float,
        anchorY: Float
    ): DetectedObject? {
        return objects.minByOrNull { obj ->
            val cx = ((obj.boundingBox.left + obj.boundingBox.right) * 0.5f) / w
            val cy = ((obj.boundingBox.top + obj.boundingBox.bottom) * 0.5f) / h
            hypot(cx - anchorX, cy - anchorY)
        }
    }
}
