package com.example.data.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.resume

data class ClipExportResult(
    val success: Boolean,
    val outputUriString: String = "",
    val outputName: String = "",
    val errorMessage: String? = null
)

class ClipAndGifExporter(private val context: Context) {

    @OptIn(UnstableApi::class)
    suspend fun exportVideoClip(
        sourceUriString: String,
        startMs: Long,
        endMs: Long,
        outputBaseName: String
    ): ClipExportResult = withContext(Dispatchers.Main) {
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = maxOf(endMs, safeStart + 1_000L)
        val fileName = "${outputBaseName}_${System.currentTimeMillis()}.mp4"
        val tempFile = File(context.cacheDir, fileName)

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(sourceUriString))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(safeStart)
                    .setEndPositionMs(safeEnd)
                    .build()
            )
            .build()

        val editedItem = EditedMediaItem.Builder(mediaItem).build()

        val exportSuccess = suspendCancellableCoroutine<Result<Unit>> { cont ->
            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Result.success(Unit))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            transformer.start(editedItem, tempFile.absolutePath)
            cont.invokeOnCancellation { transformer.cancel() }
        }

        if (exportSuccess.isFailure) {
            tempFile.delete()
            return@withContext ClipExportResult(
                success = false,
                errorMessage = exportSuccess.exceptionOrNull()?.localizedMessage ?: "فشل قص المقطع"
            )
        }

        val savedUri = withContext(Dispatchers.IO) {
            saveTempFileToPublicMovies(tempFile, fileName, "video/mp4")
        }
        tempFile.delete()

        if (savedUri != null) {
            ClipExportResult(success = true, outputUriString = savedUri, outputName = fileName)
        } else {
            ClipExportResult(success = false, errorMessage = "تعذر حفظ المقطع في معرض الأفلام")
        }
    }

    suspend fun exportAnimatedGif(
        sourceUriString: String,
        startMs: Long,
        endMs: Long,
        outputBaseName: String
    ): ClipExportResult = withContext(Dispatchers.IO) {
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = (endMs).coerceIn(safeStart + 1_000L, safeStart + 12_000L)
        val frameCount = (((safeEnd - safeStart) / 140L).toInt()).coerceIn(6, 45)
        val stepMs = (safeEnd - safeStart) / frameCount

        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, Uri.parse(sourceUriString))
            for (i in 0 until frameCount) {
                val tUs = (safeStart + i * stepMs) * 1000L
                val raw = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (raw != null) {
                    val targetW = 320
                    val targetH = ((raw.height.toFloat() / raw.width.toFloat()) * targetW)
                        .toInt()
                        .coerceIn(60, 480)
                    val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                    if (scaled !== raw) raw.recycle()
                    frames += scaled
                }
            }
        } catch (t: Throwable) {
            return@withContext ClipExportResult(
                success = false,
                errorMessage = "تعذر استخراج إطارات GIF: ${t.localizedMessage}"
            )
        } finally {
            runCatching { retriever.release() }
        }

        if (frames.isEmpty()) {
            return@withContext ClipExportResult(success = false, errorMessage = "لم يتم العثور على إطارات صالحة")
        }

        val fileName = "${outputBaseName}_${System.currentTimeMillis()}.gif"
        val tempGif = File(context.cacheDir, fileName)
        val delayCs = (stepMs / 10L).toInt().coerceIn(8, 25)

        runCatching {
            tempGif.outputStream().use { out ->
                SimpleAnimatedGifWriter.writeAnimatedGif(frames, delayCs, out)
            }
        }.onFailure { err ->
            frames.forEach { it.recycle() }
            tempGif.delete()
            return@withContext ClipExportResult(success = false, errorMessage = err.localizedMessage)
        }
        frames.forEach { it.recycle() }

        val savedUri = saveTempFileToPublicPictures(tempGif, fileName)
        tempGif.delete()

        if (savedUri != null) {
            ClipExportResult(success = true, outputUriString = savedUri, outputName = fileName)
        } else {
            ClipExportResult(success = false, errorMessage = "تعذر حفظ ملف GIF")
        }
    }

    private fun saveTempFileToPublicMovies(file: File, fileName: String, mime: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            file.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }

    private fun saveTempFileToPublicPictures(file: File, fileName: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/gif")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "Vidyohatek"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            file.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }
}

