package com.example.data.local.stage10

import android.graphics.Bitmap
import com.example.data.model.SelfieSegMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure pixel compositor for Selfie Segmentation:
 * Applies soft feathered alpha mask across BLUR_BACKGROUND, CUSTOM_BACKGROUND, or TRANSPARENT_CUTOUT.
 */
internal fun applySelfieMaskComposite(
    foreground: Bitmap,
    maskConfidences: FloatArray,
    maskWidth: Int,
    maskHeight: Int,
    mode: SelfieSegMode,
    customBackground: Bitmap? = null,
    blurRadius: Int = 12
): Bitmap {
    val w = foreground.width
    val h = foreground.height
    if (w <= 0 || h <= 0 || maskWidth <= 0 || maskHeight <= 0 || maskConfidences.size < maskWidth * maskHeight) {
        return foreground.copy(Bitmap.Config.ARGB_8888, false)
    }

    val fgPixels = IntArray(w * h)
    foreground.getPixels(fgPixels, 0, w, 0, 0, w, h)

    val bgPixels: IntArray? = when (mode) {
        SelfieSegMode.TRANSPARENT_CUTOUT -> null
        SelfieSegMode.BLUR_BACKGROUND -> boxBlurPixels(fgPixels, w, h, blurRadius.coerceIn(3, 24))
        SelfieSegMode.CUSTOM_BACKGROUND -> {
            val bgBmp = customBackground
            if (bgBmp != null) {
                val fitted = centerCropBitmap(bgBmp, w, h)
                IntArray(w * h).also { arr ->
                    fitted.getPixels(arr, 0, w, 0, 0, w, h)
                    if (fitted !== bgBmp && !fitted.isRecycled) fitted.recycle()
                }
            } else {
                boxBlurPixels(fgPixels, w, h, 14)
            }
        }
    }

    val outPixels = IntArray(w * h)
    for (y in 0 until h) {
        val my = ((y.toFloat() / h) * maskHeight).toInt().coerceIn(0, maskHeight - 1)
        val rowOff = y * w
        val maskRow = my * maskWidth
        for (x in 0 until w) {
            val mx = ((x.toFloat() / w) * maskWidth).toInt().coerceIn(0, maskWidth - 1)
            val conf = maskConfidences[maskRow + mx]
            val alpha = ((conf - 0.35f) / 0.33f).coerceIn(0f, 1f)
            val idx = rowOff + x
            val fg = fgPixels[idx]
            val fr = (fg shr 16) and 0xFF
            val fgG = (fg shr 8) and 0xFF
            val fb = fg and 0xFF

            if (mode == SelfieSegMode.TRANSPARENT_CUTOUT || bgPixels == null) {
                val aOut = (alpha * 255f).roundToInt().coerceIn(0, 255)
                outPixels[idx] = (aOut shl 24) or (fr shl 16) or (fgG shl 8) or fb
            } else {
                val bg = bgPixels[idx]
                val br = (bg shr 16) and 0xFF
                val bgG = (bg shr 8) and 0xFF
                val bb = bg and 0xFF
                val inv = 1f - alpha
                val r = (fr * alpha + br * inv).roundToInt().coerceIn(0, 255)
                val g = (fgG * alpha + bgG * inv).roundToInt().coerceIn(0, 255)
                val b = (fb * alpha + bb * inv).roundToInt().coerceIn(0, 255)
                outPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
}

private fun boxBlurPixels(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
    val horiz = IntArray(src.size)
    val vert = IntArray(src.size)
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val off = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (kx in -radius..radius) {
            val cx = kx.coerceIn(0, w - 1)
            val p = src[off + cx]
            rSum += (p shr 16) and 0xFF
            gSum += (p shr 8) and 0xFF
            bSum += p and 0xFF
        }
        for (x in 0 until w) {
            horiz[off + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val outX = (x - radius).coerceIn(0, w - 1)
            val inX = (x + radius + 1).coerceIn(0, w - 1)
            val pOut = src[off + outX]
            val pIn = src[off + inX]
            rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
            gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
            bSum += (pIn and 0xFF) - (pOut and 0xFF)
        }
    }
    for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (ky in -radius..radius) {
            val cy = ky.coerceIn(0, h - 1)
            val p = horiz[cy * w + x]
            rSum += (p shr 16) and 0xFF
            gSum += (p shr 8) and 0xFF
            bSum += p and 0xFF
        }
        for (y in 0 until h) {
            vert[y * w + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val outY = (y - radius).coerceIn(0, h - 1)
            val inY = (y + radius + 1).coerceIn(0, h - 1)
            val pOut = horiz[outY * w + x]
            val pIn = horiz[inY * w + x]
            rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
            gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
            bSum += (pIn and 0xFF) - (pOut and 0xFF)
        }
    }
    return vert
}

private fun centerCropBitmap(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
    if (src.width == dstW && src.height == dstH) return src
    val srcPixels = IntArray(src.width * src.height)
    src.getPixels(srcPixels, 0, src.width, 0, 0, src.width, src.height)
    val scale = max(dstW.toFloat() / src.width, dstH.toFloat() / src.height)
    val scaledW = src.width * scale
    val scaledH = src.height * scale
    val offX = (scaledW - dstW) * 0.5f
    val offY = (scaledH - dstH) * 0.5f
    val outPixels = IntArray(dstW * dstH)
    for (y in 0 until dstH) {
        val sy = (((y + offY) / scale).toInt()).coerceIn(0, src.height - 1)
        val outRow = y * dstW
        val srcRow = sy * src.width
        for (x in 0 until dstW) {
            val sx = (((x + offX) / scale).toInt()).coerceIn(0, src.width - 1)
            outPixels[outRow + x] = srcPixels[srcRow + sx]
        }
    }
    return Bitmap.createBitmap(outPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
}
