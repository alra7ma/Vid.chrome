package com.example.data.local.stage9

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.suspendRunCatching
import com.example.data.model.AnimatedWebpStickerSpec
import com.example.data.model.GifExportConfig
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.ThumbnailDesignSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

class GifWebpAndThumbnailEngine(private val context: Context) {

    private val thumbnailRenderer = ThumbnailRenderer16x9(context)

    suspend fun exportAdvancedGif(
        sourceUriString: String,
        config: GifExportConfig,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val safeStart = config.startMs.coerceAtLeast(0L)
            val safeEnd = config.endMs.coerceIn(safeStart + 800L, safeStart + 15_000L)
            val speed = config.speedMultiplier.coerceIn(0.25f, 4.0f)
            val targetFps = config.fps.coerceIn(6, 24)
            val durSec = (safeEnd - safeStart) / 1000f
            val totalFrames = ((durSec / speed) * targetFps).toInt().coerceIn(6, 72)

            val mmr = MediaMetadataRetriever()
            val frames = mutableListOf<Bitmap>()
            try {
                mmr.setDataSource(context, Uri.parse(sourceUriString))
                for (i in 0 until totalFrames) {
                    val u = if (totalFrames <= 1) 0f else i.toFloat() / (totalFrames - 1).toFloat()
                    val tMs = safeStart + ((safeEnd - safeStart) * u).toLong()
                    val raw = mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    val targetW = config.widthPx.coerceIn(200, 480)
                    val targetH = ((raw.height.toFloat() / raw.width.coerceAtLeast(1).toFloat()) * targetW)
                        .toInt().coerceIn(80, 640)
                    val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                    if (scaled !== raw) raw.recycle()
                    frames += scaled
                    onProgress(((i + 1) * 60) / totalFrames)
                }
            } finally {
                runCatching { mmr.release() }
            }

            if (frames.isEmpty()) throw IllegalStateException("تعذر استخراج إطارات GIF")
            val orderedFrames = if (config.reverse) frames.asReversed() else frames
            val delayCentis = (100f / targetFps.toFloat()).toInt().coerceIn(4, 25)

            val fileName = "AdvGif_${if (config.reverse) "Rev_" else ""}${System.currentTimeMillis()}.gif"
            val tempGif = File(context.cacheDir, fileName)
            try {
                tempGif.outputStream().use { out ->
                    AdvancedGifWriter.writeAnimatedGif(
                        frames = orderedFrames,
                        delayCentis = delayCentis,
                        out = out,
                        floydSteinbergDither = config.floydSteinbergDither
                    )
                }
                onProgress(95)
                val bytes = tempGif.readBytes()
                val saved = saveImageBytesToStorage(fileName, "image/gif", bytes, saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ ملف GIF")
                onProgress(100)
                LosslessOperationOutput(
                    outputUris = listOf(saved),
                    outputNames = listOf(fileName),
                    totalOutputBytes = bytes.size.toLong(),
                    note = "تم تصدير GIF (${frames.size} إطار • ${bytes.size / 1024} KB)"
                )
            } finally {
                frames.forEach { if (!it.isRecycled) it.recycle() }
                tempGif.delete()
            }
        }
    }

