package com.example.data.stage8

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.audio.ArabicTtsSynthesizer
import com.example.data.audio.AudioBitrateOption
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.AudioDspProcessor
import com.example.data.audio.AudioExportFormat
import com.example.data.audio.AudioSampleRateOption
import com.example.data.audio.PcmAudioBuffer
import com.example.data.editor.EditorAspectRatio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class CanvasVideoCreationEngine(
    private val context: Context,
    private val audioEngine: AudioCodecAndTagEngine,
    private val losslessTools: LosslessVideoToolsEngine
) {

    fun dimensionsForAspect(aspectRatio: EditorAspectRatio): Pair<Int, Int> = when (aspectRatio) {
        EditorAspectRatio.RATIO_9_16 -> 720 to 1280
        EditorAspectRatio.RATIO_1_1 -> 720 to 720
        EditorAspectRatio.RATIO_4_5 -> 720 to 896
        EditorAspectRatio.RATIO_2_35_1 -> 1280 to 544
        else -> 1280 to 720
    }

    /**
     * 1. Photo Slideshow Video Maker (with custom durations/beat-sync, 5 transitions, Reels templates & BGM).
     */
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
        runCatching {
            require(slides.isNotEmpty()) { "أضف صورة واحدة على الأقل لصناعة الفيديو" }
            val (w, h) = dimensionsForAspect(aspectRatio)
            val bitmaps = slides.map { decodeScaledBitmap(it.imageUri, w, h) }
            val totalMs = slides.sumOf { it.durationMs.coerceAtLeast(800L) }
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            val slideStarts = mutableListOf<Long>()
            var acc = 0L
            slides.forEach {
                slideStarts += acc
                acc += it.durationMs.coerceAtLeast(800L)
            }

            try {
                renderCanvasVideoToStorage(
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

                    drawGradientBackground(canvas, w.toFloat(), h.toFloat(), template.bgTopArgb.toInt(), template.bgBottomArgb.toInt())

                    val curBmp = bitmaps[slideIdx]
                    val nextBmp = if (slideIdx < bitmaps.lastIndex) bitmaps[slideIdx + 1] else null
                    val transFrac = ((u - 0.78f) / 0.22f).coerceIn(0f, 1f)

                    drawSlideWithTransition(canvas, curBmp, nextBmp, w.toFloat(), h.toFloat(), u, transFrac, transition)

                    if (template != ReelsTemplateStyle.NONE) {
                        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = template.accentArgb.toInt()
                            setStyle(Paint.Style.STROKE)
                            strokeWidth = 8f
                        }
                        canvas.drawRoundRect(RectF(20f, 20f, w - 20f, h - 20f), 28f, 28f, borderPaint)
                    }

                    val caption = slides[slideIdx].caption.trim()
                    if (caption.isNotEmpty()) {
                        drawArabicCaptionBanner(canvas, caption, w.toFloat(), h.toFloat(), template.accentArgb.toInt(), cairo)
                    }
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /**
     * 2. Photo Collage Video Grid (2 / 3 / 4 / 6 animated cells inside video).
     */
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
        runCatching {
            require(imageUris.isNotEmpty()) { "اختر صوراً لصنع الكولاج المتحرك" }
            val (w, h) = dimensionsForAspect(aspectRatio)
            val slots = layout.slotCount
            val bitmaps = (0 until slots).map { idx ->
                decodeScaledBitmap(imageUris[idx % imageUris.size], w / 2, h / 2)
            }
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            try {
                val cellRects = computeCollageRects(layout, w.toFloat(), h.toFloat())
                renderCanvasVideoToStorage(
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
                    drawGradientBackground(canvas, w.toFloat(), h.toFloat(), 0xFF0A0F1A.toInt(), 0xFF172033.toInt())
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
                            drawBitmapCenterCropScaled(canvas, bitmaps[idx], rect, zoom, p)
                            canvas.restore()

                            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0x66FFFFFF
                                setStyle(Paint.Style.STROKE)
                                strokeWidth = 3f
                            }
                            canvas.drawRoundRect(rect, 22f, 22f, stroke)
                        }
                    }
                    if (title.isNotBlank()) {
                        drawArabicCaptionBanner(canvas, title, w.toFloat(), h.toFloat(), 0xFF00E5A3.toInt(), cairo)
                    }
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /**
     * 3. Time-Lapse & Stop-Motion Compiler from CameraX JPEGs or imported photos at 6..60 FPS.
     */
    suspend fun compileFramesSequenceMp4(
        framePathsOrUris: List<String>,
        fps: Int = 12,
        aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            require(framePathsOrUris.isNotEmpty()) { "أضف أو التقط لقطة واحدة على الأقل" }
            val safeFps = fps.coerceIn(6, 60)
            val (w, h) = dimensionsForAspect(aspectRatio)
            val frameDurationMs = (1000L / safeFps).coerceAtLeast(16L)
            val totalMs = framePathsOrUris.size * frameDurationMs

            val cachedIndex = mutableMapOf<Int, Bitmap>()
            try {
                renderCanvasVideoToStorage(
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
                    // Keep small 3-frame rolling bitmap cache to protect memory on long Time-Lapse sequences
                    val bmp = cachedIndex.getOrPut(idx) {
                        if (cachedIndex.size > 3) {
                            val oldestKey = cachedIndex.keys.first()
                            cachedIndex.remove(oldestKey)?.recycle()
                        }
                        decodeScaledBitmap(framePathsOrUris[idx], w, h)
                    }
                    canvas.drawColor(Color.BLACK)
                    drawBitmapCenterCropScaled(canvas, bmp, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            } finally {
                cachedIndex.values.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /**
     * 4. Text-to-Video Reels Generator: splits Arabic/English text into kinetic cards,
     * optionally synthesizes TTS narration, and renders crisp animated Reels MP4.
     */
    suspend fun generateTextToVideoReelsMp4(
        scriptText: String,
        title: String,
        template: ReelsTemplateStyle,
        aspectRatio: EditorAspectRatio,
        useTtsVoice: Boolean,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val cards = splitScriptIntoCards(scriptText)
            require(cards.isNotEmpty()) { "أدخل نصاً أو مقالاً لتحويله إلى فيديو ريلز" }
            val (w, h) = dimensionsForAspect(aspectRatio)
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            var ttsPcm: PcmAudioBuffer? = null
            if (useTtsVoice) {
                val tts = ArabicTtsSynthesizer(context)
                ttsPcm = tts.synthesizeToBuffer(scriptText, rate = 1.0f, pitch = 1.0f).getOrNull()
                tts.release()
            }

            val totalMs = ttsPcm?.durationMs?.coerceIn(3_000L, 120_000L)
                ?: (cards.size * 2800L).coerceAtLeast(3000L)
            val cardSpanMs = totalMs / cards.size

            renderCanvasVideoToStorage(
                fileName = "TextReels_${System.currentTimeMillis()}.mp4",
                width = w,
                height = h,
                fps = 24,
                totalDurationMs = totalMs,
                optionalAudioUri = "",
                optionalPcmAudio = ttsPcm,
                saveFolderUri = saveFolderUri,
                onProgress = onProgress
            ) { canvas, timeMs ->
                val idx = (timeMs / cardSpanMs.coerceAtLeast(1L)).toInt().coerceIn(0, cards.lastIndex)
                val localT = ((timeMs - idx * cardSpanMs).toFloat() / cardSpanMs.toFloat()).coerceIn(0f, 1f)
                val fadeIn = min(1f, localT * 4.5f)
                val slideUpOffset = (1f - fadeIn) * 48f

                drawGradientBackground(canvas, w.toFloat(), h.toFloat(), template.bgTopArgb.toInt(), template.bgBottomArgb.toInt())

                // Subtle decorative animated orb
                val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = template.accentArgb.toInt()
                    alpha = 38
                }
                val pulseR = w * (0.28f + 0.05f * sin(timeMs * 0.003).toFloat())
                canvas.drawCircle(w * 0.5f, h * 0.45f, pulseR, orbPaint)

                // Header badge
                if (title.isNotBlank()) {
                    val hdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = template.accentArgb.toInt()
                        textSize = w * 0.036f
                        textAlign = Paint.Align.CENTER
                        typeface = cairo ?: Typeface.DEFAULT_BOLD
                    }
                    canvas.drawText(title, w * 0.5f, h * 0.14f, hdrPaint)
                }

                // Multi-line Arabic StaticLayout body centered neatly
                val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    alpha = (fadeIn * 255).toInt()
                    textSize = w * 0.054f
                    typeface = cairo ?: Typeface.DEFAULT_BOLD
                }
                val boxWidth = (w * 0.82f).toInt().coerceAtLeast(120)
                val layout = StaticLayout.Builder.obtain(cards[idx], 0, cards[idx].length, textPaint, boxWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(6f, 1.15f)
                    .build()
                canvas.save()
                canvas.translate((w - boxWidth) * 0.5f, h * 0.48f - layout.height * 0.5f + slideUpOffset)
                layout.draw(canvas)
                canvas.restore()

                // Progress indicator across cards
                val progW = w * 0.72f
                val left = (w - progW) * 0.5f
                val y = h * 0.88f
                val trackP = Paint().apply { color = 0x33FFFFFF }
                val fillP = Paint().apply { color = template.accentArgb.toInt() }
                canvas.drawRoundRect(RectF(left, y, left + progW, y + 8f), 4f, 4f, trackP)
                val frac = (timeMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                canvas.drawRoundRect(RectF(left, y, left + progW * frac, y + 8f), 4f, 4f, fillP)
            }
        }
    }

    /**
     * 5. Fast Promo Maker (Brand + Offer Badge + Headline + Kinetic Images + CTA).
     */
    suspend fun generateFastPromoMp4(
        spec: FastPromoSpec,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val (w, h) = dimensionsForAspect(spec.aspectRatio)
            val bitmaps = spec.imageUris.map { decodeScaledBitmap(it, w, h) }
            val slideCount = max(3, bitmaps.size)
            val slideDur = spec.slideDurationMs.coerceIn(1400L, 5000L)
            val totalMs = slideCount * slideDur
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            try {
                renderCanvasVideoToStorage(
                    fileName = "Promo_${System.currentTimeMillis()}.mp4",
                    width = w,
                    height = h,
                    fps = 24,
                    totalDurationMs = totalMs,
                    optionalAudioUri = musicUriString,
                    optionalPcmAudio = null,
                    saveFolderUri = saveFolderUri,
                    onProgress = onProgress
                ) { canvas, timeMs ->
                    val idx = (timeMs / slideDur).toInt().coerceIn(0, slideCount - 1)
                    val localU = ((timeMs - idx * slideDur).toFloat() / slideDur.toFloat()).coerceIn(0f, 1f)

                    drawGradientBackground(canvas, w.toFloat(), h.toFloat(), spec.style.bgTopArgb.toInt(), spec.style.bgBottomArgb.toInt())

                    if (bitmaps.isNotEmpty()) {
                        val bmp = bitmaps[idx % bitmaps.size]
                        val imgRect = RectF(w * 0.08f, h * 0.22f, w * 0.92f, h * 0.68f)
                        canvas.save()
                        val path = android.graphics.Path().apply { addRoundRect(imgRect, 28f, 28f, android.graphics.Path.Direction.CW) }
                        canvas.clipPath(path)
                        drawBitmapCenterCropScaled(canvas, bmp, imgRect, 1.0f + localU * 0.12f, Paint(Paint.FILTER_BITMAP_FLAG))
                        canvas.restore()
                    }

                    // Offer badge pill
                    if (spec.badgeText.isNotBlank()) {
                        val pillRect = RectF(w * 0.28f, h * 0.08f, w * 0.72f, h * 0.15f)
                        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.style.accentArgb.toInt() }
                        canvas.drawRoundRect(pillRect, 40f, 40f, pillPaint)
                        val badgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.BLACK
                            textSize = w * 0.042f
                            textAlign = Paint.Align.CENTER
                            typeface = cairo ?: Typeface.DEFAULT_BOLD
                        }
                        canvas.drawText(spec.badgeText, w * 0.5f, pillRect.centerY() + w * 0.015f, badgeTxt)
                    }

                    // Brand + Headline + Pulsing CTA
                    val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.WHITE
                        textSize = w * 0.052f
                        textAlign = Paint.Align.CENTER
                        typeface = cairo ?: Typeface.DEFAULT_BOLD
                    }
                    canvas.drawText(spec.headline, w * 0.5f, h * 0.76f, headPaint)

                    val ctaPulse = 1f + 0.04f * sin(timeMs * 0.01).toFloat()
                    val ctaW = w * 0.66f * ctaPulse
                    val ctaRect = RectF((w - ctaW) * 0.5f, h * 0.83f, (w + ctaW) * 0.5f, h * 0.91f)
                    val ctaBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.style.accentArgb.toInt() }
                    canvas.drawRoundRect(ctaRect, 24f, 24f, ctaBg)
                    val ctaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        textSize = w * 0.040f
                        textAlign = Paint.Align.CENTER
                        typeface = cairo ?: Typeface.DEFAULT_BOLD
                    }
                    canvas.drawText(spec.ctaText, w * 0.5f, ctaRect.centerY() + w * 0.014f, ctaPaint)
                }
            } finally {
                bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /**
     * 6. Countdown & Animated Progress Bar Overlay Generator (supports Green/Blue Screen Chroma Key or Dark Theme).
     */
    suspend fun generateProgressOrCountdownMp4(
        mode: OverlayGeneratorMode,
        bgTheme: OverlayBgTheme,
        durationSec: Int = 5,
        accentArgb: Int = 0xFF00E5A3.toInt(),
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val totalMs = when (mode) {
                OverlayGeneratorMode.COUNTDOWN_321 -> 3_000L
                OverlayGeneratorMode.COUNTDOWN_10 -> 10_000L
                else -> durationSec.coerceIn(3, 60) * 1000L
            }
            val isBar = mode == OverlayGeneratorMode.PROGRESS_BAR_LINEAR
            val w = if (isBar) 1080 else 720
            val h = if (isBar) 240 else 720
            val mono = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()

            renderCanvasVideoToStorage(
                fileName = "Overlay_${mode.name}_${System.currentTimeMillis()}.mp4",
                width = w,
                height = h,
                fps = 30,
                totalDurationMs = totalMs,
                optionalAudioUri = "",
                optionalPcmAudio = null,
                saveFolderUri = saveFolderUri,
                onProgress = onProgress
            ) { canvas, timeMs ->
                canvas.drawColor(bgTheme.bgArgb)
                val progress = (timeMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

                when (mode) {
                    OverlayGeneratorMode.COUNTDOWN_321, OverlayGeneratorMode.COUNTDOWN_10 -> {
                        val remainingSec = ceil((totalMs - timeMs) / 1000.0).toInt().coerceAtLeast(1)
                        val subFrac = ((timeMs % 1000L) / 1000f).coerceIn(0f, 1f)
                        val cx = w * 0.5f
                        val cy = h * 0.5f
                        val rad = min(w, h) * 0.34f

                        val ringBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = 0x55FFFFFF
                            setStyle(Paint.Style.STROKE)
                            strokeWidth = 18f
                        }
                        val ringFg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = accentArgb
                            setStyle(Paint.Style.STROKE)
                            strokeCap = Paint.Cap.ROUND
                            strokeWidth = 18f
                        }
                        val oval = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
                        canvas.drawCircle(cx, cy, rad, ringBg)
                        canvas.drawArc(oval, -90f, (1f - subFrac) * 360f, false, ringFg)

                        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.WHITE
                            textSize = min(w, h) * 0.34f
                            textAlign = Paint.Align.CENTER
                            typeface = mono ?: Typeface.DEFAULT_BOLD
                        }
                        canvas.drawText(remainingSec.toString(), cx, cy + min(w, h) * 0.11f, numPaint)
                    }
                    OverlayGeneratorMode.PROGRESS_BAR_LINEAR -> {
                        val pad = w * 0.06f
                        val track = RectF(pad, h * 0.38f, w - pad, h * 0.62f)
                        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55111827 }
                        val fgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentArgb }
                        canvas.drawRoundRect(track, 24f, 24f, bgP)
                        canvas.drawRoundRect(RectF(track.left, track.top, track.left + track.width() * progress, track.bottom), 24f, 24f, fgP)

                        val pctText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.WHITE
                            textSize = h * 0.24f
                            textAlign = Paint.Align.CENTER
                            typeface = mono ?: Typeface.DEFAULT_BOLD
                        }
                        canvas.drawText("${(progress * 100).toInt()}%", w * 0.5f, h * 0.26f, pctText)
                    }
                    OverlayGeneratorMode.PROGRESS_CIRCLE_RING -> {
                        val cx = w * 0.5f
                        val cy = h * 0.5f
                        val rad = min(w, h) * 0.34f
                        val oval = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
                        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = 0x44FFFFFF
                            setStyle(Paint.Style.STROKE)
                            strokeWidth = 24f
                        }
                        val fgP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = accentArgb
                            setStyle(Paint.Style.STROKE)
                            strokeCap = Paint.Cap.ROUND
                            strokeWidth = 24f
                        }
                        canvas.drawCircle(cx, cy, rad, bgP)
                        canvas.drawArc(oval, -90f, progress * 360f, false, fgP)

                        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.WHITE
                            textSize = w * 0.15f
                            textAlign = Paint.Align.CENTER
                            typeface = mono ?: Typeface.DEFAULT_BOLD
                        }
                        canvas.drawText("${(progress * 100).toInt()}%", cx, cy + w * 0.05f, txt)
                    }
                }
            }
        }
    }

    internal suspend fun renderCanvasVideoToStorage(
        fileName: String,
        width: Int,
        height: Int,
        fps: Int,
        totalDurationMs: Long,
        optionalAudioUri: String,
        optionalPcmAudio: PcmAudioBuffer?,
        saveFolderUri: String,
        onProgress: (Int) -> Unit,
        drawFrame: (Canvas, Long) -> Unit
    ): LosslessOperationOutput {
        val w = (width / 16) * 16
        val h = (height / 16) * 16
        val safeFps = fps.coerceIn(6, 60)
        val safeDur = totalDurationMs.coerceIn(800L, 120_000L)
        val totalFrames = ((safeDur * safeFps) / 1000L).toInt().coerceAtLeast(safeFps)

        val workDir = File(context.cacheDir, "vcreate_${System.currentTimeMillis()}").apply { mkdirs() }
        val outMp4 = File(workDir, fileName)
        val tempAudioFile = File(workDir, "audio_track.m4a")

        try {
            // Optional audio track (either decoded BGM URI or TTS PCM buffer -> AAC M4A)
            var hasAudioTrack = false
            val pcmToMux: PcmAudioBuffer? = when {
                optionalPcmAudio != null -> optionalPcmAudio
                optionalAudioUri.isNotBlank() -> audioEngine.decodeUriToPcm(optionalAudioUri, maxDurationMs = safeDur).getOrNull()
                else -> null
            }
            if (pcmToMux != null && pcmToMux.frameCount > 0) {
                val fitted = if (pcmToMux.durationMs < safeDur) {
                    AudioDspProcessor.extendSeamlessLoop(pcmToMux, safeDur, crossfadeMs = 200)
                } else {
                    AudioDspProcessor.sliceBuffer(pcmToMux, 0L, safeDur)
                }
                val enc = audioEngine.encodeAndSaveAudio(
                    buffer = fitted,
                    baseName = "tmp_canvas_aac",
                    format = AudioExportFormat.M4A_AAC,
                    bitrateOption = AudioBitrateOption.KBPS_192,
                    sampleRateOption = AudioSampleRateOption.HZ_44100
                )
                enc.onSuccess { out ->
                    context.contentResolver.openInputStream(Uri.parse(out.uriString))?.use { inp ->
                        tempAudioFile.outputStream().use { it.write(inp.readBytes()) }
                    }
                    hasAudioTrack = tempAudioFile.exists() && tempAudioFile.length() > 128L
                }
            }

            val videoFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, safeFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val aExtractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var muxerStarted = false

            try {
                vCodec.configure(videoFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val inputSurface = vCodec.createInputSurface()
                vCodec.start()

                var aTrackSrc = -1
                var aFmt: MediaFormat? = null
                if (hasAudioTrack) {
                    aExtractor.setDataSource(tempAudioFile.absolutePath)
                    for (t in 0 until aExtractor.trackCount) {
                        val fmt = aExtractor.getTrackFormat(t)
                        if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                            aTrackSrc = t
                            aFmt = fmt
                            break
                        }
                    }
                }

                muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var vTrackMux = -1
                var aTrackMux = -1
                val info = MediaCodec.BufferInfo()

                fun drainVideo(eos: Boolean) {
                    if (eos) vCodec.signalEndOfInputStream()
                    while (true) {
                        val outIdx = vCodec.dequeueOutputBuffer(info, 8_000L)
                        if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            if (!eos) break
                        } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            vTrackMux = muxer.addTrack(vCodec.outputFormat)
                            if (aTrackSrc >= 0 && aFmt != null) {
                                aExtractor.selectTrack(aTrackSrc)
                                aTrackMux = muxer.addTrack(aFmt)
                            }
                            muxer.start()
                            muxerStarted = true
                        } else if (outIdx >= 0) {
                            val buf = vCodec.getOutputBuffer(outIdx)
                            if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer.writeSampleData(vTrackMux, buf, info)
                            }
                            vCodec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }

                for (frameIdx in 0 until totalFrames) {
                    val timeMs = (frameIdx.toLong() * 1000L) / safeFps
                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        drawFrame(canvas, timeMs)
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    drainVideo(eos = false)
                    if (frameIdx % 8 == 0) onProgress((frameIdx * 85) / totalFrames)
                }
                drainVideo(eos = true)

                if (muxerStarted && aTrackMux >= 0) {
                    val aBuf = ByteBuffer.allocate(65536)
                    val aInfo = MediaCodec.BufferInfo()
                    while (true) {
                        val sz = aExtractor.readSampleData(aBuf, 0)
                        if (sz < 0) break
                        aInfo.offset = 0
                        aInfo.size = sz
                        aInfo.presentationTimeUs = aExtractor.sampleTime
                        aInfo.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
                        muxer.writeSampleData(aTrackMux, aBuf, aInfo)
                        aExtractor.advance()
                    }
                }
                onProgress(95)
            } finally {
                runCatching { vCodec.stop() }
                runCatching { vCodec.release() }
                runCatching { aExtractor.release() }
                if (muxerStarted) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
            }

            if (!outMp4.exists() || outMp4.length() == 0L) {
                throw IllegalStateException("تعذر إنشاء ملف الفيديو")
            }
            val savedUri = losslessTools.saveVideoOrContainerToStorage(outMp4, fileName, "video/mp4", saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ ملف الفيديو الناتج")
            onProgress(100)
            return LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(fileName),
                totalOutputBytes = outMp4.length(),
                note = "تم إنتاج الفيديو بنجاح (${outMp4.length() / 1024} KB)"
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun decodeScaledBitmap(uriOrPath: String, maxW: Int, maxH: Int): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val isFile = uriOrPath.startsWith("/")
        if (isFile) {
            BitmapFactory.decodeFile(uriOrPath, opts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
        var sampleSize = 1
        val reqMax = max(maxW, maxH).coerceAtLeast(360)
        while (max(opts.outWidth / sampleSize, opts.outHeight / sampleSize) > reqMax * 2) {
            sampleSize *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = if (isFile) {
            BitmapFactory.decodeFile(uriOrPath, decOpts)
        } else {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { BitmapFactory.decodeStream(it, null, decOpts) }
        }
        return bmp ?: Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
    }

    private fun drawGradientBackground(canvas: Canvas, w: Float, h: Float, topColor: Int, bottomColor: Int) {
        val bg = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, bg)
    }

    private fun drawSlideWithTransition(
        canvas: Canvas,
        cur: Bitmap,
        next: Bitmap?,
        w: Float,
        h: Float,
        u: Float,
        transFrac: Float,
        transition: SlideshowTransitionType
    ) {
        val full = RectF(0f, 0f, w, h)
        when (transition) {
            SlideshowTransitionType.KEN_BURNS -> {
                val scale = 1.0f + u * 0.14f
                drawBitmapCenterCropScaled(canvas, cur, full, scale, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            SlideshowTransitionType.CROSS_FADE -> {
                drawBitmapCenterCropScaled(canvas, cur, full, 1.04f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (transFrac * 255).toInt() }
                    drawBitmapCenterCropScaled(canvas, next, full, 1.0f, p)
                }
            }
            SlideshowTransitionType.SLIDE_LEFT -> {
                val dx = if (next != null) -transFrac * w else 0f
                drawBitmapCenterCropScaled(canvas, cur, RectF(dx, 0f, w + dx, h), 1.02f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    drawBitmapCenterCropScaled(canvas, next, RectF(w + dx, 0f, w * 2 + dx, h), 1.02f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
            SlideshowTransitionType.ZOOM_PULSE -> {
                val zoom = 1.0f + 0.12f * sin(u * PI).toFloat()
                drawBitmapCenterCropScaled(canvas, cur, full, zoom, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            SlideshowTransitionType.WIPE_HORIZONTAL -> {
                drawBitmapCenterCropScaled(canvas, cur, full, 1.0f, Paint(Paint.FILTER_BITMAP_FLAG))
                if (next != null && transFrac > 0.01f) {
                    canvas.save()
                    canvas.clipRect(0f, 0f, w * transFrac, h)
                    drawBitmapCenterCropScaled(canvas, next, full, 1.0f, Paint(Paint.FILTER_BITMAP_FLAG))
                    canvas.restore()
                }
            }
        }
    }

    private fun drawBitmapCenterCropScaled(canvas: Canvas, bmp: Bitmap, dst: RectF, extraScale: Float, paint: Paint) {
        if (bmp.width <= 0 || bmp.height <= 0) return
        val scaleBase = max(dst.width() / bmp.width.toFloat(), dst.height() / bmp.height.toFloat())
        val finalScale = scaleBase * extraScale
        val dw = bmp.width * finalScale
        val dh = bmp.height * finalScale
        val left = dst.centerX() - dw * 0.5f
        val top = dst.centerY() - dh * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
    }

    private fun drawArabicCaptionBanner(canvas: Canvas, caption: String, w: Float, h: Float, accent: Int, typeface: Typeface?) {
        val pill = RectF(w * 0.08f, h * 0.78f, w * 0.92f, h * 0.89f)
        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA0A0F1A.toInt() }
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            setStyle(Paint.Style.STROKE)
            strokeWidth = 3f
        }
        canvas.drawRoundRect(pill, 22f, 22f, bgP)
        canvas.drawRoundRect(pill, 22f, 22f, strokeP)

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.040f
            textAlign = Paint.Align.CENTER
            this.typeface = typeface ?: Typeface.DEFAULT_BOLD
        }
        canvas.drawText(caption, w * 0.5f, pill.centerY() + w * 0.014f, tp)
    }

    companion object {
        fun computeCollageRects(layout: CollageGridLayout, w: Float, h: Float, gap: Float = 16f): List<RectF> {
            val pad = gap * 1.5f
            val innerW = w - pad * 2f
            val innerH = h - pad * 2f
            return when (layout) {
                CollageGridLayout.SPLIT_2_VERTICAL -> {
                    val cellH = (innerH - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + innerW, pad + cellH),
                        RectF(pad, pad + cellH + gap, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.TRIPLE_FEATURE -> {
                    val topH = innerH * 0.54f
                    val botTop = pad + topH + gap
                    val botW = (innerW - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + innerW, pad + topH),
                        RectF(pad, botTop, pad + botW, pad + innerH),
                        RectF(pad + botW + gap, botTop, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.GRID_2X2 -> {
                    val cw = (innerW - gap) / 2f
                    val ch = (innerH - gap) / 2f
                    listOf(
                        RectF(pad, pad, pad + cw, pad + ch),
                        RectF(pad + cw + gap, pad, pad + innerW, pad + ch),
                        RectF(pad, pad + ch + gap, pad + cw, pad + innerH),
                        RectF(pad + cw + gap, pad + ch + gap, pad + innerW, pad + innerH)
                    )
                }
                CollageGridLayout.GRID_3X2 -> {
                    val cw = (innerW - gap) / 2f
                    val ch = (innerH - gap * 2f) / 3f
                    (0 until 6).map { idx ->
                        val col = idx % 2
                        val row = idx / 2
                        val l = pad + col * (cw + gap)
                        val t = pad + row * (ch + gap)
                        RectF(l, t, l + cw, t + ch)
                    }
                }
            }
        }

        fun splitScriptIntoCards(rawText: String, maxCharsPerCard: Int = 72): List<String> {
            val sentences = rawText.trim()
                .split(Regex("""[\n.!؟]+"""))
                .map { it.trim() }
                .filter { it.isNotBlank() }
            val cards = mutableListOf<String>()
            sentences.forEach { sentence ->
                if (sentence.length <= maxCharsPerCard) {
                    cards += sentence
                } else {
                    val words = sentence.split(Regex("""\s+"""))
                    val buf = StringBuilder()
                    for (word in words) {
                        if (buf.length + word.length + 1 > maxCharsPerCard && buf.isNotEmpty()) {
                            cards += buf.toString().trim()
                            buf.clear()
                        }
                        if (buf.isNotEmpty()) buf.append(' ')
                        buf.append(word)
                    }
                    if (buf.isNotEmpty()) cards += buf.toString().trim()
                }
            }
            return cards
        }
    }
}
