package com.example.data.local.stage9

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.core.util.rethrowIfCancellation
import com.example.core.util.suspendRunCatching
import com.example.data.local.stage8.CanvasVideoCreationEngine
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.MediaHealthReport
import com.example.data.model.OcrFrameResult
import com.example.data.model.VisualDiffMetrics
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

class VisualDiffAndOcrEngine(
    private val context: Context,
    private val canvasEngine: CanvasVideoCreationEngine
) {
    private val pdfOps = VisualDiffAndPdfOps(context)

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { if (cont.isActive) cont.resume(it) }
        addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }

    suspend fun extractFrameBitmap(uriString: String, positionMs: Long, maxWidth: Int = 720): Bitmap? =
        withContext(Dispatchers.IO) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, Uri.parse(uriString))
                val raw = mmr.getFrameAtTime(positionMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return@withContext null
                if (raw.width > maxWidth && maxWidth > 0) {
                    val h = ((raw.height.toFloat() / raw.width.toFloat()) * maxWidth).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(raw, maxWidth, h, true)
                    if (scaled !== raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                Log.w("VisualDiffAndOcrEngine", "extractFrameBitmap failed for $uriString", t)
                null
            } finally {
                runCatching { mmr.release() }
            }
        }

    suspend fun computeFrameVisualDiff(bitmapA: Bitmap, bitmapB: Bitmap): VisualDiffMetrics =
        withContext(Dispatchers.Default) {
            computeFrameVisualDiffSync(bitmapA, bitmapB)
        }

    suspend fun exportBeforeAfterSplitVideo(
        beforeUriString: String,
        afterUriString: String,
        beforeLabel: String = "قبل",
        afterLabel: String = "بعد",
        durationMs: Long = 6_000L,
        fps: Int = 20,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            VisualDiffSplitExporter.exportBeforeAfterSplitVideo(
                context = context,
                canvasEngine = canvasEngine,
                beforeUriString = beforeUriString,
                afterUriString = afterUriString,
                beforeLabel = beforeLabel,
                afterLabel = afterLabel,
                durationMs = durationMs,
                fps = fps,
                saveFolderUri = saveFolderUri,
                onProgress = onProgress
            )
        }
    }

    suspend fun recognizeTextInFrame(bitmap: Bitmap, timestampMs: Long = 0L): Result<OcrFrameResult> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    val result: Text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
                    OcrFrameResult(
                        fullText = result.text.trim(),
                        blocksCount = result.textBlocks.size,
                        timestampMs = timestampMs
                    )
                } finally {
                    runCatching { recognizer.close() }
                }
            }
        }

    suspend fun exportTimedFrameSequence(
        videoUriString: String,
        intervalSeconds: Float,
        maxFrames: Int = 24,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val stepMs = (intervalSeconds.coerceIn(0.5f, 60f) * 1000L).toLong()
            val mmr = MediaMetadataRetriever()
            val uris = mutableListOf<String>()
            val names = mutableListOf<String>()
            var totalBytes = 0L
            try {
                mmr.setDataSource(context, Uri.parse(videoUriString))
                val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
                val count = ((durMs / stepMs).toInt() + 1).coerceIn(1, maxFrames)
                val ts = System.currentTimeMillis() % 100000
                for (i in 0 until count) {
                    val tMs = min(durMs - 50L, i * stepMs).coerceAtLeast(0L)
                    val frame = mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    val name = "Frame_${i + 1}_${tMs / 1000}s_$ts.png"
                    val (savedUri, bytes) = pdfOps.saveBitmapToStorage(frame, name, Bitmap.CompressFormat.PNG, 100, "image/png", saveFolderUri)
                    frame.recycle()
                    if (savedUri != null) {
                        uris += savedUri
                        names += name
                        totalBytes += bytes
                    }
                    onProgress(((i + 1) * 100) / count)
                }
            } finally {
                runCatching { mmr.release() }
            }
            if (uris.isEmpty()) throw IllegalStateException("لم يتم استخراج أي لقطات من الفيديو")
            LosslessOperationOutput(
                outputUris = uris,
                outputNames = names,
                totalOutputBytes = totalBytes,
                note = "تم تصدير ${uris.size} لقطة زمنية بدقة PNG"
            )
        }
    }

    suspend fun exportContactSheet(
        report: MediaHealthReport,
        cols: Int = 4,
        rows: Int = 3,
        saveFolderUri: String = ""
    ): Result<Pair<Bitmap, LosslessOperationOutput>> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tiles = pdfOps.sampleGridFrames(report.uriString, report.durationMs, cols * rows, tileWidth = 320, tileHeight = 180)
            val sheet = pdfOps.renderContactSheetBitmap(report, tiles, cols, rows)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val name = "ContactSheet_${System.currentTimeMillis()}.png"
            val (savedUri, bytes) = pdfOps.saveBitmapToStorage(sheet, name, Bitmap.CompressFormat.PNG, 96, "image/png", saveFolderUri)
            if (savedUri == null) throw IllegalStateException("تعذر حفظ لوحة الفحص (Contact Sheet)")
            sheet to LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(name),
                totalOutputBytes = bytes,
                note = "تم إنشاء لوحة Contact Sheet (${cols}×${rows}) مع الطوابع الزمنية وSHA-256"
            )
        }
    }

    suspend fun exportSpriteSheetAndVtt(
        videoUriString: String,
        durationMs: Long,
        cols: Int = 5,
        rows: Int = 4,
        saveFolderUri: String = ""
    ): Result<Pair<Bitmap, LosslessOperationOutput>> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tileW = 192
            val tileH = 108
            val total = cols * rows
            val tiles = pdfOps.sampleGridFrames(videoUriString, durationMs, total, tileW, tileH)
            val spriteBmp = Bitmap.createBitmap(cols * tileW, rows * tileH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(spriteBmp)
            canvas.drawColor(Color.BLACK)

            val stamp = System.currentTimeMillis() % 100000
            val spriteName = "SpriteSheet_$stamp.png"
            val vttName = "SpriteSheet_$stamp.vtt"
            val vttBuilder = StringBuilder("WEBVTT\n\n")
            val sliceMs = (durationMs.coerceAtLeast(1000L)) / tiles.size.coerceAtLeast(1)

            tiles.forEachIndexed { idx, (_, bmp) ->
                val c = idx % cols
                val r = idx / cols
                val x = c * tileW
                val y = r * tileH
                canvas.drawBitmap(bmp, null, Rect(x, y, x + tileW, y + tileH), null)
                bmp.recycle()
                val startMs = idx * sliceMs
                val endMs = (idx + 1) * sliceMs
                vttBuilder.append(VisualDiffAndPdfOps.formatVttTime(startMs)).append(" --> ")
                    .append(VisualDiffAndPdfOps.formatVttTime(endMs)).append('\n')
                vttBuilder.append("$spriteName#xywh=$x,$y,$tileW,$tileH\n\n")
            }

            val (imgUri, imgBytes) = pdfOps.saveBitmapToStorage(spriteBmp, spriteName, Bitmap.CompressFormat.PNG, 95, "image/png", saveFolderUri)
            val vttUri = pdfOps.saveDocumentText(vttName, "text/vtt", vttBuilder.toString(), saveFolderUri)
            val outUris = listOfNotNull(imgUri, vttUri)
            if (outUris.isEmpty()) throw IllegalStateException("تعذر حفظ شبكة Sprite / Flipbook")

            spriteBmp to LosslessOperationOutput(
                outputUris = outUris,
                outputNames = listOfNotNull(imgUri?.let { spriteName }, vttUri?.let { vttName }),
                totalOutputBytes = imgBytes + vttBuilder.length,
                note = "تم توليد Sprite Sheet (${cols}×${rows}) مع ملف الفهرسة WebVTT"
            )
        }
    }

    suspend fun exportPdfSummaryReport(
        report: MediaHealthReport,
        ocrText: String = "",
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tiles = pdfOps.sampleGridFrames(report.uriString, report.durationMs, 12, tileWidth = 300, tileHeight = 168)
            val sheet = pdfOps.renderContactSheetBitmap(report, tiles, cols = 4, rows = 3)
            val cover = tiles.firstOrNull()?.second?.copy(Bitmap.Config.ARGB_8888, false)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val pdf = PdfDocument()
            val outStream = ByteArrayOutputStream()
            try {
                val page1Info = PdfDocument.PageInfo.Builder(595, 842, 1).create()
                val page1 = pdf.startPage(page1Info)
                pdfOps.drawPdfPage1(page1.canvas, report, cover)
                pdf.finishPage(page1)

                val page2Info = PdfDocument.PageInfo.Builder(595, 842, 2).create()
                val page2 = pdf.startPage(page2Info)
                pdfOps.drawPdfPage2(page2.canvas, sheet, ocrText)
                pdf.finishPage(page2)

                pdf.writeTo(outStream)
            } finally {
                runCatching { pdf.close() }
                cover?.recycle()
                sheet.recycle()
            }

            val bytes = outStream.toByteArray()
            val pdfName = "VideoDoctor_Report_${System.currentTimeMillis()}.pdf"
            val savedUri = pdfOps.saveRawDocumentBytes(pdfName, "application/pdf", bytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ تقرير PDF")

            LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(pdfName),
                totalOutputBytes = bytes.size.toLong(),
                note = "تم إنشاء تقرير PDF متكامل (صفحتان A4: المواصفات، SHA-256، Contact Sheet وOCR)"
            )
        }
    }

    suspend fun exportSelfContainedHtmlAlbum(
        report: MediaHealthReport,
        ocrText: String = "",
        frameCount: Int = 9,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val tiles = pdfOps.sampleGridFrames(report.uriString, report.durationMs, frameCount.coerceIn(4, 16), tileWidth = 420, tileHeight = 236)
            val html = buildSelfContainedHtmlString(report, tiles, ocrText)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val bytes = html.toByteArray(Charsets.UTF_8)
            val htmlName = "Vidyohatek_Album_${System.currentTimeMillis()}.html"
            val savedUri = pdfOps.saveRawDocumentBytes(htmlName, "text/html", bytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ ألبوم HTML5")

            LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(htmlName),
                totalOutputBytes = bytes.size.toLong(),
                note = "تم تصدير ألبوم HTML5 مستقل يعمل بدون إنترنت (${bytes.size / 1024} KB)"
            )
        }
    }

    companion object {
        fun computeFrameVisualDiffSync(bitmapA: Bitmap, bitmapB: Bitmap): VisualDiffMetrics =
            VisualDiffAndPdfOps.computeFrameVisualDiffSync(bitmapA, bitmapB)

        fun buildSelfContainedHtmlString(
            report: MediaHealthReport,
            frames: List<Pair<Long, Bitmap>>,
            ocrText: String
        ): String = VisualDiffAndPdfOps.buildSelfContainedHtmlString(report, frames, ocrText)
    }
}
