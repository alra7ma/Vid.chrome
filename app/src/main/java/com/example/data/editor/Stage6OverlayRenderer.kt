package com.example.data.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

data class Stage6RenderedFrame(
    val hasOverlay: Boolean,
    val hasTextMatte: Boolean
)

class Stage6OverlayRenderer(private val context: Context) {

    private val fontCache = mutableMapOf<EditorFontChoice, Typeface>()
    private val qrCache = mutableMapOf<String, Bitmap>()

    fun resolveTypeface(choice: EditorFontChoice): Typeface {
        return fontCache.getOrPut(choice) {
            val resId = when (choice) {
                EditorFontChoice.CAIRO -> R.font.cairo
                EditorFontChoice.TAJAWAL -> R.font.tajawal
                EditorFontChoice.JETBRAINS_MONO -> R.font.jetbrains_mono
            }
            runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
                ?: Typeface.DEFAULT_BOLD
        }
    }

    fun getOrCreateQrBitmap(payload: String, sizePx: Int = 220): Bitmap? {
        if (payload.isBlank()) return null
        val key = "${payload}_$sizePx"
        qrCache[key]?.let { if (!it.isRecycled) return it }
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            bmp.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            qrCache[key] = bmp
            bmp
        }.getOrNull()
    }

    fun renderFrame(
        overlayBitmap: Bitmap,
        matteBitmap: Bitmap?,
        timelineMs: Long,
        clipLocalMs: Long,
        totalTimelineMs: Long,
        fps: Int,
        trackedObjects: List<TrackedObjectAttachment> = emptyList(),
        textOverlays: List<RichTextOverlay> = emptyList(),
        motionGraphics: List<MotionGraphicItem> = emptyList(),
        chapterMarkers: List<ChapterMarker> = emptyList(),
        showChapterBar: Boolean = false,
        pathOverlays: List<AnimatedPathOverlay> = emptyList(),
        stampWatermark: StampAndWatermarkConfig = StampAndWatermarkConfig(),
        subtitleCues: List<EditableSubtitleCue> = emptyList(),
        subtitleConfig: SubtitleConfig = SubtitleConfig()
    ): Stage6RenderedFrame {
        overlayBitmap.eraseColor(Color.TRANSPARENT)
        matteBitmap?.eraseColor(Color.TRANSPARENT)

        val canvas = Canvas(overlayBitmap)
        val w = overlayBitmap.width.toFloat()
        val h = overlayBitmap.height.toFloat()
        val scale = (h / 720f).coerceIn(0.45f, 3.0f)

        var drewOverlay = false
        var drewMatte = false

        // 1. Tracked Object Arrows & Labels
        trackedObjects.forEach { obj ->
            if (obj.mode != ObjectAttachMode.BLUR && obj.frames.isNotEmpty()) {
                val box = MlKitVisionEngine.interpolateBoxAt(obj.frames, clipLocalMs)
                if (box != null) {
                    drawTrackedObjectGraphic(canvas, w, h, scale, obj, box)
                    drewOverlay = true
                }
            }
        }

        // 2. Progressive Path & Freehand Drawing Overlays
        pathOverlays.forEach { pathItem ->
            if (timelineMs in pathItem.startMs..pathItem.endMs && pathItem.points.size >= 2) {
                drawAnimatedPath(canvas, w, h, scale, pathItem, timelineMs)
                drewOverlay = true
            }
        }

        // 3. Motion Templates (Intro, Outro, Lower Third, Follow Popup, Stat Counter, Quote, QR)
        motionGraphics.forEach { item ->
            if (timelineMs in item.startMs..item.endMs) {
                drawMotionGraphic(canvas, w, h, scale, item, timelineMs)
                drewOverlay = true
            }
        }

        // 4. Rich Arabic Texts & Video-Inside-Text Matte
        textOverlays.forEach { txt ->
            if (timelineMs in txt.startMs..txt.endMs && txt.text.isNotBlank()) {
                if (txt.isVideoInsideTextMatte && matteBitmap != null) {
                    val matteCanvas = Canvas(matteBitmap)
                    drawRichText(matteCanvas, w, h, scale, txt, timelineMs, asMatteMask = true)
                    drewMatte = true
                } else {
                    drawRichText(canvas, w, h, scale, txt, timelineMs, asMatteMask = false)
                    drewOverlay = true
                }
            }
        }

        // 5. In-Video Chapter Progress Bar
        if (showChapterBar && chapterMarkers.isNotEmpty() && totalTimelineMs > 0L) {
            drawChapterProgressBar(canvas, w, h, scale, chapterMarkers, timelineMs, totalTimelineMs)
            drewOverlay = true
        }

        // 6. Burned-in Subtitles + Karaoke Word Highlight
        if (subtitleConfig.burnInEnabled && subtitleCues.isNotEmpty()) {
            val activeCue = subtitleCues.firstOrNull { timelineMs in it.startMs..it.endMs }
            if (activeCue != null && activeCue.text.isNotBlank()) {
                drawKaraokeSubtitle(canvas, w, h, scale, activeCue, timelineMs, subtitleConfig)
                drewOverlay = true
            }
        }

        // 7. Burned-in Timecode / Date Stamp & Anti-Piracy Watermark
        if (stampWatermark.burnedTimecodeEnabled) {
            drawTimecodeStamp(canvas, w, h, scale, timelineMs, fps, stampWatermark.includeDateStamp)
            drewOverlay = true
        }
        if (stampWatermark.watermarkMode != WatermarkMotionMode.NONE && stampWatermark.watermarkText.isNotBlank()) {
            drawWatermark(canvas, w, h, scale, timelineMs, stampWatermark)
            drewOverlay = true
        }

        return Stage6RenderedFrame(hasOverlay = drewOverlay, hasTextMatte = drewMatte)
    }

    private fun drawTrackedObjectGraphic(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        obj: TrackedObjectAttachment,
        box: TrackedBoxFrame
    ) {
        val cx = ((box.left + box.right) * 0.5f) * w
        val topY = box.top * h
        val color = obj.colorArgb.toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 6f * scale
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            setShadowLayer(8f * scale, 0f, 2f * scale, Color.BLACK)
        }
        if (obj.mode == ObjectAttachMode.ARROW) {
            val tipY = (topY - 12f * scale).coerceAtLeast(36f * scale)
            val tailY = (tipY - 68f * scale).coerceAtLeast(12f * scale)
            canvas.drawLine(cx, tailY, cx, tipY, paint)
            canvas.drawLine(cx - 16f * scale, tipY - 18f * scale, cx, tipY, paint)
            canvas.drawLine(cx + 16f * scale, tipY - 18f * scale, cx, tipY, paint)
        }
        if (obj.overlayText.isNotBlank()) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                textSize = 24f * scale
                typeface = resolveTypeface(EditorFontChoice.CAIRO)
                textAlign = Paint.Align.CENTER
            }
            val tw = textPaint.measureText(obj.overlayText)
            val badgeY = (topY - if (obj.mode == ObjectAttachMode.ARROW) 92f * scale else 26f * scale)
                .coerceAtLeast(40f * scale)
            val bgRect = RectF(
                cx - tw * 0.5f - 18f * scale,
                badgeY - 28f * scale,
                cx + tw * 0.5f + 18f * scale,
                badgeY + 10f * scale
            )
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(210, 14, 18, 28)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 3f * scale
            }
            canvas.drawRoundRect(bgRect, 14f * scale, 14f * scale, bgPaint)
            canvas.drawRoundRect(bgRect, 14f * scale, 14f * scale, borderPaint)
            canvas.drawText(obj.overlayText, cx, badgeY, textPaint)
        }
    }

    private fun drawAnimatedPath(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        item: AnimatedPathOverlay,
        timelineMs: Long
    ) {
        val fullPath = Path()
        val pts = item.points
        fullPath.moveTo(pts.first().x * w, pts.first().y * h)
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val midX = ((prev.x + curr.x) * 0.5f) * w
            val midY = ((prev.y + curr.y) * 0.5f) * h
            fullPath.quadTo(prev.x * w, prev.y * h, midX, midY)
        }
        fullPath.lineTo(pts.last().x * w, pts.last().y * h)

        val span = (item.endMs - item.startMs).coerceAtLeast(300L)
        val revealSpan = min(span, 1_800L).toFloat()
        val progress = if (item.animateReveal) {
            ((timelineMs - item.startMs).toFloat() / revealSpan).coerceIn(0.02f, 1f)
        } else 1f

        val partialPath = Path()
        val pm = PathMeasure(fullPath, false)
        pm.getSegment(0f, pm.length * progress, partialPath, true)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = item.colorArgb.toInt()
            style = Paint.Style.STROKE
            strokeWidth = item.strokeWidthPx * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            setShadowLayer(10f * scale, 0f, 0f, item.colorArgb.toInt())
        }
        canvas.drawPath(partialPath, strokePaint)
    }

    private fun drawRichText(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        txt: RichTextOverlay,
        timelineMs: Long,
        asMatteMask: Boolean
    ) {
        val elapsed = (timelineMs - txt.startMs).coerceAtLeast(0L)
        val total = (txt.endMs - txt.startMs).coerceAtLeast(300L)
        val animFrac = (elapsed.toFloat() / min(total, 1_500L).toFloat()).coerceIn(0f, 1f)

        val displayStr = when (txt.animation) {
            TextAnimationStyle.TYPEWRITER -> {
                val len = ((txt.text.length * animFrac).toInt()).coerceIn(1, txt.text.length)
                val sub = txt.text.take(len)
                if (len < txt.text.length && (elapsed / 250L) % 2L == 0L) "$sub|" else sub
            }
            else -> txt.text
        }
        val alphaFactor = when (txt.animation) {
            TextAnimationStyle.FADE_IN, TextAnimationStyle.SLIDE_UP -> (elapsed / 550f).coerceIn(0f, 1f)
            else -> 1f
        }
        val slideOffsetY = if (txt.animation == TextAnimationStyle.SLIDE_UP) {
            val ease = 1f - (1f - (elapsed / 550f).coerceIn(0f, 1f)).let { it * it * it }
            (1f - ease) * 44f * scale
        } else 0f

        val typeface = resolveTypeface(txt.font)
        val textSizePx = txt.fontSizeSp * scale * 1.45f
        val cx = txt.posX * w
        val cy = txt.posY * h + slideOffsetY

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = if (asMatteMask) Typeface.create(typeface, Typeface.BOLD) else typeface
            this.textSize = if (asMatteMask) textSizePx * 1.35f else textSizePx
            textAlign = Paint.Align.CENTER
            color = if (asMatteMask) Color.WHITE else txt.colorArgb.toInt()
            alpha = (Color.alpha(color) * alphaFactor).toInt().coerceIn(0, 255)
            if (!asMatteMask && txt.glowEnabled) {
                setShadowLayer(18f * scale, 0f, 0f, txt.glowColorArgb.toInt())
            } else if (!asMatteMask && txt.shadowEnabled) {
                setShadowLayer(8f * scale, 2f * scale, 4f * scale, Color.argb(200, 0, 0, 0))
            }
        }

        val strokePaint = if (!asMatteMask && txt.strokeWidth > 0.2f) {
            Paint(fillPaint).apply {
                style = Paint.Style.STROKE
                strokeWidth = txt.strokeWidth * scale
                strokeJoin = Paint.Join.ROUND
                color = txt.strokeColorArgb.toInt()
                alpha = (255 * alphaFactor).toInt()
                clearShadowLayer()
            }
        } else null

        if (txt.animation == TextAnimationStyle.CURVED_ARC && !asMatteMask) {
            val arcRadius = w * 0.42f
            val arcPath = Path()
            val rect = RectF(cx - arcRadius, cy - arcRadius * 0.28f, cx + arcRadius, cy + arcRadius * 1.25f)
            arcPath.addArc(rect, 205f, 130f)
            strokePaint?.let { canvas.drawTextOnPath(displayStr, arcPath, 0f, 0f, it) }
            canvas.drawTextOnPath(displayStr, arcPath, 0f, 0f, fillPaint)
            return
        }

        val lines = displayStr.split('\n')
        val lineHeight = fillPaint.fontSpacing
        val startY = cy - ((lines.size - 1) * lineHeight * 0.5f)
        lines.forEachIndexed { idx, line ->
            val y = startY + idx * lineHeight
            strokePaint?.let { canvas.drawText(line, cx, y, it) }
            canvas.drawText(line, cx, y, fillPaint)
        }
    }

    private fun drawMotionGraphic(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        item: MotionGraphicItem,
        timelineMs: Long
    ) {
        val elapsed = (timelineMs - item.startMs).coerceAtLeast(0L)
        val total = (item.endMs - item.startMs).coerceAtLeast(400L)
        val inT = (elapsed / 500f).coerceIn(0f, 1f)
        val outT = ((item.endMs - timelineMs) / 400f).coerceIn(0f, 1f)
        val ease = (1f - (1f - inT) * (1f - inT)) * outT
        val accent = item.accentColorArgb.toInt()
        val cairo = resolveTypeface(EditorFontChoice.CAIRO)
        val mono = resolveTypeface(EditorFontChoice.JETBRAINS_MONO)

        when (item.type) {
            MotionTemplateType.INTRO_CINEMA -> {
                val barH = h * 0.14f * ease
                val barPaint = Paint().apply { color = Color.argb(230, 6, 9, 15) }
                canvas.drawRect(0f, 0f, w, barH, barPaint)
                canvas.drawRect(0f, h - barH, w, h, barPaint)

                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent
                    strokeWidth = 5f * scale
                }
                val halfLine = w * 0.28f * ease
                canvas.drawLine(w * 0.5f - halfLine, h * 0.54f, w * 0.5f + halfLine, h * 0.54f, linePaint)

                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo
                    color = Color.WHITE
                    alpha = (255 * ease).toInt()
                    textSize = 52f * scale
                    textAlign = Paint.Align.CENTER
                    setShadowLayer(12f * scale, 0f, 4f * scale, Color.BLACK)
                }
                canvas.drawText(item.primaryText, w * 0.5f, h * 0.49f, titlePaint)
                if (item.secondaryText.isNotBlank()) {
                    val subPaint = Paint(titlePaint).apply {
                        color = accent
                        textSize = 26f * scale
                    }
                    canvas.drawText(item.secondaryText, w * 0.5f, h * 0.61f, subPaint)
                }
            }

            MotionTemplateType.OUTRO_THANKS -> {
                val cardW = w * 0.70f
                val cardH = h * 0.28f
                val rect = RectF(
                    w * 0.5f - cardW * 0.5f,
                    h * 0.5f - cardH * 0.5f + (1f - ease) * 40f * scale,
                    w * 0.5f + cardW * 0.5f,
                    h * 0.5f + cardH * 0.5f + (1f - ease) * 40f * scale
                )
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 12, 16, 26) }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent
                    alpha = (255 * ease).toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 4f * scale
                }
                canvas.drawRoundRect(rect, 26f * scale, 26f * scale, bg)
                canvas.drawRoundRect(rect, 26f * scale, 26f * scale, border)

                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo
                    color = Color.WHITE
                    alpha = (255 * ease).toInt()
                    textSize = 40f * scale
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(item.primaryText, w * 0.5f, rect.centerY() - 10f * scale, tp)
                if (item.secondaryText.isNotBlank()) {
                    val sp = Paint(tp).apply { color = accent; textSize = 24f * scale }
                    canvas.drawText(item.secondaryText, w * 0.5f, rect.centerY() + 36f * scale, sp)
                }
            }

            MotionTemplateType.LOWER_THIRD_NAME -> {
                val slideX = (1f - ease) * w * 0.38f
                val boxW = w * 0.54f
                val boxH = 88f * scale
                val right = w * 0.94f + slideX
                val left = right - boxW
                val top = h * item.posY - boxH * 0.5f
                val rect = RectF(left, top, right, top + boxH)

                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((225 * ease).toInt(), 11, 16, 24) }
                canvas.drawRoundRect(rect, 18f * scale, 18f * scale, bg)
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = (255 * ease).toInt() }
                canvas.drawRoundRect(RectF(right - 10f * scale, top + 8f * scale, right, top + boxH - 8f * scale), 6f * scale, 6f * scale, bar)

                val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo
                    color = Color.WHITE
                    alpha = (255 * ease).toInt()
                    textSize = 28f * scale
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(item.primaryText, right - 26f * scale, top + 38f * scale, namePaint)
                if (item.secondaryText.isNotBlank()) {
                    val rolePaint = Paint(namePaint).apply { color = accent; textSize = 20f * scale }
                    canvas.drawText(item.secondaryText, right - 26f * scale, top + 68f * scale, rolePaint)
                }
            }

            MotionTemplateType.FOLLOW_SUBSCRIBE_POPUP -> {
                val pulse = 1f + 0.05f * kotlin.math.sin(elapsed / 120.0).toFloat()
                val pillW = w * 0.44f * pulse
                val pillH = 64f * scale
                val cx = w * item.posX
                val cy = h * item.posY + (1f - ease) * 35f * scale
                val rect = RectF(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((235 * ease).toInt(), 218, 41, 62) }
                canvas.drawRoundRect(rect, 32f * scale, 32f * scale, bg)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo
                    color = Color.WHITE
                    alpha = (255 * ease).toInt()
                    textSize = 25f * scale
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(item.primaryText, cx, cy + 9f * scale, tp)
            }

            MotionTemplateType.STAT_COUNTER_CARD -> {
                val targetNum = item.primaryText.filter { it.isDigit() }.toLongOrNull() ?: 1000L
                val countFrac = (elapsed.toFloat() / min(total, 1_800L).toFloat()).coerceIn(0f, 1f)
                val currentNum = (targetNum * (1f - (1f - countFrac) * (1f - countFrac))).toLong()
                val suffix = item.primaryText.filter { !it.isDigit() && it != ',' }
                val formatted = String.format(Locale.US, "%,d%s", currentNum, suffix)

                val cx = w * item.posX
                val cy = h * item.posY
                val cardW = w * 0.36f
                val cardH = 104f * scale
                val rect = RectF(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 12, 18, 28) }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent; style = Paint.Style.STROKE; strokeWidth = 3f * scale; alpha = (255 * ease).toInt()
                }
                canvas.drawRoundRect(rect, 20f * scale, 20f * scale, bg)
                canvas.drawRoundRect(rect, 20f * scale, 20f * scale, border)

                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = mono
                    color = accent
                    alpha = (255 * ease).toInt()
                    textSize = 36f * scale
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(formatted, cx, cy - 2f * scale, numPaint)
                if (item.secondaryText.isNotBlank()) {
                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 20f * scale; textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(item.secondaryText, cx, cy + 32f * scale, lblPaint)
                }
            }

            MotionTemplateType.ANIMATED_QUOTE_CARD -> {
                val cardW = w * 0.72f
                val cardH = 136f * scale
                val cx = w * 0.5f
                val cy = h * item.posY
                val rect = RectF(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((210 * ease).toInt(), 14, 18, 26) }
                canvas.drawRoundRect(rect, 22f * scale, 22f * scale, bg)
                val qPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 27f * scale; textAlign = Paint.Align.CENTER
                }
                canvas.drawText("« ${item.primaryText} »", cx, cy - 6f * scale, qPaint)
                if (item.secondaryText.isNotBlank()) {
                    val authPaint = Paint(qPaint).apply { color = accent; textSize = 20f * scale }
                    canvas.drawText(item.secondaryText, cx, cy + 36f * scale, authPaint)
                }
            }

            MotionTemplateType.DYNAMIC_QR_CODE -> {
                val qrSize = (156f * scale).toInt().coerceIn(84, 320)
                val qrBmp = getOrCreateQrBitmap(item.qrPayload.ifBlank { item.primaryText }, qrSize)
                if (qrBmp != null) {
                    val pad = 16f * scale
                    val totalH = qrSize + pad * 2f + 28f * scale
                    val totalW = qrSize + pad * 2f
                    val left = (w * item.posX - totalW * 0.5f).coerceIn(16f * scale, w - totalW - 16f * scale)
                    val top = (h * item.posY - totalH * 0.5f).coerceIn(16f * scale, h - totalH - 16f * scale)
                    val card = RectF(left, top, left + totalW, top + totalH)
                    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((245 * ease).toInt(), 255, 255, 255) }
                    canvas.drawRoundRect(card, 18f * scale, 18f * scale, bg)
                    val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = (255 * ease).toInt() }
                    canvas.drawBitmap(qrBmp, left + pad, top + pad, bmpPaint)
                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = cairo
                        color = Color.BLACK
                        alpha = (255 * ease).toInt()
                        textSize = 18f * scale
                        textAlign = Paint.Align.CENTER
                    }
                    canvas.drawText(item.primaryText.ifBlank { "امسح الرمز" }, left + totalW * 0.5f, top + qrSize + pad + 20f * scale, lblPaint)
                }
            }
        }
    }

    private fun drawChapterProgressBar(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        chapters: List<ChapterMarker>,
        timelineMs: Long,
        totalTimelineMs: Long
    ) {
        val sorted = chapters.sortedBy { it.startMs }
        val barH = 10f * scale
        val barY = h - 18f * scale
        val marginX = 24f * scale
        val barW = (w - marginX * 2f).coerceAtLeast(100f)
        val gap = 4f * scale

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 255, 255, 255) }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 229, 163) }

        var activeTitle = sorted.first().title
        for (i in sorted.indices) {
            val start = sorted[i].startMs.coerceIn(0L, totalTimelineMs)
            val end = if (i < sorted.lastIndex) sorted[i + 1].startMs.coerceIn(start, totalTimelineMs) else totalTimelineMs
            if (timelineMs >= start) activeTitle = sorted[i].title

            val x1 = marginX + (start.toFloat() / totalTimelineMs.toFloat()) * barW
            val x2 = (marginX + (end.toFloat() / totalTimelineMs.toFloat()) * barW - gap).coerceAtLeast(x1 + 4f)
            canvas.drawRoundRect(RectF(x1, barY, x2, barY + barH), 5f * scale, 5f * scale, trackPaint)

            val segProg = when {
                timelineMs >= end -> 1f
                timelineMs <= start || end <= start -> 0f
                else -> (timelineMs - start).toFloat() / (end - start).toFloat()
            }
            if (segProg > 0f) {
                canvas.drawRoundRect(
                    RectF(x1, barY, x1 + (x2 - x1) * segProg, barY + barH),
                    5f * scale,
                    5f * scale,
                    fillPaint
                )
            }
        }

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolveTypeface(EditorFontChoice.CAIRO)
            color = Color.WHITE
            textSize = 20f * scale
            textAlign = Paint.Align.RIGHT
            setShadowLayer(6f * scale, 0f, 2f * scale, Color.BLACK)
        }
        canvas.drawText(activeTitle, w - marginX, barY - 10f * scale, labelPaint)
    }

    private fun drawKaraokeSubtitle(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        cue: EditableSubtitleCue,
        timelineMs: Long,
        config: SubtitleConfig
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolveTypeface(config.font)
            textSize = config.fontSizeSp * scale * 1.25f
            color = config.textColorArgb.toInt()
            setShadowLayer(6f * scale, 0f, 2f * scale, Color.BLACK)
        }

        val spanText: CharSequence = if (config.karaokeEnabled) {
            val words = cue.text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            val activeIdx = Stage6SubtitleEngine.activeWordIndexForKaraoke(cue, timelineMs)
            val joined = words.joinToString(" ")
            val spannable = SpannableString(joined)
            var offset = 0
            words.forEachIndexed { idx, word ->
                val end = offset + word.length
                if (idx == activeIdx) {
                    spannable.setSpan(
                        ForegroundColorSpan(config.highlightColorArgb.toInt()),
                        offset,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                offset = end + 1
            }
            spannable
        } else {
            cue.text
        }

        val maxW = (w * 0.84f).toInt().coerceAtLeast(120)
        val layout = StaticLayout.Builder.obtain(spanText, 0, spanText.length, textPaint, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f * scale, 1.0f)
            .build()

        val boxW = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxW.toFloat()
        val padX = 24f * scale
        val padY = 12f * scale
        val bottomY = h - 54f * scale
        val topY = (bottomY - layout.height).coerceAtLeast(24f * scale)
        val bgRect = RectF(
            w * 0.5f - boxW * 0.5f - padX,
            topY - padY,
            w * 0.5f + boxW * 0.5f + padX,
            topY + layout.height + padY
        )
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(175, 8, 12, 18) }
        canvas.drawRoundRect(bgRect, 14f * scale, 14f * scale, bgPaint)

        canvas.save()
        canvas.translate((w - maxW) * 0.5f, topY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawTimecodeStamp(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        timelineMs: Long,
        fps: Int,
        includeDate: Boolean
    ) {
        val safeFps = fps.coerceIn(24, 60)
        val totalSec = timelineMs / 1000L
        val frames = ((timelineMs % 1000L) * safeFps / 1000L).toInt()
        val hh = totalSec / 3600L
        val mm = (totalSec % 3600L) / 60L
        val ss = totalSec % 60L
        val tc = String.format(Locale.US, "%02d:%02d:%02d:%02d", hh, mm, ss, frames)
        val stamp = if (includeDate) {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            "$dateStr  $tc"
        } else tc

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolveTypeface(EditorFontChoice.JETBRAINS_MONO)
            color = Color.argb(235, 240, 248, 255)
            textSize = 20f * scale
        }
        val tw = tp.measureText(stamp)
        val x = 22f * scale
        val y = 42f * scale
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 0, 0) }
        canvas.drawRoundRect(RectF(x - 10f * scale, y - 24f * scale, x + tw + 10f * scale, y + 8f * scale), 8f * scale, 8f * scale, bg)
        canvas.drawText(stamp, x, y, tp)
    }

    private fun drawWatermark(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        timelineMs: Long,
        cfg: StampAndWatermarkConfig
    ) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = resolveTypeface(EditorFontChoice.CAIRO)
            color = Color.WHITE
            alpha = (255 * cfg.watermarkOpacity.coerceIn(0.1f, 0.95f)).toInt()
            textSize = 24f * scale
            setShadowLayer(4f * scale, 1f * scale, 2f * scale, Color.argb(160, 0, 0, 0))
        }
        val tw = tp.measureText(cfg.watermarkText)
        val pad = 28f * scale
        val minX = pad
        val maxX = (w - tw - pad).coerceAtLeast(minX + 1f)
        val minY = pad + 26f * scale
        val maxY = (h - pad - 20f * scale).coerceAtLeast(minY + 1f)

        val (x, y) = if (cfg.watermarkMode == WatermarkMotionMode.BOUNCING_ANTI_PIRACY) {
            // Smooth triangle wave bounce across frame
            val sec = timelineMs / 1000f
            val tx = abs(((sec * 0.17f) % 2f) - 1f)
            val ty = abs(((sec * 0.13f + 0.35f) % 2f) - 1f)
            (minX + (maxX - minX) * tx) to (minY + (maxY - minY) * ty)
        } else {
            when (cfg.watermarkCornerIndex.coerceIn(0, 3)) {
                0 -> minX to minY
                1 -> maxX to minY
                2 -> minX to maxY
                else -> maxX to maxY
            }
        }
        canvas.drawText(cfg.watermarkText, x, y, tp)
    }
}
