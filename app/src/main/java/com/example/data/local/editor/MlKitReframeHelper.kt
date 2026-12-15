package com.example.data.local.editor

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.data.model.EasingCurve
import com.example.data.model.SmartReframePoint
import com.example.data.model.TrackedBoxFrame
import com.google.mlkit.vision.objects.DetectedObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal object MlKitReframeHelper {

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

    fun scaleFrameForMlKit(src: Bitmap): Bitmap {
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

    fun cropThumbnail(bmp: Bitmap, box: Rect): Bitmap? {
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

    fun matchNearestFaceTrack(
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

    fun findClosestObject(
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
