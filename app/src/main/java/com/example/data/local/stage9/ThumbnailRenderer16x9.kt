package com.example.data.local.stage9

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.ThumbnailDesignSpec
import com.example.data.model.ThumbnailLayoutMode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

internal class ThumbnailRenderer16x9(private val context: Context) {

    fun renderThumbnail16x9(
        spec: ThumbnailDesignSpec,
        primaryBitmap: Bitmap?,
        secondaryBitmap: Bitmap? = null
    ): Bitmap {
        val w = 1280
        val h = 720
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                spec.bgGradientTopInt, spec.bgGradientBottomInt, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        when (spec.layoutMode) {
            ThumbnailLayoutMode.STANDARD -> {
                if (primaryBitmap != null) {
                    drawCenterCrop(canvas, primaryBitmap, RectF(0f, 0f, w.toFloat(), h.toFloat()))
                    val scrim = Paint().apply {
                        shader = LinearGradient(
                            0f, 0f, w.toFloat(), 0f,
                            0x44000000, 0xD8070B12.toInt(), Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), scrim)
                }
            }
            ThumbnailLayoutMode.SPLIT_SCREEN -> {
                val leftBmp = primaryBitmap
                val rightBmp = secondaryBitmap ?: primaryBitmap
                if (leftBmp != null) {
                    canvas.save()
                    if (spec.splitDiagonal) {
                        val path = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w * 0.56f, 0f)
                            lineTo(w * 0.44f, h.toFloat())
                            lineTo(0f, h.toFloat())
                            close()
                        }
                        canvas.clipPath(path)
                    } else {
                        canvas.clipRect(0f, 0f, w * 0.5f, h.toFloat())
                    }
                    drawCenterCrop(canvas, leftBmp, RectF(0f, 0f, w * 0.6f, h.toFloat()))
                    canvas.restore()
                }
                if (rightBmp != null) {
                    canvas.save()
                    if (spec.splitDiagonal) {
                        val path = Path().apply {
                            moveTo(w * 0.56f, 0f)
                            lineTo(w.toFloat(), 0f)
                            lineTo(w.toFloat(), h.toFloat())
                            lineTo(w * 0.44f, h.toFloat())
                            close()
                        }
                        canvas.clipPath(path)
                    } else {
                        canvas.clipRect(w * 0.5f, 0f, w.toFloat(), h.toFloat())
                    }
                    drawCenterCrop(canvas, rightBmp, RectF(w * 0.4f, 0f, w.toFloat(), h.toFloat()))
                    canvas.restore()
                }
                val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = spec.accentColorInt
                    strokeWidth = 10f
                }
                if (spec.splitDiagonal) {
                    canvas.drawLine(w * 0.56f, 0f, w * 0.44f, h.toFloat(), divPaint)
                } else {
                    canvas.drawLine(w * 0.5f, 0f, w * 0.5f, h.toFloat(), divPaint)
                }
                val darkGrad = Paint().apply {
                    shader = LinearGradient(0f, h * 0.45f, 0f, h.toFloat(), Color.TRANSPARENT, 0xCC060910.toInt(), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, h * 0.45f, w.toFloat(), h.toFloat(), darkGrad)
            }
            ThumbnailLayoutMode.PHONE_MOCKUP -> {
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (spec.accentColorInt and 0x00FFFFFF) or 0x44000000
                }
                canvas.drawCircle(w * 0.25f, h * 0.52f, 270f, glow)
                val phoneOuter = RectF(130f, 55f, 455f, 665f)
                val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = spec.accentColorInt
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                }
                canvas.drawRoundRect(phoneOuter, 44f, 44f, bezelPaint)
                canvas.drawRoundRect(phoneOuter, 44f, 44f, borderPaint)

                val screenRect = RectF(phoneOuter.left + 16f, phoneOuter.top + 18f, phoneOuter.right - 16f, phoneOuter.bottom - 18f)
                canvas.save()
                val clipPath = Path().apply { addRoundRect(screenRect, 30f, 30f, Path.Direction.CW) }
                canvas.clipPath(clipPath)
                if (primaryBitmap != null) {
                    drawCenterCrop(canvas, primaryBitmap, screenRect)
                } else {
                    canvas.drawColor(0xFF1E293B.toInt())
                }
                canvas.restore()

                canvas.drawRoundRect(RectF(phoneOuter.centerX() - 38f, phoneOuter.top + 26f, phoneOuter.centerX() + 38f, phoneOuter.top + 40f), 7f, 7f, bezelPaint)
            }
        }

        val frameStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.accentColorInt
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        canvas.drawRect(5f, 5f, w - 5f, h - 5f, frameStroke)

        val fontRes = if (spec.useCairoFont) R.font.cairo else R.font.tajawal
        val typeface = runCatching { ResourcesCompat.getFont(context, fontRes) }.getOrNull() ?: Typeface.DEFAULT_BOLD

        if (spec.badgeText.isNotBlank()) {
            val badgeRect = RectF(w - 340f, 44f, w - 48f, 114f)
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.accentColorInt }
            canvas.drawRoundRect(badgeRect, 20f, 20f, badgePaint)
            val bTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF0A0F1A.toInt()
                textSize = 30f
                textAlign = Paint.Align.CENTER
                this.typeface = typeface
            }
            canvas.drawText(spec.badgeText, badgeRect.centerX(), badgeRect.centerY() + 10f, bTxt)
        }

        val textWidth = if (spec.layoutMode == ThumbnailLayoutMode.PHONE_MOCKUP) 680 else 760
        val textLeft = if (spec.layoutMode == ThumbnailLayoutMode.PHONE_MOCKUP) 530f else (w - textWidth - 52f)
        val headlineTop = if (spec.layoutMode == ThumbnailLayoutMode.SPLIT_SCREEN) 435f else 175f

        val strokeTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF05080F.toInt()
            textSize = 68f
            this.typeface = typeface
            style = Paint.Style.STROKE
            strokeWidth = 12f
        }
        val fillTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.textColorInt
            textSize = 68f
            this.typeface = typeface
            setShadowLayer(12f, 0f, 6f, 0xCC000000.toInt())
        }
        val headline = spec.headlineAr.ifBlank { "فيديوهاتك" }
        val strokeLayout = StaticLayout.Builder.obtain(headline, 0, headline.length, strokeTp, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()
        val fillLayout = StaticLayout.Builder.obtain(headline, 0, headline.length, fillTp, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()

        canvas.save()
        canvas.translate(textLeft, headlineTop)
        strokeLayout.draw(canvas)
        fillLayout.draw(canvas)
        canvas.restore()

        if (spec.subheadAr.isNotBlank()) {
            val subTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = spec.accentColorInt
                textSize = 34f
                this.typeface = typeface
                setShadowLayer(8f, 0f, 3f, 0xDD000000.toInt())
            }
            val subLayout = StaticLayout.Builder.obtain(spec.subheadAr, 0, spec.subheadAr.length, subTp, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(2)
                .build()
            canvas.save()
            canvas.translate(textLeft, headlineTop + fillLayout.height + 20f)
            subLayout.draw(canvas)
            canvas.restore()
        }

        if (spec.qrPayload.isNotBlank()) {
            generateQrBitmap(spec.qrPayload, 148)?.let { qr ->
                val qrRect = RectF(40f, h - 196f, 200f, h - 36f)
                canvas.drawRoundRect(qrRect, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
                canvas.drawBitmap(qr, null, RectF(46f, h - 190f, 194f, h - 42f), null)
                qr.recycle()
            }
        }

        return out
    }

    private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val scale = maxOf(dst.width() / bmp.width.coerceAtLeast(1), dst.height() / bmp.height.coerceAtLeast(1))
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val l = dst.centerX() - dw * 0.5f
        val t = dst.centerY() - dh * 0.5f
        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
        return runCatching {
            val matrix = QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                sizePx,
                sizePx,
                mapOf(EncodeHintType.MARGIN to 1)
            )
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            for (y in 0 until sizePx) {
                for (x in 0 until sizePx) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        }.getOrNull()
    }
}
