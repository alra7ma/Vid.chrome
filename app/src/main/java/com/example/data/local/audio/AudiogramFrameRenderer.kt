package com.example.data.local.audio

import android.content.ContentValues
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
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.AudiogramVisualStyle
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal object AudiogramFrameRenderer {

    fun drawFrame(
        canvas: Canvas,
        w: Float,
        h: Float,
        title: String,
        subtitle: String,
        style: AudiogramVisualStyle,
        accentColor: Int,
        bands: FloatArray,
        timeMs: Long,
        totalMs: Long,
        coverBitmap: Bitmap?,
        cairoTypeface: Typeface?,
        monoTypeface: Typeface?
    ) {
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(0xFF0A0E17.toInt(), 0xFF131B2E.toInt(), 0xFF090D14.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val bassEnergy = ((bands[1] + bands[2] + bands[3]) / 3f).coerceIn(0f, 1f)
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = (35 + bassEnergy * 55).toInt()
        }
        canvas.drawCircle(w * 0.5f, h * 0.44f, w * (0.24f + bassEnergy * 0.08f), haloPaint)

        when (style) {
            AudiogramVisualStyle.BARS_SPECTRUM -> {
                val barCount = 32
                val marginX = w * 0.10f
                val availW = w - marginX * 2f
                val step = availW / barCount
                val barW = step * 0.62f
                val baseY = h * 0.68f
                val maxBarH = h * 0.34f
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                for (i in 0 until barCount) {
                    val mag = bands[i].coerceIn(0.05f, 1f)
                    val bh = mag * maxBarH
                    val left = marginX + i * step
                    canvas.drawRoundRect(
                        RectF(left, baseY - bh, left + barW, baseY),
                        barW * 0.45f, barW * 0.45f, barPaint
                    )
                }
            }
            AudiogramVisualStyle.CIRCULAR_PULSE -> {
                val cx = w * 0.5f
                val cy = h * 0.45f
                val baseR = min(w, h) * 0.19f
                val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    strokeWidth = (w * 0.011f).coerceAtLeast(4f)
                    strokeCap = Paint.Cap.ROUND
                }
                for (i in 0 until 32) {
                    val angle = (i.toDouble() / 32.0) * 2.0 * PI - PI * 0.5
                    val len = bands[i].coerceIn(0.06f, 1f) * min(w, h) * 0.15f
                    val x1 = cx + cos(angle).toFloat() * baseR
                    val y1 = cy + sin(angle).toFloat() * baseR
                    val x2 = cx + cos(angle).toFloat() * (baseR + len)
                    val y2 = cy + sin(angle).toFloat() * (baseR + len)
                    canvas.drawLine(x1, y1, x2, y2, spokePaint)
                }
            }
            AudiogramVisualStyle.WAVEFORM_RIBBON -> {
                val cy = h * 0.52f
                val path = Path()
                val marginX = w * 0.08f
                val spanW = w - marginX * 2f
                path.moveTo(marginX, cy)
                for (i in 0 until 32) {
                    val x = marginX + (i.toFloat() / 31f) * spanW
                    val sign = if (i % 2 == 0) -1f else 1f
                    val y = cy + sign * bands[i] * h * 0.18f
                    path.lineTo(x, y)
                }
                val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    setStyle(Paint.Style.STROKE)
                    strokeWidth = 6f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawPath(path, wavePaint)
            }
        }

        if (coverBitmap != null && !coverBitmap.isRecycled) {
            val cSize = min(w, h) * 0.20f
            val dst = RectF(w * 0.5f - cSize * 0.5f, h * 0.14f, w * 0.5f + cSize * 0.5f, h * 0.14f + cSize)
            canvas.drawBitmap(coverBitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.052f
            textAlign = Paint.Align.CENTER
            typeface = cairoTypeface ?: Typeface.DEFAULT_BOLD
        }
        canvas.drawText(title, w * 0.5f, h * 0.79f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB8C4D9.toInt()
            textSize = w * 0.032f
            textAlign = Paint.Align.CENTER
            typeface = cairoTypeface ?: Typeface.DEFAULT
        }
        canvas.drawText(subtitle, w * 0.5f, h * 0.85f, subPaint)

        val progress = (timeMs.toFloat() / totalMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        val barLeft = w * 0.12f
        val barRight = w * 0.88f
        val barY = h * 0.91f
        val trackPaint = Paint().apply { color = 0x33FFFFFF }
        val fillPaint = Paint().apply { color = accentColor }
        canvas.drawRoundRect(RectF(barLeft, barY - 4f, barRight, barY + 4f), 4f, 4f, trackPaint)
        canvas.drawRoundRect(
            RectF(barLeft, barY - 4f, barLeft + (barRight - barLeft) * progress, barY + 4f),
            4f, 4f, fillPaint
        )

        val curSec = timeMs / 1000L
        val totSec = totalMs / 1000L
        val timerStr = String.format(Locale.US, "%02d:%02d / %02d:%02d", curSec / 60, curSec % 60, totSec / 60, totSec % 60)
        val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.025f
            textAlign = Paint.Align.CENTER
            typeface = monoTypeface ?: Typeface.MONOSPACE
        }
        canvas.drawText(timerStr, w * 0.5f, h * 0.96f, timerPaint)
    }

    fun saveMp4(context: Context, sourceFile: File, fileName: String, saveFolderUri: String): String? {
        if (saveFolderUri.isNotBlank()) {
            val saf = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val created = tree?.createFile("video/mp4", fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (saf != null) return saf
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Audiograms")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek/Audiograms"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }
}