    suspend fun exportAnimatedWebpSticker(
        sourceUriString: String,
        spec: AnimatedWebpStickerSpec,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val sizePx = spec.sizePx.coerceIn(256, 512)
            val safeStart = spec.startMs.coerceAtLeast(0L)
            val safeEnd = spec.endMs.coerceIn(safeStart + 800L, safeStart + 8_000L)
            val fps = spec.fps.coerceIn(6, 20)
            val durMs = safeEnd - safeStart
            val frameCount = ((durMs * fps) / 1000L).toInt().coerceIn(6, 42)
            val frameDurMs = (durMs / frameCount).toInt().coerceIn(40, 250)

            val mmr = MediaMetadataRetriever()
            val squareFrames = mutableListOf<Bitmap>()
            try {
                mmr.setDataSource(context, Uri.parse(sourceUriString))
                for (i in 0 until frameCount) {
                    val u = if (frameCount <= 1) 0f else i.toFloat() / (frameCount - 1).toFloat()
                    val tMs = safeStart + (durMs * u).toLong()
                    val raw = mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    val sq = centerCropSquareScaled(raw, sizePx)
                    raw.recycle()
                    squareFrames += sq
                    onProgress(((i + 1) * 60) / frameCount)
                }
            } finally {
                runCatching { mmr.release() }
            }

            if (squareFrames.isEmpty()) throw IllegalStateException("تعذر استخراج إطارات ملصق WebP")
            val ordered = if (spec.reverse) squareFrames.asReversed() else squareFrames

            val compressFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            var finalBytes: ByteArray? = null
            val qualitiesToTry = listOf(spec.quality.coerceIn(40, 92), 62, 46, 32)
            for (q in qualitiesToTry) {
                val encodedFrames = ordered.map { bmp ->
                    val b = ByteArrayOutputStream()
                    bmp.compress(compressFmt, q, b)
                    b.toByteArray()
                }
                val webpOut = ByteArrayOutputStream()
                SimpleAnimatedWebpWriter.writeAnimatedWebpFromEncodedFrames(
                    stillWebpFrames = encodedFrames,
                    width = sizePx,
                    height = sizePx,
                    frameDurationMs = frameDurMs,
                    out = webpOut
                )
                val candidate = webpOut.toByteArray()
                finalBytes = candidate
                if (candidate.size <= 490 * 1024) break
            }

            squareFrames.forEach { if (!it.isRecycled) it.recycle() }
            val resultBytes = finalBytes ?: throw IllegalStateException("فشل إنشاء ملصق WebP")
            val fileName = "Sticker_512_${System.currentTimeMillis()}.webp"
            val saved = saveImageBytesToStorage(fileName, "image/webp", resultBytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ ملصق WebP")

            onProgress(100)
            LosslessOperationOutput(
                outputUris = listOf(saved),
                outputNames = listOf(fileName),
                totalOutputBytes = resultBytes.size.toLong(),
                note = "ملصق WebP متحرك ${sizePx}×${sizePx} متوافق مع واتساب وتيليجرام (${resultBytes.size / 1024} KB)"
            )
        }
    }

    fun renderThumbnail16x9(
        spec: ThumbnailDesignSpec,
        primaryBitmap: Bitmap?,
        secondaryBitmap: Bitmap? = null
    ): Bitmap = thumbnailRenderer.renderThumbnail16x9(spec, primaryBitmap, secondaryBitmap)

    suspend fun saveThumbnailPng(
        bitmap: Bitmap,
        baseName: String = "Thumb16x9",
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
            val bytes = baos.toByteArray()
            val fileName = "${baseName}_${System.currentTimeMillis()}.png"
            val saved = saveImageBytesToStorage(fileName, "image/png", bytes, saveFolderUri)
                ?: throw IllegalStateException("تعذر حفظ الصورة المصغرة")
            LosslessOperationOutput(
                outputUris = listOf(saved),
                outputNames = listOf(fileName),
                totalOutputBytes = bytes.size.toLong(),
                note = "تم حفظ الصورة المصغرة بدقة 1280×720 PNG"
            )
        }
    }

    private fun centerCropSquareScaled(src: Bitmap, targetSize: Int): Bitmap {
        val side = min(src.width, src.height)
        val xOff = (src.width - side) / 2
        val yOff = (src.height - side) / 2
        val cropped = Bitmap.createBitmap(src, xOff, yOff, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    private fun saveImageBytesToStorage(
        name: String,
        mime: String,
        bytes: ByteArray,
        saveFolderUri: String
    ): String? {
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
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Vidyohatek").apply { mkdirs() }
            val dest = File(dir, name).apply { writeBytes(bytes) }
            Uri.fromFile(dest).toString()
        }
    }
}
