package com.example.data.stage9

import android.content.ContentValues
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
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import androidx.core.content.res.ResourcesCompat
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.core.util.FormatUtils
import com.example.data.stage8.CanvasVideoCreationEngine
import com.example.data.stage8.LosslessOperationOutput
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI

class VisualDiffAndOcrEngine(
    private val context: Context,
    private val canvasEngine: CanvasVideoCreationEngine
) {

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { if (cont.isActive) cont.resume(it) }
        addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }

    /**
     * Extracts a scaled frame bitmap from a video URI at [positionMs].
     */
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
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { mmr.release() }
            }
        }

    /**
     * Visual Frame Diff: computes MSE, PSNR (dB), percentage of changed pixels,
     * and generates an amplified difference Heatmap Bitmap highlighting quality deltas.
     */
    suspend fun computeFrameVisualDiff(bitmapA: Bitmap, bitmapB: Bitmap): VisualDiffMetrics =
        withContext(Dispatchers.Default) {
            computeFrameVisualDiffSync(bitmapA, bitmapB)
        }

    /**
     * Auto Before/After Animated Split Video Exporter: renders synchronized frames from Video A & Video B
     * with a smooth animated sweeping divider ("قبل / بعد") into an MP4 file.
     */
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
        runCatching {
            val safeDur = durationMs.coerceIn(2_000L, 20_000L)
            val safeFps = fps.coerceIn(10, 30)
            // Sample keyframes evenly across duration for crisp, zero-stall Canvas rendering
            val sampleSteps = ((safeDur / 250L).toInt()).coerceIn(8, 36)
            val framesA = mutableListOf<Bitmap>()
            val framesB = mutableListOf<Bitmap>()

            val mmrA = MediaMetadataRetriever()
            val mmrB = MediaMetadataRetriever()
            try {
                mmrA.setDataSource(context, Uri.parse(beforeUriString))
                mmrB.setDataSource(context, Uri.parse(afterUriString))
                val first = mmrA.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val isPortrait = (first?.height ?: 720) > (first?.width ?: 1280)
                first?.recycle()
                val outW = if (isPortrait) 720 else 1280
                val outH = if (isPortrait) 1280 else 720

                for (i in 0 until sampleSteps) {
                    onProgress(((i * 35) / sampleSteps).coerceIn(2, 35))
                    val tUs = ((i.toLong() * safeDur) / sampleSteps.coerceAtLeast(1)) * 1000L
                    val rawA = mmrA.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    val rawB = mmrB.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (rawA != null && rawB != null) {
                        val sA = Bitmap.createScaledBitmap(rawA, outW, outH, true)
                        val sB = Bitmap.createScaledBitmap(rawB, outW, outH, true)
                        if (sA !== rawA) rawA.recycle()
                        if (sB !== rawB) rawB.recycle()
                        framesA += sA
                        framesB += sB
                    } else {
                        rawA?.recycle()
                        rawB?.recycle()
                    }
                }
                if (framesA.isEmpty() || framesB.isEmpty()) {
                    throw IllegalStateException("تعذر استخراج إطارات المقارنة من أحد الفيديوهين")
                }

                val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    strokeWidth = 6f
                }
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF00E5A3.toInt()
                    strokeWidth = 12f
                }
                val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBB0A0F1A.toInt() }
                val badgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = outW * 0.032f
                    textAlign = Paint.Align.CENTER
                    typeface = cairo ?: Typeface.DEFAULT_BOLD
                }

                canvasEngine.renderCanvasVideoToStorage(
                    fileName = "BeforeAfterSplit_${System.currentTimeMillis()}.mp4",
                    width = outW,
                    height = outH,
                    fps = safeFps,
                    totalDurationMs = safeDur,
                    optionalAudioUri = afterUriString,
                    optionalPcmAudio = null,
                    saveFolderUri = saveFolderUri,
                    onProgress = { pct -> onProgress(35 + (pct * 65) / 100) }
                ) { canvas, timeMs ->
                    val progress = (timeMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
                    val idx = ((progress * (framesA.size - 1)).toInt()).coerceIn(0, framesA.lastIndex)
                    val bmpA = framesA[idx]
                    val bmpB = framesB[idx]

                    // Smooth back-and-forth cosine wipe sweep: 0.12 -> 0.88 -> 0.50
                    val sweep = 0.5f + 0.38f * cos(progress * 2.0 * PI).toFloat()
                    val splitX = (outW * sweep).coerceIn(40f, outW - 40f)

                    canvas.drawBitmap(bmpB, 0f, 0f, null)
                    canvas.save()
                    canvas.clipRect(0f, 0f, splitX, outH.toFloat())
                    canvas.drawBitmap(bmpA, 0f, 0f, null)
                    canvas.restore()

                    canvas.drawLine(splitX, 0f, splitX, outH.toFloat(), glowPaint)
                    canvas.drawLine(splitX, 0f, splitX, outH.toFloat(), linePaint)

                    // Circular handle
                    canvas.drawCircle(splitX, outH * 0.5f, 22f, glowPaint)
                    canvas.drawCircle(splitX, outH * 0.5f, 16f, badgeBg)

                    // Top corner labels
                    val pad = 24f
                    val pillW = outW * 0.18f
                    val pillH = outW * 0.055f
                    val leftRect = RectF(pad, pad, pad + pillW, pad + pillH)
                    val rightRect = RectF(outW - pad - pillW, pad, outW - pad, pad + pillH)
                    canvas.drawRoundRect(leftRect, 14f, 14f, badgeBg)
                    canvas.drawRoundRect(rightRect, 14f, 14f, badgeBg)
                    canvas.drawText(beforeLabel, leftRect.centerX(), leftRect.centerY() + badgeTxt.textSize * 0.35f, badgeTxt)
                    canvas.drawText(afterLabel, rightRect.centerX(), rightRect.centerY() + badgeTxt.textSize * 0.35f, badgeTxt)
                }
            } finally {
                runCatching { mmrA.release() }
                runCatching { mmrB.release() }
                framesA.forEach { if (!it.isRecycled) it.recycle() }
                framesB.forEach { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /**
     * On-device Frame OCR via Google ML Kit Text Recognition.
     */
    suspend fun recognizeTextInFrame(bitmap: Bitmap, timestampMs: Long = 0L): Result<OcrFrameResult> =
        withContext(Dispatchers.IO) {
            runCatching {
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

    /**
     * Timed Frame Sequence Exporter: captures crisp PNG frames every [intervalSeconds] seconds.
     */
    suspend fun exportTimedFrameSequence(
        videoUriString: String,
        intervalSeconds: Float,
        maxFrames: Int = 24,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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
                    val (savedUri, bytes) = saveBitmapToStorage(frame, name, Bitmap.CompressFormat.PNG, 100, "image/png", saveFolderUri)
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

    /**
     * Generates a high-resolution Contact Sheet grid Bitmap and saves it to Pictures/SAF.
     */
    suspend fun exportContactSheet(
        report: MediaHealthReport,
        cols: Int = 4,
        rows: Int = 3,
        saveFolderUri: String = ""
    ): Result<Pair<Bitmap, LosslessOperationOutput>> = withContext(Dispatchers.IO) {
        runCatching {
            val tiles = sampleGridFrames(report.uriString, report.durationMs, cols * rows, tileWidth = 320, tileHeight = 180)
            val sheet = renderContactSheetBitmap(report, tiles, cols, rows)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val name = "ContactSheet_${System.currentTimeMillis()}.png"
            val (savedUri, bytes) = saveBitmapToStorage(sheet, name, Bitmap.CompressFormat.PNG, 96, "image/png", saveFolderUri)
            if (savedUri == null) throw IllegalStateException("تعذر حفظ لوحة الفحص (Contact Sheet)")
            sheet to LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(name),
                totalOutputBytes = bytes,
                note = "تم إنشاء لوحة Contact Sheet (${cols}×${rows}) مع الطوابع الزمنية وSHA-256"
            )
        }
    }

    /**
     * Generates a Flipbook / WebVTT Timeline Sprite Sheet PNG + `.vtt` cue descriptor file.
     */
    suspend fun exportSpriteSheetAndVtt(
        videoUriString: String,
        durationMs: Long,
        cols: Int = 5,
        rows: Int = 4,
        saveFolderUri: String = ""
    ): Result<Pair<Bitmap, LosslessOperationOutput>> = withContext(Dispatchers.IO) {
        runCatching {
            val tileW = 192
            val tileH = 108
            val total = cols * rows
            val tiles = sampleGridFrames(videoUriString, durationMs, total, tileW, tileH)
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
                vttBuilder.append(formatVttTime(startMs)).append(" --> ").append(formatVttTime(endMs)).append('\n')
                vttBuilder.append("$spriteName#xywh=$x,$y,$tileW,$tileH\n\n")
            }

            val (imgUri, imgBytes) = saveBitmapToStorage(spriteBmp, spriteName, Bitmap.CompressFormat.PNG, 95, "image/png", saveFolderUri)
            val vttUri = saveDocumentText(vttName, "text/vtt", vttBuilder.toString(), saveFolderUri)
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

    /**
     * Genuine multi-page A4 PDF Technical Report via `android.graphics.pdf.PdfDocument`.
     */
    suspend fun exportPdfSummaryReport(
        report: MediaHealthReport,
        ocrText: String = "",
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val tiles = sampleGridFrames(report.uriString, report.durationMs, 12, tileWidth = 300, tileHeight = 168)
            val sheet = renderContactSheetBitmap(report, tiles, cols = 4, rows = 3)
            val cover = tiles.firstOrNull()?.second?.copy(Bitmap.Config.ARGB_8888, false)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val pdf = PdfDocument()
            val outStream = ByteArrayOutputStream()
            try {
                // Page 1: Cover Thumbnail + Full Metadata & Integrity Health Table
                val page1Info = PdfDocument.PageInfo.Builder(595, 842, 1).create()
                val page1 = pdf.startPage(page1Info)
                drawPdfPage1(page1.canvas, report, cover)
                pdf.finishPage(page1)

                // Page 2: Contact Sheet + OCR Notes
                val page2Info = PdfDocument.PageInfo.Builder(595, 842, 2).create()
                val page2 = pdf.startPage(page2Info)
                drawPdfPage2(page2.canvas, sheet, ocrText)
                pdf.finishPage(page2)

                pdf.writeTo(outStream)
            } finally {
                runCatching { pdf.close() }
                cover?.recycle()
                sheet.recycle()
            }

            val bytes = outStream.toByteArray()
            val pdfName = "VideoDoctor_Report_${System.currentTimeMillis()}.pdf"
            val savedUri = saveRawDocumentBytes(pdfName, "application/pdf", bytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ تقرير PDF")

            LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(pdfName),
                totalOutputBytes = bytes.size.toLong(),
                note = "تم إنشاء تقرير PDF متكامل (صفحتان A4: المواصفات، SHA-256، Contact Sheet وOCR)"
            )
        }
    }

    /**
     * Self-Contained Offline HTML5 Album: embeds all frames as Base64 data URLs with full specs,
     * SHA-256, and OCR notes in an RTL Arabic responsive HTML gallery.
     */
    suspend fun exportSelfContainedHtmlAlbum(
        report: MediaHealthReport,
        ocrText: String = "",
        frameCount: Int = 9,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val tiles = sampleGridFrames(report.uriString, report.durationMs, frameCount.coerceIn(4, 16), tileWidth = 420, tileHeight = 236)
            val html = buildSelfContainedHtmlString(report, tiles, ocrText)
            tiles.forEach { if (!it.second.isRecycled) it.second.recycle() }

            val bytes = html.toByteArray(Charsets.UTF_8)
            val htmlName = "Vidyohatek_Album_${System.currentTimeMillis()}.html"
            val savedUri = saveRawDocumentBytes(htmlName, "text/html", bytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ ألبوم HTML5")

            LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(htmlName),
                totalOutputBytes = bytes.size.toLong(),
                note = "تم تصدير ألبوم HTML5 مستقل يعمل بدون إنترنت (${bytes.size / 1024} KB)"
            )
        }
    }

    private fun drawPdfPage1(canvas: Canvas, report: MediaHealthReport, cover: Bitmap?) {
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
            "معدل الإطارات والمدة: ${String.format(java.util.Locale.US, "%.2f", report.fps)} FPS • ${FormatUtils.formatDuration(report.durationMs)}",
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

    private fun drawPdfPage2(canvas: Canvas, contactSheet: Bitmap, ocrText: String) {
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

    private fun sampleGridFrames(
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
        } catch (_: Throwable) {
        } finally {
            runCatching { mmr.release() }
        }
        return list
    }

    private fun renderContactSheetBitmap(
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
            "${report.effectiveWidth}x${report.effectiveHeight} | ${String.format(java.util.Locale.US, "%.1f", report.fps)}fps | ${report.videoCodec} | SHA256:${report.sha256Hex.take(16)}",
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

    private fun saveBitmapToStorage(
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

    private fun saveDocumentText(name: String, mime: String, text: String, saveFolderUri: String): String? =
        saveRawDocumentBytes(name, mime, text.toByteArray(Charsets.UTF_8), saveFolderUri)

    private fun saveRawDocumentBytes(name: String, mime: String, bytes: ByteArray, saveFolderUri: String): String? {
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
                    // Dim original background pixel to make true changes pop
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
      Resolution: ${report.effectiveWidth}x${report.effectiveHeight} | FPS: ${String.format(java.util.Locale.US, "%.2f", report.fps)} | Video: ${report.videoCodec} | Audio: ${report.audioCodec}<br/>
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

        private fun formatVttTime(ms: Long): String {
            val totalSec = ms / 1000L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val remMs = ms % 1000L
            return String.format(java.util.Locale.US, "%02d:%02d:%02d.%03d", h, m, s, remMs)
        }
    }
}
