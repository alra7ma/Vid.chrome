package com.example.data.local.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.data.model.EditorFontChoice
import com.example.data.model.MotionGraphicItem
import com.example.data.model.MotionTemplateType
import java.util.Locale
import kotlin.math.min

internal object Stage6MotionGraphicPainter {

    fun drawMotionGraphic(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        item: MotionGraphicItem,
        timelineMs: Long,
        resolveTypeface: (EditorFontChoice) -> Typeface,
        getOrCreateQrBitmap: (String, Int) -> Bitmap?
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

                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeWidth = 5f * scale }
                val halfLine = w * 0.28f * ease
                canvas.drawLine(w * 0.5f - halfLine, h * 0.54f, w * 0.5f + halfLine, h * 0.54f, linePaint)

                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt()
                    textSize = 52f * scale; textAlign = Paint.Align.CENTER
                    setShadowLayer(12f * scale, 0f, 4f * scale, Color.BLACK)
                }
                canvas.drawText(item.primaryText, w * 0.5f, h * 0.49f, titlePaint)
                if (item.secondaryText.isNotBlank()) {
                    val subPaint = Paint(titlePaint).apply { color = accent; textSize = 26f * scale }
                    canvas.drawText(item.secondaryText, w * 0.5f, h * 0.61f, subPaint)
                }
            }

            MotionTemplateType.OUTRO_THANKS -> {
                val cardW = w * 0.70f; val cardH = h * 0.28f
                val rect = RectF(w * 0.5f - cardW * 0.5f, h * 0.5f - cardH * 0.5f + (1f - ease) * 40f * scale, w * 0.5f + cardW * 0.5f, h * 0.5f + cardH * 0.5f + (1f - ease) * 40f * scale)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 12, 16, 26) }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = (255 * ease).toInt(); style = Paint.Style.STROKE; strokeWidth = 4f * scale }
                canvas.drawRoundRect(rect, 26f * scale, 26f * scale, bg)
                canvas.drawRoundRect(rect, 26f * scale, 26f * scale, border)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 40f * scale; textAlign = Paint.Align.CENTER }
                canvas.drawText(item.primaryText, w * 0.5f, rect.centerY() - 10f * scale, tp)
                if (item.secondaryText.isNotBlank()) {
                    val sp = Paint(tp).apply { color = accent; textSize = 24f * scale }
                    canvas.drawText(item.secondaryText, w * 0.5f, rect.centerY() + 36f * scale, sp)
                }
            }

            MotionTemplateType.LOWER_THIRD_NAME -> {
                val slideX = (1f - ease) * w * 0.38f
                val boxW = w * 0.54f; val boxH = 88f * scale
                val right = w * 0.94f + slideX; val left = right - boxW
                val top = h * item.posY - boxH * 0.5f
                val rect = RectF(left, top, right, top + boxH)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((225 * ease).toInt(), 11, 16, 24) }
                canvas.drawRoundRect(rect, 18f * scale, 18f * scale, bg)
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = (255 * ease).toInt() }
                canvas.drawRoundRect(RectF(right - 10f * scale, top + 8f * scale, right, top + boxH - 8f * scale), 6f * scale, 6f * scale, bar)
                val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 28f * scale; textAlign = Paint.Align.RIGHT }
                canvas.drawText(item.primaryText, right - 26f * scale, top + 38f * scale, namePaint)
                if (item.secondaryText.isNotBlank()) {
                    val rolePaint = Paint(namePaint).apply { color = accent; textSize = 20f * scale }
                    canvas.drawText(item.secondaryText, right - 26f * scale, top + 68f * scale, rolePaint)
                }
            }

            MotionTemplateType.FOLLOW_SUBSCRIBE_POPUP -> {
                val pulse = 1f + 0.05f * kotlin.math.sin(elapsed / 120.0).toFloat()
                val pillW = w * 0.44f * pulse; val pillH = 64f * scale
                val cx = w * item.posX; val cy = h * item.posY + (1f - ease) * 35f * scale
                val rect = RectF(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((235 * ease).toInt(), 218, 41, 62) }
                canvas.drawRoundRect(rect, 32f * scale, 32f * scale, bg)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 25f * scale; textAlign = Paint.Align.CENTER }
                canvas.drawText(item.primaryText, cx, cy + 9f * scale, tp)
            }

            MotionTemplateType.STAT_COUNTER_CARD -> {
                val targetNum = item.primaryText.filter { it.isDigit() }.toLongOrNull() ?: 1000L
                val countFrac = (elapsed.toFloat() / min(total, 1_800L).toFloat()).coerceIn(0f, 1f)
                val currentNum = (targetNum * (1f - (1f - countFrac) * (1f - countFrac))).toLong()
                val suffix = item.primaryText.filter { !it.isDigit() && it != ',' }
                val formatted = String.format(Locale.US, "%,d%s", currentNum, suffix)
                val cx = w * item.posX; val cy = h * item.posY
                val cardW = w * 0.36f; val cardH = 104f * scale
                val rect = RectF(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((220 * ease).toInt(), 12, 18, 28) }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; style = Paint.Style.STROKE; strokeWidth = 3f * scale; alpha = (255 * ease).toInt() }
                canvas.drawRoundRect(rect, 20f * scale, 20f * scale, bg)
                canvas.drawRoundRect(rect, 20f * scale, 20f * scale, border)
                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono; color = accent; alpha = (255 * ease).toInt(); textSize = 36f * scale; textAlign = Paint.Align.CENTER }
                canvas.drawText(formatted, cx, cy - 2f * scale, numPaint)
                if (item.secondaryText.isNotBlank()) {
                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 20f * scale; textAlign = Paint.Align.CENTER }
                    canvas.drawText(item.secondaryText, cx, cy + 32f * scale, lblPaint)
                }
            }

            MotionTemplateType.ANIMATED_QUOTE_CARD -> {
                val cardW = w * 0.72f; val cardH = 136f * scale
                val cx = w * 0.5f; val cy = h * item.posY
                val rect = RectF(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f)
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((210 * ease).toInt(), 14, 18, 26) }
                canvas.drawRoundRect(rect, 22f * scale, 22f * scale, bg)
                val qPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.WHITE; alpha = (255 * ease).toInt(); textSize = 27f * scale; textAlign = Paint.Align.CENTER }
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
                    val pad = 16f * scale; val totalH = qrSize + pad * 2f + 28f * scale; val totalW = qrSize + pad * 2f
                    val left = (w * item.posX - totalW * 0.5f).coerceIn(16f * scale, w - totalW - 16f * scale)
                    val top = (h * item.posY - totalH * 0.5f).coerceIn(16f * scale, h - totalH - 16f * scale)
                    val card = RectF(left, top, left + totalW, top + totalH)
                    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((245 * ease).toInt(), 255, 255, 255) }
                    canvas.drawRoundRect(card, 18f * scale, 18f * scale, bg)
                    canvas.drawBitmap(qrBmp, left + pad, top + pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = (255 * ease).toInt() })
                    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = cairo; color = Color.BLACK; alpha = (255 * ease).toInt(); textSize = 18f * scale; textAlign = Paint.Align.CENTER }
                    canvas.drawText(item.primaryText.ifBlank { "امسح الرمز" }, left + totalW * 0.5f, top + qrSize + pad + 20f * scale, lblPaint)
                }
            }
        }
    }
}
