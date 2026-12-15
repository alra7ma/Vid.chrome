package com.example.data.local.stage9

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.core.util.FormatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.MediaHealthReport
import com.example.data.model.VisualDiffMetrics
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

internal class VisualDiffAndPdfOps(private val context: Context) {

    fun drawPdfPage1(canvas: Canvas, report: MediaHealthReport, cover: Bitmap?) {
        val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
        canvas.drawColor(Color.WHITE)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() }
        canvas.drawRect(0f, 0f, 595f, 92f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            textAlign = Paint.Align.RIGHT
            typeface = cairo ?: Typeface.DEFAULT_BOLD
        }
        canvas.drawText("تقرير فحص الفيديو الاحترافي — فيديوهاتك", 560f, 44f, titlePaint)
        titlePaint.textSize = 11f
        titlePaint.color = 0xFF38BDF8.toInt()
        canvas.drawText("Media Inspector & Integrity Summary", 560f, 68f, titlePaint)

        var yCursor = 114f
        if (cover != null) {
            val coverW = 480f
            val coverH = (coverW * cover.height.toFloat() / cover.width.coerceAtLeast(1).toFloat()).coerceIn(130f, 240f)
            val left = (595f - coverW) / 2f
            canvas.drawBitmap(cover, null, RectF(left, yCursor, left + coverW, yCursor + coverH), null)
            yCursor += coverH + 22f
        }

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E293B.toInt()
            textSize = 12f
            textAlign = Paint.Align.RIGHT
            typeface = cairo ?: Typeface.DEFAULT
        }
        val rows = listOf(
            "اسم الملف: ${report.displayName}",
            "الأبعاد والدقة: ${report.effectiveWidth}×${report.effectiveHeight} (${report.rotationDegrees}°)",
            "معدل الإطارات والمدة: ${String.format(Locale.US, "%.2f", report.fps)} FPS • ${FormatUtils.formatDuration(report.durationMs)}",
            "الترميز (فيديو / صوت): ${report.videoCodec} / ${report.audioCodec}",
            "معدل البت والحجم: ${report.videoBitrateBps / 1000} kbps • ${FormatUtils.formatBytes(report.sizeBytes)}",
            "بصمة التكامل SHA-256: ${report.sha256Hex.take(40)}...",
            "Fast-Start moov: ${if (report.hasMoovFirst) "مهيأ للبث الفوري" else "في نهاية الملف"} • الصحة: ${report.healthScore}%"
        )
        rows.forEach { row ->
            canvas.drawText(row, 558f, yCursor, labelPaint)
            yCursor += 24f
        }
        yCursor += 10f
        labelPaint.color = 0xFF0F766E.toInt()
        report.healthNotes.forEach { note ->
            canvas.drawText("• $note", 558f, yCursor, labelPaint)
            yCursor += 20f
        }
    }

    fun drawPdfPage2(canvas: Canvas, contactSheet: Bitmap, ocrText: String) {
        val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
        canvas.drawColor(Color.WHITE)

        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0F172A.toInt()
            textSize = 16f
            textAlign = Paint.Align.RIGHT
            typeface = cairo ?: Typeface.DEFAULT_BOLD
        }
        canvas.drawText("لوحة اللقطات الزمنية (Contact Sheet) والنص المستخرج OCR", 558f, 44f, headPaint)

        val sheetW = 530f
        val sheetH = (sheetW * contactSheet.height.toFloat() / contactSheet.width.coerceAtLeast(1).toFloat()).coerceAtMost(420f)
        canvas.drawBitmap(contactSheet, null, RectF(32f, 64f, 32f + sheetW, 64f + sheetH), null)

        val cleanOcr = ocrText.trim().ifBlank { "لم يتم مسح نصوص OCR بعد." }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E293B.toInt()
            textSize = 11f
            typeface = cairo ?: Typeface.DEFAULT
        }
        val layout = StaticLayout.Builder.obtain(cleanOcr, 0, cleanOcr.length, tp, 520)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        canvas.save()
        canvas.translate(36f, 84f + sheetH)
        layout.draw(canvas)
        canvas.restore()
    }

    fun sampleGridFrames(
        uriString: String,
        durationMs: Long,
        count: Int,
        tileWidth: Int,
        tileHeight: Int
    ): List<Pair<Long, Bitmap>> {
        val mmr = MediaMetadataRetriever()
        val list = mutableListOf<Pair<Long, Bitmap>>()
        try {
            mmr.setDataSource(context, Uri.parse(uriString))
            val safeDur = durationMs.coerceAtLeast(1000L)
            val safeCount = count.coerceIn(1, 25)
            for (i in 0 until safeCount) {
                val tMs = if (safeCount == 1) 0L else (i * safeDur) / safeCount
                val raw = mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                val scaled = Bitmap.createScaledBitmap(raw, tileWidth, tileHeight, true)
                if (scaled !== raw) raw.recycle()
                list += tMs to scaled
            }
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("VisualDiffAndPdfOps", "sampleGridFrames failed for $uriString", t)
        } finally {
            runCatching { mmr.release() }
        }
        return list
    }

    fun renderContactSheetBitmap(
        report: MediaHealthReport,
        tiles: List<Pair<Long, Bitmap>>,
        cols: Int,
        rows: Int
    ): Bitmap {
        val tileW = 320
        val tileH = 180
        val gap = 14
        val headerH = 98
        val sheetW = gap + cols * (tileW + gap)
        val actualRows = max(1, ceil(tiles.size.toFloat() / cols.toFloat()).toInt()).coerceAtMost(rows)
        val sheetH = headerH + gap + actualRows * (tileH + gap)

        val out = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF0B0F17.toInt())

        val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = cairo ?: Typeface.DEFAULT_BOLD
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            textSize = 15f
            typeface = Typeface.MONOSPACE
        }
        canvas.drawText("Vidyohatek Contact Sheet • ${report.displayName}", 20f, 38f, headPaint)
        canvas.drawText(
            "${report.effectiveWidth}x${report.effectiveHeight} | ${String.format(Locale.US, "%.1f", report.fps)}fps | ${report.videoCodec} | SHA256:${report.sha256Hex.take(16)}",
            20f,
            70f,
            subPaint
        )

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA000000.toInt() }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 16f
            typeface = Typeface.MONOSPACE
        }
        tiles.take(cols * actualRows).forEachIndexed { idx, (timeMs, bmp) ->
            val c = idx % cols
            val r = idx / cols
            val x = gap + c * (tileW + gap)
            val y = headerH + gap + r * (tileH + gap)
            canvas.drawBitmap(bmp, null, Rect(x, y, x + tileW, y + tileH), null)
            canvas.drawRect(x + 8f, y + tileH - 32f, x + 98f, y + tileH - 6f, badgePaint)
            canvas.drawText(FormatUtils.formatDuration(timeMs), x + 14f, y + tileH - 13f, timePaint)
        }
        return out
    }

    fun saveBitmapToStorage(
        bitmap: Bitmap,
        name: String,
        format: Bitmap.CompressFormat,
        quality: Int,
        mime: String,
        saveFolderUri: String
    ): Pair<String?, Long> {
        val baos = ByteArrayOutputStream()
        bitmap.compress(format, quality, baos)
        val bytes = baos.toByteArray()
        if (saveFolderUri.isNotBlank()) {
            val safUri = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val f = tree?.createFile(mime, name)
                if (f != null) {
                    context.contentResolver.openOutputStream(f.uri)?.use { it.write(bytes) }
                    f.uri.toString()
                } else null
            }.getOrNull()
            if (safUri != null) return safUri to bytes.size.toLong()
        }

        val uriStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek/Inspector")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
            uri?.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Vidyohatek/Inspector").apply { mkdirs() }
            val dest = File(dir, name).apply { writeBytes(bytes) }
            Uri.fromFile(dest).toString()
        }
        return uriStr to bytes.size.toLong()
    }

    fun saveDocumentText(name: String, mime: String, text: String, saveFolderUri: String): String? =
        saveRawDocumentBytes(name, mime, text.toByteArray(Charsets.UTF_8), saveFolderUri)

    fun saveRawDocumentBytes(name: String, mime: String, bytes: ByteArray, saveFolderUri: String): String? {
        if (saveFolderUri.isNotBlank()) {
            val saf = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val f = tree?.createFile(mime, name)
                if (f != null) {
                    context.contentResolver.openOutputStream(f.uri)?.use { it.write(bytes) }
                    f.uri.toString()
                } else null
            }.getOrNull()
            if (saf != null) return saf
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Vidyohatek").apply { mkdirs() }
            val dest = File(dir, name).apply { writeBytes(bytes) }
            Uri.fromFile(dest).toString()
        }
    }

    companion object {
        fun computeFrameVisualDiffSync(bitmapA: Bitmap, bitmapB: Bitmap): VisualDiffMetrics {
            val w = min(bitmapA.width, 480).coerceAtLeast(16)
            val h = ((bitmapA.height.toFloat() / bitmapA.width.coerceAtLeast(1).toFloat()) * w).toInt().coerceAtLeast(16)
            val scaledA = if (bitmapA.width == w && bitmapA.height == h) bitmapA else Bitmap.createScaledBitmap(bitmapA, w, h, true)
            val scaledB = if (bitmapB.width == w && bitmapB.height == h) bitmapB else Bitmap.createScaledBitmap(bitmapB, w, h, true)

            val pixA = IntArray(w * h)
            val pixB = IntArray(w * h)
            scaledA.getPixels(pixA, 0, w, 0, 0, w, h)
            scaledB.getPixels(pixB, 0, w, 0, 0, w, h)

            val heat = IntArray(w * h)
            var sumSq = 0.0
            var diffPixels = 0

            for (i in pixA.indices) {
                val cA = pixA[i]
                val cB = pixB[i]
                val dr = abs(Color.red(cA) - Color.red(cB))
                val dg = abs(Color.green(cA) - Color.green(cB))
                val db = abs(Color.blue(cA) - Color.blue(cB))

                sumSq += (dr * dr + dg * dg + db * db) / 3.0
                val delta = (dr + dg + db) / 3
                if (delta > 8) diffPixels++

                if (delta <= 6) {
                    val luma = ((Color.red(cA) * 30 + Color.green(cA) * 59 + Color.blue(cA) * 11) / 250).coerceIn(10, 60)
                    heat[i] = Color.rgb(luma, luma, luma + 10)
                } else {
                    val norm = (delta * 3.5f).coerceIn(0f, 255f).toInt()
                    val r = norm
                    val g = (255 - norm).coerceIn(20, 220)
                    val b = (norm / 2).coerceIn(0, 140)
                    heat[i] = Color.rgb(r, g, b)
                }
            }

            if (scaledA !== bitmapA) scaledA.recycle()
            if (scaledB !== bitmapB) scaledB.recycle()

            val mse = sumSq / pixA.size.coerceAtLeast(1)
            val psnr = if (mse <= 1e-6) 99.0 else (10.0 * log10((255.0 * 255.0) / mse)).coerceIn(0.0, 99.0)
            val diffPct = (diffPixels * 100f) / pixA.size.coerceAtLeast(1).toFloat()

            val heatBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            heatBmp.setPixels(heat, 0, w, 0, 0, w, h)

            return VisualDiffMetrics(mse = mse, psnrDb = psnr, diffPercent = diffPct, diffHeatmapBitmap = heatBmp)
        }

        fun buildSelfContainedHtmlString(
            report: MediaHealthReport,
            frames: List<Pair<Long, Bitmap>>,
            ocrText: String
        ): String {
            val cardsHtml = frames.joinToString("\n") { (timeMs, bmp) ->
                val baos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                """
                <div class="card">
                  <img src="data:image/jpeg;base64,$b64" alt="frame-${timeMs}"/>
                  <div class="ts">${FormatUtils.formatDuration(timeMs)}</div>
                </div>
                """.trimIndent()
            }
            val safeOcr = ocrText.trim().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\n", "<br/>")
            val safeName = report.displayName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            return """
<!DOCTYPE html>
<html dir="rtl" lang="ar">
<head>
<meta charset="UTF-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>ألبوم فيديوهاتك — $safeName</title>
<style>
  body{font-family:system-ui,-apple-system,sans-serif;background:#0b0f17;color:#f1f5f9;margin:0;padding:24px;}
  .wrap{max-width:1100px;margin:0 auto;}
  .hero{background:#111827;border:1px solid #1e293b;border-radius:18px;padding:20px;margin-bottom:20px;}
  h1{margin:0 0 10px 0;font-size:22px;color:#38bdf8;}
  .meta{font-family:monospace;direction:ltr;text-align:left;color:#94a3b8;font-size:13px;line-height:1.7;}
  .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:14px;}
  .card{background:#111827;border:1px solid #1f2937;border-radius:12px;overflow:hidden;position:relative;}
  .card img{width:100%;display:block;}
  .ts{position:absolute;bottom:8px;left:8px;background:rgba(0,0,0,0.75);color:#fff;padding:3px 8px;border-radius:6px;font-family:monospace;font-size:12px;}
  .ocr{margin-top:20px;background:#111827;border:1px solid #1e293b;border-radius:14px;padding:16px;}
</style>
</head>
<body>
<div class="wrap">
  <div class="hero">
    <h1>ألبوم فحص الفيديو: $safeName</h1>
    <div class="meta">
      Resolution: ${report.effectiveWidth}x${report.effectiveHeight} | FPS: ${String.format(Locale.US, "%.2f", report.fps)} | Video: ${report.videoCodec} | Audio: ${report.audioCodec}<br/>
      Duration: ${FormatUtils.formatDuration(report.durationMs)} | Size: ${FormatUtils.formatBytes(report.sizeBytes)}<br/>
      SHA-256: ${report.sha256Hex}
    </div>
  </div>
  <div class="grid">$cardsHtml</div>
  ${if (safeOcr.isNotBlank()) "<div class=\"ocr\"><h3>النصوص المستخرجة (OCR)</h3><p>$safeOcr</p></div>" else ""}
</div>
</body>
</html>
            """.trimIndent()
        }

        fun formatVttTime(ms: Long): String {
            val totalSec = ms / 1000L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val remMs = ms % 1000L
            return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, remMs)
        }
    }
}
