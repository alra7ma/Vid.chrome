package com.example.data.local.editor

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.ColorGradingConfig
import com.example.data.model.ColorWheelValue
import com.example.data.model.CubeLut3D
import com.example.data.model.VideoScopeData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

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
