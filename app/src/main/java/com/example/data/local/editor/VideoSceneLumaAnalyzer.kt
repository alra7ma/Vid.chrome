package com.example.data.local.editor

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.BlackOrFrozenSegment
import com.example.data.model.NormalizedCropRect
import com.example.data.model.SceneAnalysisResult
import kotlin.math.abs

internal object VideoSceneLumaAnalyzer {

    fun detectBlackBarRectFromFrames(bitmaps: List<Bitmap>): NormalizedCropRect {
        if (bitmaps.isEmpty()) return NormalizedCropRect()
        val normalized = mutableListOf<Bitmap>()
        val createdCopies = mutableListOf<Bitmap>()
        try {
            for (bmp in bitmaps) {
                if (bmp.width == 64 && bmp.height == 64) {
                    normalized += bmp
                } else {
                    val scaled = Bitmap.createScaledBitmap(bmp, 64, 64, true)
                    normalized += scaled
                    if (scaled !== bmp) createdCopies += scaled
                }
            }
            var topBlackRows = 0
            var bottomBlackRows = 0
            var leftBlackCols = 0
            var rightBlackCols = 0

            for (y in 0 until 24) {
                if (normalized.all { rowAverageLuma(it, y) < 18 }) topBlackRows++ else break
            }
            for (y in 63 downTo 40) {
                if (normalized.all { rowAverageLuma(it, y) < 18 }) bottomBlackRows++ else break
            }
            for (x in 0 until 24) {
                if (normalized.all { colAverageLuma(it, x) < 18 }) leftBlackCols++ else break
            }
            for (x in 63 downTo 40) {
                if (normalized.all { colAverageLuma(it, x) < 18 }) rightBlackCols++ else break
            }

            val left = (leftBlackCols / 64f).coerceIn(0f, 0.35f)
            val top = (topBlackRows / 64f).coerceIn(0f, 0.35f)
            val right = (1f - rightBlackCols / 64f).coerceIn(left + 0.3f, 1f)
            val bottom = (1f - bottomBlackRows / 64f).coerceIn(top + 0.3f, 1f)
            return NormalizedCropRect(left, top, right, bottom)
        } finally {
            createdCopies.forEach { it.recycle() }
        }
    }

    private fun rowAverageLuma(bmp: Bitmap, y: Int): Int {
        var sum = 0
        for (x in 0 until bmp.width) {
            val px = bmp.getPixel(x, y)
            sum += (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
        }
        return sum / bmp.width
    }

    private fun colAverageLuma(bmp: Bitmap, x: Int): Int {
        var sum = 0
        for (y in 0 until bmp.height) {
            val px = bmp.getPixel(x, y)
            sum += (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
        }
        return sum / bmp.height
    }

    fun analyzeLumaSequence(
        samples: List<Pair<Long, IntArray>>,
        totalDurationMs: Long
    ): SceneAnalysisResult {
        if (samples.isEmpty()) {
            return SceneAnalysisResult(emptyList(), emptyList(), 0L, totalDurationMs)
        }
        val sceneCuts = mutableListOf<Long>()
        val badSegments = mutableListOf<BlackOrFrozenSegment>()
        val stepMs = if (samples.size > 1) samples[1].first - samples[0].first else totalDurationMs

        for (i in samples.indices) {
            val (ms, lumas) = samples[i]
            val avgLuma = lumas.average()
            val prevAvgLuma = if (i > 0) samples[i - 1].second.average() else avgLuma
            val diff = if (i > 0) meanAbsDiff(samples[i - 1].second, lumas) else 25.0

            if (avgLuma < 16.0) {
                badSegments += BlackOrFrozenSegment(
                    startMs = ms,
                    endMs = (ms + stepMs).coerceAtMost(totalDurationMs),
                    reasonAr = "إطار أسود"
                )
            } else if (i > 0 && diff < 2.2) {
                badSegments += BlackOrFrozenSegment(
                    startMs = ms,
                    endMs = (ms + stepMs).coerceAtMost(totalDurationMs),
                    reasonAr = "لقطة متجمدة"
                )
            }

            if (i > 0 && avgLuma >= 16.0 && prevAvgLuma >= 16.0 && diff > 38.0) {
                sceneCuts += ms
            }
        }

        val mergedBad = mergeContiguousSegments(badSegments)
        val leadingEnd = mergedBad.firstOrNull { it.startMs <= stepMs }?.endMs ?: 0L
        val trailingStart = mergedBad.lastOrNull { it.endMs >= totalDurationMs - stepMs * 2 }?.startMs ?: totalDurationMs
        val safeStart = leadingEnd.coerceIn(0L, (totalDurationMs - 500L).coerceAtLeast(0L))
        val safeEnd = trailingStart.coerceIn(safeStart + 500L, totalDurationMs.coerceAtLeast(safeStart + 500L))

        return SceneAnalysisResult(
            sceneCutTimestampsMs = sceneCuts,
            badSegments = mergedBad,
            suggestedActiveStartMs = safeStart,
            suggestedActiveEndMs = safeEnd
        )
    }

    private fun mergeContiguousSegments(input: List<BlackOrFrozenSegment>): List<BlackOrFrozenSegment> {
        if (input.isEmpty()) return emptyList()
        val out = mutableListOf<BlackOrFrozenSegment>()
        var cur = input.first()
        for (i in 1 until input.size) {
            val next = input[i]
            if (next.startMs <= cur.endMs + 250L && next.reasonAr == cur.reasonAr) {
                cur = cur.copy(endMs = maxOf(cur.endMs, next.endMs))
            } else {
                out += cur
                cur = next
            }
        }
        out += cur
        return out
    }

    fun meanAbsDiff(a: IntArray, b: IntArray): Double {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0.0
        var sum = 0L
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum.toDouble() / n.toDouble()
    }

    fun estimateBlockShift(prev: IntArray, cur: IntArray, w: Int, h: Int): Pair<Float, Float> {
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        val margin = 4
        for (dy in -3..3) {
            for (dx in -3..3) {
                var sad = 0L
                for (y in margin until (h - margin)) {
                    for (x in margin until (w - margin)) {
                        val pVal = prev[y * w + x]
                        val cVal = cur[(y + dy) * w + (x + dx)]
                        sad += abs(pVal - cVal)
                    }
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx.toFloat() to bestDy.toFloat()
    }

    fun smoothMovingAverage(values: FloatArray, radius: Int = 2): FloatArray {
        if (values.isEmpty()) return values
        return FloatArray(values.size) { i ->
            val from = (i - radius).coerceAtLeast(0)
            val to = (i + radius).coerceAtMost(values.lastIndex)
            var sum = 0f
            for (j in from..to) sum += values[j]
            sum / (to - from + 1)
        }
    }
}
