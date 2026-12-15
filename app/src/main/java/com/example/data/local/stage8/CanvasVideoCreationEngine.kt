package com.example.data.local.stage8

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.core.util.suspendRunCatching
import com.example.data.local.audio.ArabicTtsSynthesizer
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.CollageGridLayout
import com.example.data.model.EditorAspectRatio
import com.example.data.model.FastPromoSpec
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.OverlayBgTheme
import com.example.data.model.OverlayGeneratorMode
import com.example.data.model.ReelsTemplateStyle
import com.example.data.model.SlideshowSlideItem
import com.example.data.model.SlideshowTransitionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class CanvasVideoCreationEngine(
    private val context: Context,
    audioEngine: AudioCodecAndTagEngine,
    losslessTools: LosslessVideoToolsEngine
) {
    private val ops = CanvasVideoEncoderOps(context, audioEngine, losslessTools)
    private val slideshowAndCollageOps = CanvasSlideshowAndCollageOps(context, ops)

    fun dimensionsForAspect(aspectRatio: EditorAspectRatio): Pair<Int, Int> =
        ops.dimensionsForAspect(aspectRatio)

    suspend fun generateSlideshowMp4(
        slides: List<SlideshowSlideItem>,
        aspectRatio: EditorAspectRatio,
        transition: SlideshowTransitionType,
        template: ReelsTemplateStyle,
        musicUriString: String = "",
        fps: Int = 24,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = slideshowAndCollageOps.generateSlideshowMp4(
        slides, aspectRatio, transition, template, musicUriString, fps, saveFolderUri, onProgress
    )

    suspend fun generatePhotoCollageGridMp4(
        imageUris: List<String>,
        layout: CollageGridLayout,
        aspectRatio: EditorAspectRatio,
        title: String,
        durationMs: Long = 8000L,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = slideshowAndCollageOps.generatePhotoCollageGridMp4(
        imageUris, layout, aspectRatio, title, durationMs, musicUriString, saveFolderUri, onProgress
    )

    suspend fun compileFramesSequenceMp4(
        framePathsOrUris: List<String>,
        fps: Int = 12,
        aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = slideshowAndCollageOps.compileFramesSequenceMp4(
        framePathsOrUris, fps, aspectRatio, musicUriString, saveFolderUri, onProgress
    )

    suspend fun generateTextToVideoReelsMp4(
        scriptText: String,
        title: String,
        template: ReelsTemplateStyle,
        aspectRatio: EditorAspectRatio,
        useTtsVoice: Boolean,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val cards = splitScriptIntoCards(scriptText)
            require(cards.isNotEmpty()) { "أدخل نصاً أو مقالاً لتحويله إلى فيديو ريلز" }
            val (w, h) = ops.dimensionsForAspect(aspectRatio)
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

            ops.renderCanvasVideoToStorage(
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

                ops.drawGradientBackground(canvas, w.toFloat(), h.toFloat(), template.bgTopArgb.toInt(), template.bgBottomArgb.toInt())

                val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = template.accentArgb.toInt()
                    alpha = 38
                }
                val pulseR = w * (0.28f + 0.05f * sin(timeMs * 0.003).toFloat())
                canvas.drawCircle(w * 0.5f, h * 0.45f, pulseR, orbPaint)

                if (title.isNotBlank()) {
                    val hdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = template.accentArgb.toInt()
                        textSize = w * 0.036f
                        textAlign = Paint.Align.CENTER
                        typeface = cairo ?: Typeface.DEFAULT_BOLD
                    }
                    canvas.drawText(title, w * 0.5f, h * 0.14f, hdrPaint)
                }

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

    suspend fun generateFastPromoMp4(
        spec: FastPromoSpec,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val (w, h) = ops.dimensionsForAspect(spec.aspectRatio)
            val bitmaps = spec.imageUris.map { ops.decodeScaledBitmap(it, w, h) }
            val slideCount = max(3, bitmaps.size)
            val slideDur = spec.slideDurationMs.coerceIn(1400L, 5000L)
            val totalMs = slideCount * slideDur
            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()

            try {
                ops.renderCanvasVideoToStorage(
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

                    ops.drawGradientBackground(canvas, w.toFloat(), h.toFloat(), spec.style.bgTopArgb.toInt(), spec.style.bgBottomArgb.toInt())

                    if (bitmaps.isNotEmpty()) {
                        val bmp = bitmaps[idx % bitmaps.size]
                        val imgRect = RectF(w * 0.08f, h * 0.22f, w * 0.92f, h * 0.68f)
                        canvas.save()
                        val path = android.graphics.Path().apply { addRoundRect(imgRect, 28f, 28f, android.graphics.Path.Direction.CW) }
                        canvas.clipPath(path)
                        ops.drawBitmapCenterCropScaled(canvas, bmp, imgRect, 1.0f + localU * 0.12f, Paint(Paint.FILTER_BITMAP_FLAG))
                        canvas.restore()
                    }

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

    suspend fun generateProgressOrCountdownMp4(
        mode: OverlayGeneratorMode,
        bgTheme: OverlayBgTheme,
        durationSec: Int = 5,
        accentArgb: Int = 0xFF00E5A3.toInt(),
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val totalMs = when (mode) {
                OverlayGeneratorMode.COUNTDOWN_321 -> 3_000L
                OverlayGeneratorMode.COUNTDOWN_10 -> 10_000L
                else -> durationSec.coerceIn(3, 60) * 1000L
            }
            val isBar = mode == OverlayGeneratorMode.PROGRESS_BAR_LINEAR
            val w = if (isBar) 1080 else 720
            val h = if (isBar) 240 else 720
            val mono = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()

            ops.renderCanvasVideoToStorage(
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
                            style = Paint.Style.STROKE
                            strokeWidth = 18f
                        }
                        val ringFg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = accentArgb
                            style = Paint.Style.STROKE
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
                            style = Paint.Style.STROKE
                            strokeWidth = 24f
                        }
                        val fgP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = accentArgb
                            style = Paint.Style.STROKE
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
    ): LosslessOperationOutput = ops.renderCanvasVideoToStorage(
        fileName, width, height, fps, totalDurationMs, optionalAudioUri, optionalPcmAudio, saveFolderUri, onProgress, drawFrame
    )

    companion object {
        fun computeCollageRects(layout: CollageGridLayout, w: Float, h: Float, gap: Float = 16f): List<RectF> =
            CanvasVideoEncoderOps.computeCollageRects(layout, w, h, gap)

        fun splitScriptIntoCards(rawText: String, maxCharsPerCard: Int = 72): List<String> =
            CanvasVideoEncoderOps.splitScriptIntoCards(rawText, maxCharsPerCard)
    }
}
