package com.example.data.local.stage8

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.core.util.suspendRunCatching
import com.example.data.model.CollageGridLayout
import com.example.data.model.EditorAspectRatio
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.ReelsTemplateStyle
import com.example.data.model.SlideshowSlideItem
import com.example.data.model.SlideshowTransitionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

internal class CanvasSlideshowAndCollageOps(
    private val context: Context,
    private val ops: CanvasVideoEncoderOps
) {

    suspend fun generateSlideshowMp4(
        slides: List<SlideshowSlideItem>,
        aspectRatio: EditorAspectRatio,
        transition: SlideshowTransitionType,
        template: ReelsTemplateStyle,
        musicUriString: String = "",
        fps: Int = 24,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(slides.isNotEmpty()) { "أضف صورة واحدة على الأقل لصناعة الفيديو" }
            val (w, h) = ops.dimensionsForAspect(aspectRatio)
            val bitmaps = slides.map { ops.decodeScaledBitmap(it.imageUri, w, h) }
            val totalMs = slides.sumOf { it.durationMs.coerceAtLeast(800L) }
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            val slideStarts = mutableListOf<Long>()
            var acc = 0L
            slides.forEach {
                slideStarts += acc
                acc += it.durationMs.coerceAtLeast(800L)
            }

            try {
                ops.renderCanvasVideoToStorage(
                    fileName = "Slideshow_${System.currentTimeMillis()}.mp4",
                    width = w,
                    height = h,
                    fps = fps,
                    totalDurationMs = totalMs,
                    optionalAudioUri = musicUriString,
                    optionalPcmAudio = null,
                    saveFolderUri = saveFolderUri,
                    onProgress = onProgress
                ) { canvas, timeMs ->
                    val slideIdx = slideStarts.indexOfLast { timeMs >= it }.coerceIn(0, slides.lastIndex)
                    val slideStart = slideStarts[slideIdx]
                    val slideDur = slides[slideIdx].durationMs.coerceAtLeast(800L)
                    val u = ((timeMs - slideStart).toFloat() / slideDur.toFloat()).coerceIn(0f, 1f)

                    ops.drawGradientBackground(canvas, w.toFloat(), h.toFloat(), template.bgTopArgb.toInt(), template.bgBottomArgb.toInt())

                    val curBmp = bitmaps[slideIdx]
                    val nextBmp = if (slideIdx < bitmaps.lastIndex) bitmaps[slideIdx + 1] else null
                    val transFrac = ((u - 0.78f) / 0.22f).coerceIn(0f, 1f)

                    ops.drawSlideWithTransition(canvas, curBmp, nextBmp, w.toFloat(), h.toFloat(), u, transFrac, transition)

                    if (template != ReelsTemplateStyle.NONE) {
                        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = template.accentArgb.toInt()
                            style = Paint.Style.STROKE
                            strokeWidth = 8f
                        }
                        canvas.drawRoundRect(RectF(20f, 20f, w - 20f, h - 20f), 28f, 28f, borderPaint)
                    }

                    val caption = slides[slideIdx].caption.trim()
                    if (caption.isNotEmpty()) {
                        ops.drawArabicCaptionBanner(canvas, caption, w.toFloat(), h.toFloat(), template.accentArgb.toInt(), cairo)
                    }
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    suspend fun generatePhotoCollageGridMp4(
        imageUris: List<String>,
        layout: CollageGridLayout,
        aspectRatio: EditorAspectRatio,
        title: String,
        durationMs: Long = 8000L,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(imageUris.isNotEmpty()) { "اختر صوراً لصنع الكولاج المتحرك" }
            val (w, h) = ops.dimensionsForAspect(aspectRatio)
            val slots = layout.slotCount
            val bitmaps = (0 until slots).map { idx ->
                ops.decodeScaledBitmap(imageUris[idx % imageUris.size], w / 2, h / 2)
            }
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            try {
                val cellRects = CanvasVideoEncoderOps.computeCollageRects(layout, w.toFloat(), h.toFloat())
                ops.renderCanvasVideoToStorage(
                    fileName = "Collage_${layout.slotCount}Grid_${System.currentTimeMillis()}.mp4",
                    width = w,
                    height = h,
                    fps = 24,
                    totalDurationMs = durationMs.coerceIn(3000L, 30_000L),
                    optionalAudioUri = musicUriString,
                    optionalPcmAudio = null,
                    saveFolderUri = saveFolderUri,
                    onProgress = onProgress
                ) { canvas, timeMs ->
                    ops.drawGradientBackground(canvas, w.toFloat(), h.toFloat(), 0xFF0A0F1A.toInt(), 0xFF172033.toInt())
                    val globalT = (timeMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                    cellRects.forEachIndexed { idx, rect ->
                        val reveal = ((globalT * 2.5f) - idx * 0.16f).coerceIn(0f, 1f)
                        if (reveal > 0.01f) {
                            canvas.save()
                            val path = android.graphics.Path().apply {
                                addRoundRect(rect, 22f, 22f, android.graphics.Path.Direction.CW)
                            }
                            canvas.clipPath(path)
                            val zoom = 1.0f + 0.08f * sin(globalT * PI * 2.0 + idx).toFloat()
                            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
                                alpha = (reveal * 255).toInt()
                            }
                            ops.drawBitmapCenterCropScaled(canvas, bitmaps[idx], rect, zoom, p)
                            canvas.restore()

                            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0x66FFFFFF
                                style = Paint.Style.STROKE
                                strokeWidth = 3f
                            }
                            canvas.drawRoundRect(rect, 22f, 22f, stroke)
                        }
                    }
                    if (title.isNotBlank()) {
                        ops.drawArabicCaptionBanner(canvas, title, w.toFloat(), h.toFloat(), 0xFF00E5A3.toInt(), cairo)
                    }
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    suspend fun compileFramesSequenceMp4(
        framePathsOrUris: List<String>,
        fps: Int = 12,
        aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(framePathsOrUris.isNotEmpty()) { "أضف أو التقط لقطة واحدة على الأقل" }
            val safeFps = fps.coerceIn(6, 60)
            val (w, h) = ops.dimensionsForAspect(aspectRatio)
            val frameDurationMs = (1000L / safeFps).coerceAtLeast(16L)
            val totalMs = framePathsOrUris.size * frameDurationMs

            val cachedIndex = mutableMapOf<Int, Bitmap>()
            try {
                ops.renderCanvasVideoToStorage(
                    fileName = "Motion_${safeFps}fps_${System.currentTimeMillis()}.mp4",
                    width = w,
                    height = h,
                    fps = safeFps,
                    totalDurationMs = totalMs,
                    optionalAudioUri = musicUriString,
                    optionalPcmAudio = null,
                    saveFolderUri = saveFolderUri,
                    onProgress = onProgress
                ) { canvas, timeMs ->
                    val idx = ((timeMs * framePathsOrUris.size) / totalMs.coerceAtLeast(1L))
                        .toInt()
                        .coerceIn(0, framePathsOrUris.lastIndex)
                    val bmp = cachedIndex.getOrPut(idx) {
                        if (cachedIndex.size > 3) {
                            val oldestKey = cachedIndex.keys.first()
                            cachedIndex.remove(oldestKey)?.recycle()
                        }
                        ops.decodeScaledBitmap(framePathsOrUris[idx], w, h)
                    }
                    canvas.drawColor(Color.BLACK)
                    ops.drawBitmapCenterCropScaled(canvas, bmp, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            } finally {
                cachedIndex.values.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }
}
