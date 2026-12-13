package com.example.data.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.core.util.ThumbnailBitmapPoolAndCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
)

data class MotionOffsetSample(
    val timeUs: Long,
    val shiftXNorm: Float,
    val shiftYNorm: Float
)

class VideoAnalyzerEngine(private val context: Context) {

    private val filmstripCache = ThumbnailBitmapPoolAndCache.shared

    suspend fun extractFilmstripThumbnails(
        uriString: String,
        trimStartMs: Long,
        trimEndMs: Long,
        count: Int = 6
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val safeCount = count.coerceIn(2, 12)
        val span = (trimEndMs - trimStartMs).coerceAtLeast(500L)
        val result = ArrayList<Bitmap>(safeCount)
        val missingIndices = mutableListOf<Pair<Int, Long>>()

        for (i in 0 until safeCount) {
            val frameMs = trimStartMs + (span * i) / safeCount
            val bucketMs = (frameMs / 250L) * 250L
            val cacheKey = "filmstrip_${uriString}_${bucketMs}"
            val cached = filmstripCache.get(cacheKey)
            if (cached != null && !cached.isRecycled) {
                result += cached
            } else {
                result += Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                missingIndices += i to frameMs
            }
        }
        if (missingIndices.isEmpty()) return@withContext result

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            for ((idx, frameMs) in missingIndices) {
                val timeUs = frameMs * 1000L
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val thumb = filmstripCache.scaleIntoPooledBitmap(raw, 96, 64, recycleSource = true)
                    val bucketMs = (frameMs / 250L) * 250L
                    filmstripCache.put("filmstrip_${uriString}_${bucketMs}", thumb)
                    result[idx] = thumb
                }
            }
        } catch (_: Throwable) {
            // Return whatever was collected cleanly
        } finally {
            runCatching { retriever.release() }
        }
        result.filter { it.width > 1 && !it.isRecycled }
    }

    suspend fun captureFreezeFrameToFile(
        uriString: String,
        positionMs: Long,
        outputFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            val bmp = retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext false
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            bmp.recycle()
            outputFile.exists() && outputFile.length() > 0L
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Detects black frames, frozen/static segments, and sharp scene cuts across a clip.
     */
    suspend fun detectSceneCutsAndBlackFrozenFrames(
        uriString: String,
        durationMs: Long,
        sampleCount: Int = 24
    ): SceneAnalysisResult = withContext(Dispatchers.IO) {
        val safeDuration = durationMs.coerceAtLeast(1_000L)
        val steps = sampleCount.coerceIn(8, 40)
        val stepMs = safeDuration / steps
        val retriever = MediaMetadataRetriever()
        val samples = mutableListOf<Pair<Long, IntArray>>()

        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            for (i in 0 until steps) {
                val ms = i * stepMs
                val raw = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val tiny = Bitmap.createScaledBitmap(raw, 24, 16, true)
                    if (tiny !== raw) raw.recycle()
                    val lumas = IntArray(24 * 16)
                    for (y in 0 until 16) {
                        for (x in 0 until 24) {
                            val px = tiny.getPixel(x, y)
                            lumas[y * 24 + x] = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
                        }
                    }
                    tiny.recycle()
                    samples += ms to lumas
                }
            }
        } catch (_: Throwable) {
            // Best effort
        } finally {
            runCatching { retriever.release() }
        }

        analyzeLumaSequence(samples, safeDuration)
    }

    /**
     * Scans video edges across sampled frames to crop out top/bottom letterbox or side pillarbox black bars.
     */
    suspend fun detectBlackBarsForAutoCrop(
        uriString: String,
        durationMs: Long
    ): NormalizedCropRect = withContext(Dispatchers.IO) {
        val safeDur = durationMs.coerceAtLeast(1_000L)
        val sampleTimes = listOf(safeDur / 5, safeDur / 2, (safeDur * 4) / 5)
        val retriever = MediaMetadataRetriever()
        val bitmaps = mutableListOf<Bitmap>()

        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            for (ms in sampleTimes) {
                val raw = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val scaled = Bitmap.createScaledBitmap(raw, 64, 64, true)
                    if (scaled !== raw) raw.recycle()
                    bitmaps += scaled
                }
            }
        } catch (_: Throwable) {
            return@withContext NormalizedCropRect()
        } finally {
            runCatching { retriever.release() }
        }

        val cropRect = detectBlackBarRectFromFrames(bitmaps)
        bitmaps.forEach { it.recycle() }
        cropRect
    }

    /**
     * Estimates jitter motion vectors between frames and smooths trajectory via a Moving-Average low-pass filter
     * for Software EIS Motion Smoothing.
     */
    suspend fun estimateMotionStabilizationCurve(
        uriString: String,
        trimStartMs: Long,
        trimEndMs: Long,
        strength: Float
    ): List<MotionOffsetSample> = withContext(Dispatchers.IO) {
        if (strength <= 0.05f) return@withContext emptyList()
        val span = (trimEndMs - trimStartMs).coerceAtLeast(500L)
        val sampleCount = (span / 350L).toInt().coerceIn(4, 24)
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Pair<Long, IntArray>>()

        try {
            retriever.setDataSource(context, Uri.parse(uriString))
            for (i in 0..sampleCount) {
                val ms = trimStartMs + (span * i) / sampleCount
                val raw = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val tiny = Bitmap.createScaledBitmap(raw, 32, 32, true)
                    if (tiny !== raw) raw.recycle()
                    val lumas = IntArray(32 * 32)
                    for (y in 0 until 32) {
                        for (x in 0 until 32) {
                            val px = tiny.getPixel(x, y)
                            lumas[y * 32 + x] = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
                        }
                    }
                    tiny.recycle()
                    frames += ((ms - trimStartMs) * 1000L) to lumas
                }
            }
        } catch (_: Throwable) {
            return@withContext emptyList()
        } finally {
            runCatching { retriever.release() }
        }

        if (frames.size < 3) return@withContext emptyList()
        val rawX = FloatArray(frames.size)
        val rawY = FloatArray(frames.size)
        for (i in 1 until frames.size) {
            val (dx, dy) = estimateBlockShift(frames[i - 1].second, frames[i].second, 32, 32)
            rawX[i] = rawX[i - 1] + dx
            rawY[i] = rawY[i - 1] + dy
        }

        val smoothedX = smoothMovingAverage(rawX, radius = 2)
        val smoothedY = smoothMovingAverage(rawY, radius = 2)
        val clampedGain = strength.coerceIn(0f, 1f) * 0.045f

        frames.mapIndexed { idx, (timeUs, _) ->
            val corrX = ((smoothedX[idx] - rawX[idx]) * clampedGain).coerceIn(-0.07f, 0.07f)
            val corrY = ((smoothedY[idx] - rawY[idx]) * clampedGain).coerceIn(-0.07f, 0.07f)
            MotionOffsetSample(timeUs = timeUs, shiftXNorm = corrX, shiftYNorm = corrY)
        }
    }

    companion object {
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
}
