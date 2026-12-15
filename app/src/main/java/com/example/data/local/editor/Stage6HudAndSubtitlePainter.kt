package com.example.data.local.editor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import com.example.data.model.ChapterMarker
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorFontChoice
import com.example.data.model.StampAndWatermarkConfig
import com.example.data.model.SubtitleConfig
import com.example.data.model.WatermarkMotionMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal object Stage6HudAndSubtitlePainter {

    fun drawChapterProgressBar(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        chapters: List<ChapterMarker>,
        timelineMs: Long,
        totalTimelineMs: Long,
        resolveTypeface: (EditorFontChoice) -> Typeface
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

    fun drawKaraokeSubtitle(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        cue: EditableSubtitleCue,
        timelineMs: Long,
        config: SubtitleConfig,
        resolveTypeface: (EditorFontChoice) -> Typeface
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

    fun drawTimecodeStamp(
        canvas: Canvas,
        scale: Float,
        timelineMs: Long,
        fps: Int,
        includeDate: Boolean,
        resolveTypeface: (EditorFontChoice) -> Typeface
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

    fun drawWatermark(
        canvas: Canvas,
        w: Float,
        h: Float,
        scale: Float,
        timelineMs: Long,
        cfg: StampAndWatermarkConfig,
        resolveTypeface: (EditorFontChoice) -> Typeface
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
