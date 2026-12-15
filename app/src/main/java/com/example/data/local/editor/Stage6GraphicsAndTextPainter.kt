package com.example.data.local.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.EditorFontChoice
import com.example.data.model.MotionGraphicItem
import com.example.data.model.MotionTemplateType
import com.example.data.model.ObjectAttachMode
import com.example.data.model.RichTextOverlay
import com.example.data.model.TextAnimationStyle
import com.example.data.model.TrackedBoxFrame
import com.example.data.model.TrackedObjectAttachment
import java.util.Locale
import kotlin.math.min

internal object Stage6GraphicsAndTextPainter {

    fun drawTrackedObjectGraphic(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        obj: TrackedObjectAttachment,
        box: TrackedBoxFrame,
        resolveTypeface: (EditorFontChoice) -> Typeface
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

    fun drawAnimatedPath(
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

    fun drawRichText(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        txt: RichTextOverlay,
        timelineMs: Long,
        asMatteMask: Boolean,
        resolveTypeface: (EditorFontChoice) -> Typeface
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

    fun drawMotionGraphic(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        item: MotionGraphicItem,
        timelineMs: Long,
        resolveTypeface: (EditorFontChoice) -> Typeface,
        getOrCreateQrBitmap: (String, Int) -> Bitmap?
    ) = Stage6MotionGraphicPainter.drawMotionGraphic(canvas, w, h, scale, item, timelineMs, resolveTypeface, getOrCreateQrBitmap)
}
