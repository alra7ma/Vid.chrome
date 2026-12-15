package com.example.data.local.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.EditorClip
import com.example.data.model.FaceScanResult
import com.example.data.model.FaceTrackGroup
import com.example.data.model.ObjectAttachMode
import com.example.data.model.SmartReframeConfig
import com.example.data.model.SmartReframePoint
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.TrackedBoxFrame
import com.example.data.model.TrackedObjectAttachment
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
import kotlin.math.max
import kotlin.math.roundToLong

object MlKitVisionEngine {

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
    }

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
                val bmp = MlKitReframeHelper.scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val faces: List<Face> = try {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    emptyList()
                }

                val w = bmp.width.toFloat().coerceAtLeast(1f)
                val h = bmp.height.toFloat().coerceAtLeast(1f)

                faces.forEach { face ->
                    val box = face.boundingBox
                    val normLeft = (box.left / w).coerceIn(0f, 1f)
                    val normTop = (box.top / h).coerceIn(0f, 1f)
                    val normRight = (box.right / w).coerceIn(0f, 1f)
                    val normBottom = (box.bottom / h).coerceIn(0f, 1f)

                    val trackId = face.trackingId ?: run {
                        MlKitReframeHelper.matchNearestFaceTrack(tracksMap, normLeft, normTop, normRight, normBottom)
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
                        MlKitReframeHelper.cropThumbnail(bmp, box)?.let { thumbs[trackId] = it }
                    }
                }
                bmp.recycle()
            }
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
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
                val bmp = MlKitReframeHelper.scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val faces = try {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    emptyList()
                }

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
        } finally {
            runCatching { retriever.release() }
            runCatching { detector.close() }
        }

        val sorted = results.sortedByDescending { it.combinedScore }
        sorted.drop(maxCandidates).forEach { it.thumbnail.recycle() }
        sorted.take(maxCandidates)
    }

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
                val bmp = MlKitReframeHelper.scaleFrameForMlKit(raw)
                if (bmp !== raw) raw.recycle()

                val objects: List<DetectedObject> = try {
                    detector.process(InputImage.fromBitmap(bmp, 0)).awaitResult()
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    emptyList()
                }

                val w = bmp.width.toFloat().coerceAtLeast(1f)
                val h = bmp.height.toFloat().coerceAtLeast(1f)

                val chosen = if (targetTrackingId != null) {
                    objects.firstOrNull { it.trackingId == targetTrackingId }
                        ?: MlKitReframeHelper.findClosestObject(objects, w, h, lastAnchorX, lastAnchorY)
                } else {
                    MlKitReframeHelper.findClosestObject(objects, w, h, lastAnchorX, lastAnchorY)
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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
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

    fun interpolateBoxAt(frames: List<TrackedBoxFrame>, timeOffsetMs: Long): TrackedBoxFrame? =
        MlKitReframeHelper.interpolateBoxAt(frames, timeOffsetMs)

    fun interpolateReframeX(points: List<SmartReframePoint>, timeOffsetMs: Long): Float =
        MlKitReframeHelper.interpolateReframeX(points, timeOffsetMs)

    fun smoothReframeTrajectory(points: List<SmartReframePoint>): List<SmartReframePoint> =
        MlKitReframeHelper.smoothReframeTrajectory(points)
}