/**
 * Pure-Kotlin standard GIF89a writer using a fixed 216-color web-safe global palette (6x6x6 RGB cube)
 * and standard GIF LZW sub-blocks so exported animated GIFs play in all galleries and browsers.
 */
object SimpleAnimatedGifWriter {

    fun writeAnimatedGif(frames: List<Bitmap>, delayCentis: Int, out: OutputStream) {
        if (frames.isEmpty()) return
        val w = frames.first().width
        val h = frames.first().height

        // Header GIF89a
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShortLE(out, w)
        writeShortLE(out, h)
        // GCT flag=1, color res=7 (8-bit), sort=0, size=7 (256 colors)
        out.write(0xF7)
        out.write(0x00) // bg color index
        out.write(0x00) // pixel aspect ratio

        // 256-entry Global Color Table: 216 RGB cube + 40 grayscale shades
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    out.write(r * 51)
                    out.write(g * 51)
                    out.write(b * 51)
                }
            }
        }
        for (i in 216 until 256) {
            val v = ((i - 216) * 255) / 39
            out.write(v); out.write(v); out.write(v)
        }

        // Netscape 2.0 infinite loop extension
        out.write(0x21); out.write(0xFF); out.write(0x0B)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(0x03); out.write(0x01)
        writeShortLE(out, 0)
        out.write(0x00)

        val pixels = IntArray(w * h)
        val indexed = ByteArray(w * h)

        for (frame in frames) {
            val scaled = if (frame.width == w && frame.height == h) frame
            else Bitmap.createScaledBitmap(frame, w, h, true)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            for (i in pixels.indices) {
                val c = pixels[i]
                val r = (Color.red(c) + 25) / 51
                val g = (Color.green(c) + 25) / 51
                val b = (Color.blue(c) + 25) / 51
                indexed[i] = (r * 36 + g * 6 + b).toByte()
            }
            if (scaled !== frame) scaled.recycle()

            // Graphic Control Extension
            out.write(0x21); out.write(0xF9); out.write(0x04)
            out.write(0x04) // dispose=1 (do not dispose)
            writeShortLE(out, delayCentis)
            out.write(0x00) // transparent index
            out.write(0x00)

            // Image Descriptor
            out.write(0x2C)
            writeShortLE(out, 0)
            writeShortLE(out, 0)
            writeShortLE(out, w)
            writeShortLE(out, h)
            out.write(0x00) // no local color table

            writeLzwImageData(indexed, out)
        }

        // GIF Trailer
        out.write(0x3B)
        out.flush()
    }

    private fun writeLzwImageData(indices: ByteArray, out: OutputStream) {
        val minCodeSize = 8
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1

        val bitStream = LzwBitPacker()
        bitStream.writeBits(clearCode, minCodeSize + 1)

        var codeSize = minCodeSize + 1
        var nextCode = endCode + 1
        val dict = HashMap<Int, Int>(4096)

        var prefix = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val k = indices[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            val existing = dict[key]
            if (existing != null) {
                prefix = existing
            } else {
                bitStream.writeBits(prefix, codeSize)
                if (nextCode < 4096) {
                    dict[key] = nextCode++
                    if (nextCode >= (1 shl codeSize) && codeSize < 12) {
                        codeSize++
                    }
                } else {
                    bitStream.writeBits(clearCode, codeSize)
                    dict.clear()
                    codeSize = minCodeSize + 1
                    nextCode = endCode + 1
                }
                prefix = k
            }
        }
        bitStream.writeBits(prefix, codeSize)
        bitStream.writeBits(endCode, codeSize)
        val compressed = bitStream.finish()

        var offset = 0
        while (offset < compressed.size) {
            val chunk = minOf(255, compressed.size - offset)
            out.write(chunk)
            out.write(compressed, offset, chunk)
            offset += chunk
        }
        out.write(0x00) // block terminator
    }

    private class LzwBitPacker {
        private val bytes = ByteArrayOutputStream()
        private var currentByte = 0
        private var bitCount = 0

        fun writeBits(code: Int, length: Int) {
            var c = code
            var rem = length
            while (rem > 0) {
                currentByte = currentByte or ((c and 1) shl bitCount)
                bitCount++
                c = c ushr 1
                rem--
                if (bitCount == 8) {
                    bytes.write(currentByte)
                    currentByte = 0
                    bitCount = 0
                }
            }
        }

        fun finish(): ByteArray {
            if (bitCount > 0) {
                bytes.write(currentByte)
            }
            return bytes.toByteArray()
        }
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
