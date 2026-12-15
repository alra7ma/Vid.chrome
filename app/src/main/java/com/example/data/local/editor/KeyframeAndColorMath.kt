package com.example.data.local.editor

import com.example.data.model.EasingCurve
import com.example.data.model.Keyframe
import com.example.data.model.KeyframeProperty
import com.example.data.model.PerspectiveWarpCorners
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

object KeyframeEngine {

    fun evaluateEasing(curve: EasingCurve, rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        return when (curve) {
            EasingCurve.LINEAR -> t
            EasingCurve.EASE_IN_OUT -> {
                if (t < 0.5f) 4f * t * t * t else 1f - ((-2f * t + 2f).pow(3) / 2f)
            }
            EasingCurve.BOUNCE -> {
                val n1 = 7.5625f
                val d1 = 2.75f
                var x = t
                when {
                    x < 1f / d1 -> n1 * x * x
                    x < 2f / d1 -> {
                        x -= 1.5f / d1
                        n1 * x * x + 0.75f
                    }
                    x < 2.5f / d1 -> {
                        x -= 2.25f / d1
                        n1 * x * x + 0.9375f
                    }
                    else -> {
                        x -= 2.625f / d1
                        n1 * x * x + 0.984375f
                    }
                }
            }
            EasingCurve.SPRING -> {
                if (t == 0f || t == 1f) t
                else {
                    val c4 = (2f * PI.toFloat()) / 3f
                    2f.pow(-10f * t) * sin((t * 10f - 0.75f) * c4) + 1f
                }
            }
        }
    }

    fun evaluate(
        keyframes: List<Keyframe>,
        property: KeyframeProperty,
        timeOffsetMs: Long,
        fallbackValue: Float = property.defaultVal
    ): Float {
        val track = keyframes.filter { it.property == property }.sortedBy { it.timeOffsetMs }
        if (track.isEmpty()) return fallbackValue
        if (timeOffsetMs <= track.first().timeOffsetMs) return track.first().value
        if (timeOffsetMs >= track.last().timeOffsetMs) return track.last().value

        val idx = track.indexOfLast { it.timeOffsetMs <= timeOffsetMs }.coerceIn(0, track.lastIndex - 1)
        val a = track[idx]
        val b = track[idx + 1]
        val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
        val rawT = ((timeOffsetMs - a.timeOffsetMs) / span).coerceIn(0f, 1f)
        val eased = evaluateEasing(b.easing, rawT)
        return a.value + (b.value - a.value) * eased
    }
}

object PerspectiveMath {
    fun computeInverseHomography3x3(c: PerspectiveWarpCorners): FloatArray {
        if (!c.enabled) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        val srcX = floatArrayOf(c.topLeftX, c.topRightX, c.bottomLeftX, c.bottomRightX)
        val srcY = floatArrayOf(c.topLeftY, c.topRightY, c.bottomLeftY, c.bottomRightY)
        val dstU = floatArrayOf(0f, 1f, 0f, 1f)
        val dstV = floatArrayOf(0f, 0f, 1f, 1f)

        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val sx = srcX[i].toDouble()
            val sy = srcY[i].toDouble()
            val du = dstU[i].toDouble()
            val dv = dstV[i].toDouble()

            a[2 * i] = doubleArrayOf(sx, sy, 1.0, 0.0, 0.0, 0.0, -du * sx, -du * sy, du)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, sx, sy, 1.0, -dv * sx, -dv * sy, dv)
        }

        val h = solveLinear8(a) ?: return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        return floatArrayOf(
            h[0].toFloat(), h[3].toFloat(), h[6].toFloat(),
            h[1].toFloat(), h[4].toFloat(), h[7].toFloat(),
            h[2].toFloat(), h[5].toFloat(), 1f
        )
    }

    private fun solveLinear8(mat: Array<DoubleArray>): DoubleArray? {
        val n = 8
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(mat[row][col]) > abs(mat[pivot][col])) pivot = row
            }
            val tmp = mat[col]
            mat[col] = mat[pivot]
            mat[pivot] = tmp

            val diag = mat[col][col]
            if (abs(diag) < 1e-9) return null
            for (j in col..n) mat[col][j] /= diag
            for (row in 0 until n) {
                if (row != col) {
                    val factor = mat[row][col]
                    for (j in col..n) mat[row][j] -= factor * mat[col][j]
                }
            }
        }
        return DoubleArray(n) { mat[it][n] }
    }
}
