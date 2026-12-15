package com.example.data.local.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.ChapterMarker
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorFontChoice
import com.example.data.model.MotionGraphicItem
import com.example.data.model.ObjectAttachMode
import com.example.data.model.RichTextOverlay
import com.example.data.model.Stage6RenderedFrame
import com.example.data.model.StampAndWatermarkConfig
import com.example.data.model.SubtitleConfig
import com.example.data.model.TrackedObjectAttachment
import com.example.data.model.WatermarkMotionMode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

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

        trackedObjects.forEach { obj ->
            if (obj.mode != ObjectAttachMode.BLUR && obj.frames.isNotEmpty()) {
                val box = MlKitVisionEngine.interpolateBoxAt(obj.frames, clipLocalMs)
                if (box != null) {
                    Stage6GraphicsAndTextPainter.drawTrackedObjectGraphic(canvas, w, h, scale, obj, box, ::resolveTypeface)
                    drewOverlay = true
                }
            }
        }

        pathOverlays.forEach { pathItem ->
            if (timelineMs in pathItem.startMs..pathItem.endMs && pathItem.points.size >= 2) {
                Stage6GraphicsAndTextPainter.drawAnimatedPath(canvas, w, h, scale, pathItem, timelineMs)
                drewOverlay = true
            }
        }

        motionGraphics.forEach { item ->
            if (timelineMs in item.startMs..item.endMs) {
                Stage6GraphicsAndTextPainter.drawMotionGraphic(canvas, w, h, scale, item, timelineMs, ::resolveTypeface, ::getOrCreateQrBitmap)
                drewOverlay = true
            }
        }

        textOverlays.forEach { txt ->
            if (timelineMs in txt.startMs..txt.endMs && txt.text.isNotBlank()) {
                if (txt.isVideoInsideTextMatte && matteBitmap != null) {
                    val matteCanvas = Canvas(matteBitmap)
                    Stage6GraphicsAndTextPainter.drawRichText(matteCanvas, w, h, scale, txt, timelineMs, asMatteMask = true, ::resolveTypeface)
                    drewMatte = true
                } else {
                    Stage6GraphicsAndTextPainter.drawRichText(canvas, w, h, scale, txt, timelineMs, asMatteMask = false, ::resolveTypeface)
                    drewOverlay = true
                }
            }
        }

        if (showChapterBar && chapterMarkers.isNotEmpty() && totalTimelineMs > 0L) {
            Stage6HudAndSubtitlePainter.drawChapterProgressBar(canvas, w, h, scale, chapterMarkers, timelineMs, totalTimelineMs, ::resolveTypeface)
            drewOverlay = true
        }

        if (subtitleConfig.burnInEnabled && subtitleCues.isNotEmpty()) {
            val activeCue = subtitleCues.firstOrNull { timelineMs in it.startMs..it.endMs }
            if (activeCue != null && activeCue.text.isNotBlank()) {
                Stage6HudAndSubtitlePainter.drawKaraokeSubtitle(canvas, w, h, scale, activeCue, timelineMs, subtitleConfig, ::resolveTypeface)
                drewOverlay = true
            }
        }

        if (stampWatermark.burnedTimecodeEnabled) {
            Stage6HudAndSubtitlePainter.drawTimecodeStamp(canvas, scale, timelineMs, fps, stampWatermark.includeDateStamp, ::resolveTypeface)
            drewOverlay = true
        }
        if (stampWatermark.watermarkMode != WatermarkMotionMode.NONE && stampWatermark.watermarkText.isNotBlank()) {
            Stage6HudAndSubtitlePainter.drawWatermark(canvas, w, h, scale, timelineMs, stampWatermark, ::resolveTypeface)
            drewOverlay = true
        }

        return Stage6RenderedFrame(hasOverlay = drewOverlay, hasTextMatte = drewMatte)
    }
}
