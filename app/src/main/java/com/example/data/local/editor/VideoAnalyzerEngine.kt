package com.example.data.local.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.core.util.ThumbnailBitmapPoolAndCache
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.MotionOffsetSample
import com.example.data.model.NormalizedCropRect
import com.example.data.model.SceneAnalysisResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
        } finally {
            runCatching { retriever.release() }
        }

        analyzeLumaSequence(samples, safeDuration)
    }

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            return@withContext NormalizedCropRect()
        } finally {
            runCatching { retriever.release() }
        }

        val cropRect = detectBlackBarRectFromFrames(bitmaps)
        bitmaps.forEach { it.recycle() }
        cropRect
    }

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
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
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
        fun detectBlackBarRectFromFrames(bitmaps: List<Bitmap>): NormalizedCropRect =
            VideoSceneLumaAnalyzer.detectBlackBarRectFromFrames(bitmaps)

        fun analyzeLumaSequence(
            samples: List<Pair<Long, IntArray>>,
            totalDurationMs: Long
        ): SceneAnalysisResult = VideoSceneLumaAnalyzer.analyzeLumaSequence(samples, totalDurationMs)

        fun meanAbsDiff(a: IntArray, b: IntArray): Double =
            VideoSceneLumaAnalyzer.meanAbsDiff(a, b)

        fun estimateBlockShift(prev: IntArray, cur: IntArray, w: Int, h: Int): Pair<Float, Float> =
            VideoSceneLumaAnalyzer.estimateBlockShift(prev, cur, w, h)

        fun smoothMovingAverage(values: FloatArray, radius: Int = 2): FloatArray =
            VideoSceneLumaAnalyzer.smoothMovingAverage(values, radius)
    }
}
