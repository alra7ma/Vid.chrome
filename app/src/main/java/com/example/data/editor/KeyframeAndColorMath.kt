package com.example.data.editor

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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
    /**
     * Computes a 3x3 column-major inverse homography mapping target UV [0,1]^2
     * back to unit quad corners defined by [PerspectiveWarpCorners].
     */
    fun computeInverseHomography3x3(c: PerspectiveWarpCorners): FloatArray {
        if (!c.enabled) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        // Forward: unit square (0,0),(1,0),(0,1),(1,1) -> warped corners (x_i, y_i)
        // Here we solve warped (x_i, y_i) -> unit square (u_i, v_i) directly for fragment sampling!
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
        // Return column-major 3x3 for GLSL uniform mat3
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

data class CubeLut3D(
    val title: String,
    val size: Int,
    val dataRgb: FloatArray // length = size * size * size * 3
)

object CubeLutParser {

    fun parse(rawText: String, fallbackTitle: String = "Custom LUT"): CubeLut3D? {
        var title = fallbackTitle
        var size = 0
        val entries = ArrayList<Float>()

        rawText.lineSequence().forEach { line ->
            val clean = line.substringBefore('#').trim()
            if (clean.isEmpty()) return@forEach
            when {
                clean.startsWith("TITLE", ignoreCase = true) -> {
                    title = clean.substringAfter(" ").trim().trim('"').ifBlank { fallbackTitle }
                }
                clean.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                    size = clean.substringAfterLast(" ").trim().toIntOrNull() ?: 0
                }
                clean.startsWith("DOMAIN_", ignoreCase = true) ||
                    clean.startsWith("LUT_1D_", ignoreCase = true) -> Unit
                else -> {
                    val parts = clean.split(Regex("""\s+"""))
                    if (parts.size >= 3) {
                        val r = parts[0].toFloatOrNull()
                        val g = parts[1].toFloatOrNull()
                        val b = parts[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            entries.add(r.coerceIn(0f, 1f))
                            entries.add(g.coerceIn(0f, 1f))
                            entries.add(b.coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }

        if (size < 2 || entries.size < size * size * size * 3) return null
        return CubeLut3D(title = title, size = size, dataRgb = entries.toFloatArray())
    }

    fun builtInPreset(presetId: String): CubeLut3D? {
        if (presetId.isBlank()) return null
        val n = 17
        val data = FloatArray(n * n * n * 3)
        var idx = 0
        for (b in 0 until n) {
            val fb = b / (n - 1f)
            for (g in 0 until n) {
                val fg = g / (n - 1f)
                for (r in 0 until n) {
                    val fr = r / (n - 1f)
                    val luma = 0.299f * fr + 0.587f * fg + 0.114f * fb
                    val (or, og, ob) = when (presetId) {
                        "TEAL_ORANGE" -> {
                            val rOut = (fr * 1.12f + (luma * 0.14f) - (1f - luma) * 0.08f).coerceIn(0f, 1f)
                            val gOut = (fg * 0.99f + (1f - luma) * 0.04f).coerceIn(0f, 1f)
                            val bOut = (fb * 0.88f + (1f - luma) * 0.16f).coerceIn(0f, 1f)
                            Triple(rOut, gOut, bOut)
                        }
                        "WARM_VINTAGE" -> {
                            val rOut = (fr * 1.08f + 0.05f).coerceIn(0f, 1f)
                            val gOut = (fg * 1.01f + 0.02f).coerceIn(0f, 1f)
                            val bOut = (fb * 0.80f + 0.04f).coerceIn(0f, 1f)
                            Triple(rOut, gOut, bOut)
                        }
                        "NORDIC_NOIR" -> {
                            val desatR = luma + (fr - luma) * 0.35f
                            val desatG = luma + (fg - luma) * 0.38f
                            val desatB = luma + (fb - luma) * 0.48f + 0.05f
                            Triple(
                                (desatR * 1.05f - 0.02f).coerceIn(0f, 1f),
                                (desatG * 1.04f - 0.01f).coerceIn(0f, 1f),
                                desatB.coerceIn(0f, 1f)
                            )
                        }
                        "CYBER_NEON" -> {
                            val rOut = (fr * 1.14f + (1f - fg) * 0.06f).coerceIn(0f, 1f)
                            val gOut = (fg * 0.88f + fb * 0.08f).coerceIn(0f, 1f)
                            val bOut = (fb * 1.24f + 0.06f).coerceIn(0f, 1f)
                            Triple(rOut, gOut, bOut)
                        }
                        else -> Triple(fr, fg, fb)
                    }
                    data[idx++] = or
                    data[idx++] = og
                    data[idx++] = ob
                }
            }
        }
        return CubeLut3D(title = presetId, size = n, dataRgb = data)
    }

    /**
     * Packs NxNxN 3D LUT into a 2D atlas Bitmap of width = N*N, height = N
     * so OpenGL ES 2.0 / Media3 GlProgram can perform exact trilinear lookup.
     */
    fun build2DAtlasBitmap(lut: CubeLut3D): Bitmap {
        val n = lut.size
        val width = n * n
        val pixels = IntArray(width * n)
        var ptr = 0
        for (b in 0 until n) {
            for (g in 0 until n) {
                for (r in 0 until n) {
                    val rByte = (lut.dataRgb[ptr++] * 255f).toInt().coerceIn(0, 255)
                    val gByte = (lut.dataRgb[ptr++] * 255f).toInt().coerceIn(0, 255)
                    val bByte = (lut.dataRgb[ptr++] * 255f).toInt().coerceIn(0, 255)
                    val x = b * n + r
                    val y = g
                    pixels[y * width + x] = Color.rgb(rByte, gByte, bByte)
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, n, Bitmap.Config.ARGB_8888)
    }
}

object ColorMatchEngine {

    data class RgbStats(val meanR: Float, val meanG: Float, val meanB: Float, val stdR: Float, val stdG: Float, val stdB: Float)

    fun computeStats(bitmap: Bitmap): RgbStats {
        val scaled = if (bitmap.width > 64 || bitmap.height > 64) {
            Bitmap.createScaledBitmap(bitmap, 48, 48, true)
        } else bitmap
        val n = scaled.width * scaled.height
        val pixels = IntArray(n)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== bitmap) scaled.recycle()

        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        for (px in pixels) {
            sumR += Color.red(px) / 255.0
            sumG += Color.green(px) / 255.0
            sumB += Color.blue(px) / 255.0
        }
        val mR = (sumR / n).toFloat()
        val mG = (sumG / n).toFloat()
        val mB = (sumB / n).toFloat()

        var varR = 0.0
        var varG = 0.0
        var varB = 0.0
        for (px in pixels) {
            val dr = Color.red(px) / 255.0 - mR
            val dg = Color.green(px) / 255.0 - mG
            val db = Color.blue(px) / 255.0 - mB
            varR += dr * dr
            varG += dg * dg
            varB += db * db
        }
        return RgbStats(
            meanR = mR,
            meanG = mG,
            meanB = mB,
            stdR = sqrt(varR / n).toFloat().coerceAtLeast(0.05f),
            stdG = sqrt(varG / n).toFloat().coerceAtLeast(0.05f),
            stdB = sqrt(varB / n).toFloat().coerceAtLeast(0.05f)
        )
    }

    /**
     * Reinhard statistical color transfer matching source video palette onto reference image look.
     */
    fun computeReinhardMatch(sourceBitmap: Bitmap, referenceBitmap: Bitmap): ColorGradingConfig {
        val src = computeStats(sourceBitmap)
        val ref = computeStats(referenceBitmap)
        val scaleR = (ref.stdR / src.stdR).coerceIn(0.6f, 1.6f)
        val scaleG = (ref.stdG / src.stdG).coerceIn(0.6f, 1.6f)
        val scaleB = (ref.stdB / src.stdB).coerceIn(0.6f, 1.6f)
        return ColorGradingConfig(
            reinhardApplied = true,
            reinhardScaleR = scaleR,
            reinhardScaleG = scaleG,
            reinhardScaleB = scaleB,
            reinhardShiftR = (ref.meanR - src.meanR * scaleR).coerceIn(-0.45f, 0.45f),
            reinhardShiftG = (ref.meanG - src.meanG * scaleG).coerceIn(-0.45f, 0.45f),
            reinhardShiftB = (ref.meanB - src.meanB * scaleB).coerceIn(-0.45f, 0.45f)
        )
    }

    /**
     * White balance eyedropper auto-neutralize: shifts temp & tint to push tapped RGB toward neutral gray.
     */
    fun computeWhiteBalanceCorrection(r: Int, g: Int, b: Int): Pair<Float, Float> {
        val nr = r.coerceIn(1, 255) / 255f
        val ng = g.coerceIn(1, 255) / 255f
        val nb = b.coerceIn(1, 255) / 255f
        val avg = (nr + ng + nb) / 3f
        val tempCorrection = ((nb - nr) / avg.coerceAtLeast(0.05f)).coerceIn(-0.9f, 0.9f)
        val tintCorrection = ((ng - ((nr + nb) * 0.5f)) / avg.coerceAtLeast(0.05f)).coerceIn(-0.9f, 0.9f)
        return tempCorrection to tintCorrection
    }

    fun wheelRgbOffset(wheel: ColorWheelValue): Triple<Float, Float, Float> {
        if (wheel.saturation <= 0.01f && abs(wheel.lift) <= 0.01f) return Triple(wheel.lift, wheel.lift, wheel.lift)
        val rad = Math.toRadians(wheel.hueDeg.toDouble())
        val strength = wheel.saturation.coerceIn(0f, 1f) * 0.35f
        val r = (cos(rad) * strength + wheel.lift).toFloat()
        val g = (cos(rad - 2.0 * PI / 3.0) * strength + wheel.lift).toFloat()
        val b = (cos(rad - 4.0 * PI / 3.0) * strength + wheel.lift).toFloat()
        return Triple(r, g, b)
    }
}

object VideoScopesEngine {

    fun computeScopes(bitmap: Bitmap): VideoScopeData {
        val sample = if (bitmap.width > 96 || bitmap.height > 72) {
            Bitmap.createScaledBitmap(bitmap, 96, 72, false)
        } else bitmap

        val w = sample.width
        val h = sample.height
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        if (sample !== bitmap) sample.recycle()

        val rHist = IntArray(64)
        val gHist = IntArray(64)
        val bHist = IntArray(64)
        val cols = 48
        val rows = 24
        val waveform = List(cols) { FloatArray(rows) }

        var clipped = 0
        var crushed = 0

        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = pixels[y * w + x]
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)

                rHist[(r * 63) / 255]++
                gHist[(g * 63) / 255]++
                bHist[(b * 63) / 255]++

                val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                if (luma > 0.94f) clipped++
                if (luma < 0.04f) crushed++

                val colIdx = ((x * (cols - 1)) / w.coerceAtLeast(1)).coerceIn(0, cols - 1)
                val rowIdx = (luma * (rows - 1)).toInt().coerceIn(0, rows - 1)
                waveform[colIdx][rowIdx] += 1f
            }
        }

        val maxBin = maxOf(rHist.maxOrNull() ?: 1, gHist.maxOrNull() ?: 1, bHist.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
        val maxWave = waveform.maxOfOrNull { it.maxOrNull() ?: 1f }?.coerceAtLeast(1f) ?: 1f
        val normWave = waveform.map { col -> FloatArray(rows) { i -> (col[i] / maxWave).coerceIn(0f, 1f) } }
        val total = pixels.size.coerceAtLeast(1).toFloat()

        return VideoScopeData(
            redHistogram = FloatArray(64) { rHist[it] / maxBin },
            greenHistogram = FloatArray(64) { gHist[it] / maxBin },
            blueHistogram = FloatArray(64) { bHist[it] / maxBin },
            lumaWaveformColumns = normWave,
            highlightClippedPct = (clipped / total) * 100f,
            shadowCrushedPct = (crushed / total) * 100f
        )
    }
}
