package com.example.data.stage9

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
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.data.stage8.LosslessOperationOutput
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * Enhanced GIF89a writer with optional Floyd-Steinberg error-diffusion dithering across
 * the 256-entry palette (216 RGB cube + 40 grayscale shades).
 */
object AdvancedGifWriter {

    private val paletteR = IntArray(256)
    private val paletteG = IntArray(256)
    private val paletteB = IntArray(256)

    init {
        var idx = 0
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    paletteR[idx] = r * 51
                    paletteG[idx] = g * 51
                    paletteB[idx] = b * 51
                    idx++
                }
            }
        }
        for (i in 216 until 256) {
            val v = ((i - 216) * 255) / 39
            paletteR[i] = v
            paletteG[i] = v
            paletteB[i] = v
        }
    }

    fun writeAnimatedGif(
        frames: List<Bitmap>,
        delayCentis: Int,
        out: OutputStream,
        floydSteinbergDither: Boolean = true
    ) {
        if (frames.isEmpty()) return
        val w = frames.first().width
        val h = frames.first().height

        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShortLE(out, w)
        writeShortLE(out, h)
        out.write(0xF7) // GCT enabled, 8-bit, 256 colors
        out.write(0x00)
        out.write(0x00)

        for (i in 0 until 256) {
            out.write(paletteR[i])
            out.write(paletteG[i])
            out.write(paletteB[i])
        }

        // Netscape 2.0 infinite loop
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
            if (scaled !== frame) scaled.recycle()

            if (floydSteinbergDither) {
                quantizeFloydSteinberg(pixels, indexed, w, h)
            } else {
                for (i in pixels.indices) {
                    val c = pixels[i]
                    indexed[i] = nearestPaletteIndex(Color.red(c), Color.green(c), Color.blue(c)).toByte()
                }
            }

            out.write(0x21); out.write(0xF9); out.write(0x04)
            out.write(0x04)
            writeShortLE(out, delayCentis.coerceIn(3, 500))
            out.write(0x00); out.write(0x00)

            out.write(0x2C)
            writeShortLE(out, 0); writeShortLE(out, 0)
            writeShortLE(out, w); writeShortLE(out, h)
            out.write(0x00)

            writeLzwImageData(indexed, out)
        }

        out.write(0x3B)
        out.flush()
    }

    private fun quantizeFloydSteinberg(pixels: IntArray, outIndices: ByteArray, w: Int, h: Int) {
        val rf = FloatArray(w * h)
        val gf = FloatArray(w * h)
        val bf = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            rf[i] = Color.red(c).toFloat()
            gf[i] = Color.green(c).toFloat()
            bf[i] = Color.blue(c).toFloat()
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val oldR = rf[i].toInt().coerceIn(0, 255)
                val oldG = gf[i].toInt().coerceIn(0, 255)
                val oldB = bf[i].toInt().coerceIn(0, 255)

                val pIdx = nearestPaletteIndex(oldR, oldG, oldB)
                outIndices[i] = pIdx.toByte()

                val errR = (oldR - paletteR[pIdx]).toFloat()
                val errG = (oldG - paletteG[pIdx]).toFloat()
                val errB = (oldB - paletteB[pIdx]).toFloat()

                fun addError(nx: Int, ny: Int, weight: Float) {
                    if (nx in 0 until w && ny in 0 until h) {
                        val ni = ny * w + nx
                        rf[ni] += errR * weight
                        gf[ni] += errG * weight
                        bf[ni] += errB * weight
                    }
                }
                addError(x + 1, y, 7f / 16f)
                addError(x - 1, y + 1, 3f / 16f)
                addError(x, y + 1, 5f / 16f)
                addError(x + 1, y + 1, 1f / 16f)
            }
        }
    }

    private fun nearestPaletteIndex(r: Int, g: Int, b: Int): Int {
        // Fast color cube check vs grayscale strip check
        val rc = (r + 25) / 51
        val gc = (g + 25) / 51
        val bc = (b + 25) / 51
        val cubeIdx = rc * 36 + gc * 6 + bc
        val grayDiff = abs(r - g) + abs(g - b)
        if (grayDiff < 16) {
            val lum = (r + g + b) / 3
            val gIdx = 216 + ((lum * 39 + 127) / 255).coerceIn(0, 39)
            val dCube = (r - paletteR[cubeIdx]) * (r - paletteR[cubeIdx]) +
                (g - paletteG[cubeIdx]) * (g - paletteG[cubeIdx]) +
                (b - paletteB[cubeIdx]) * (b - paletteB[cubeIdx])
            val dGray = (r - paletteR[gIdx]) * (r - paletteR[gIdx]) +
                (g - paletteG[gIdx]) * (g - paletteG[gIdx]) +
                (b - paletteB[gIdx]) * (b - paletteB[gIdx])
            if (dGray < dCube) return gIdx
        }
        return cubeIdx.coerceIn(0, 215)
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
                    if (nextCode >= (1 shl codeSize) && codeSize < 12) codeSize++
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
        out.write(0x00)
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
            if (bitCount > 0) bytes.write(currentByte)
            return bytes.toByteArray()
        }
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}

/**
 * Pure-Kotlin standard RIFF Animated WebP container writer (`VP8X` + `ANIM` + `ANMF`)
 * compatible with WhatsApp & Telegram 512x512 Animated Stickers.
 */
object SimpleAnimatedWebpWriter {

    /**
     * Wraps pre-encoded single-frame WebP payloads (`stillWebpFrames`: each a complete `RIFF....WEBP` byte array)
     * into a standard Animated WebP container stream.
     */
    fun writeAnimatedWebpFromEncodedFrames(
        stillWebpFrames: List<ByteArray>,
        width: Int,
        height: Int,
        frameDurationMs: Int,
        out: OutputStream
    ) {
        if (stillWebpFrames.isEmpty()) return
        val extracted = stillWebpFrames.mapNotNull { extractBitstreamChunks(it) }
        if (extracted.isEmpty()) throw IllegalStateException("لم يتم استخراج بيانات WebP صالحة للإطارات")

        val hasAlpha = extracted.any { it.containsAlpha }
        val body = ByteArrayOutputStream()

        // 1. VP8X Extended WebP Header (10 bytes payload)
        body.write("VP8X".toByteArray(Charsets.US_ASCII))
        writeIntLE(body, 10)
        val flags = 0x02 or (if (hasAlpha) 0x10 else 0x00) // Bit 1 = Animation, Bit 4 = Alpha
        body.write(flags)
        body.write(0); body.write(0); body.write(0)
        writeUInt24LE(body, (width - 1).coerceAtLeast(0))
        writeUInt24LE(body, (height - 1).coerceAtLeast(0))

        // 2. ANIM Global Animation Parameters (6 bytes payload)
        body.write("ANIM".toByteArray(Charsets.US_ASCII))
        writeIntLE(body, 6)
        writeIntLE(body, 0x00000000) // Transparent black canvas background ARGB
        writeShortLE(body, 0) // Loop infinitely

        // 3. ANMF per frame (16-byte frame header + frame chunk payloads)
        val dur = frameDurationMs.coerceIn(20, 10_000)
        for (frameData in extracted) {
            val anmfPayload = ByteArrayOutputStream()
            writeUInt24LE(anmfPayload, 0) // Frame X / 2
            writeUInt24LE(anmfPayload, 0) // Frame Y / 2
            writeUInt24LE(anmfPayload, (width - 1).coerceAtLeast(0))
            writeUInt24LE(anmfPayload, (height - 1).coerceAtLeast(0))
            writeUInt24LE(anmfPayload, dur)
            anmfPayload.write(0x03) // Dispose to background (bit0=1) + Do not blend (bit1=1)
            anmfPayload.write(frameData.payloadBytes)

            val anmfBytes = anmfPayload.toByteArray()
            body.write("ANMF".toByteArray(Charsets.US_ASCII))
            writeIntLE(body, anmfBytes.size)
            body.write(anmfBytes)
            if (anmfBytes.size % 2 != 0) body.write(0x00) // RIFF even-byte padding
        }

        val bodyBytes = body.toByteArray()
        // Outer RIFF header: 4 bytes "WEBP" + bodyBytes.size
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(out, 4 + bodyBytes.size)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    internal data class ExtractedFrameChunks(val payloadBytes: ByteArray, val containsAlpha: Boolean)

    internal fun extractBitstreamChunks(stillWebp: ByteArray): ExtractedFrameChunks? {
        if (stillWebp.size < 16) return null
        if (String(stillWebp, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(stillWebp, 8, 4, Charsets.US_ASCII) != "WEBP"
        ) return null

        val out = ByteArrayOutputStream()
        var hasAlpha = false
        var pos = 12
        while (pos + 8 <= stillWebp.size) {
            val fourCc = String(stillWebp, pos, 4, Charsets.US_ASCII)
            val chunkSize = (stillWebp[pos + 4].toInt() and 0xFF) or
                ((stillWebp[pos + 5].toInt() and 0xFF) shl 8) or
                ((stillWebp[pos + 6].toInt() and 0xFF) shl 16) or
                ((stillWebp[pos + 7].toInt() and 0xFF) shl 24)
            val paddedSize = chunkSize + (chunkSize and 1)
            if (chunkSize < 0 || pos + 8 + chunkSize > stillWebp.size) break

            if (fourCc == "ALPH" || fourCc == "VP8 " || fourCc == "VP8L") {
                if (fourCc == "ALPH" || fourCc == "VP8L") hasAlpha = true
                val totalLen = min(stillWebp.size - pos, 8 + paddedSize)
                out.write(stillWebp, pos, totalLen)
                if (chunkSize % 2 != 0 && 8 + paddedSize > stillWebp.size - pos) {
                    out.write(0x00)
                }
            }
            pos += 8 + paddedSize
        }
        val bytes = out.toByteArray()
        return if (bytes.isEmpty()) null else ExtractedFrameChunks(bytes, hasAlpha)
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeUInt24LE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
    }

    private fun writeIntLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }
}

class GifWebpAndThumbnailEngine(private val context: Context) {

    /**
     * Advanced GIF Exporter supporting speed multiplier, reverse playback, FPS, resolution,
     * and Floyd-Steinberg error-diffusion dithering.
     */
    suspend fun exportAdvancedGif(
        sourceUriString: String,
        config: GifExportConfig,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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

    /**
     * WhatsApp & Telegram 512x512 Animated WebP Sticker Exporter.
     * Automatically enforces WhatsApp <500KB sticker budget by stepping WebP quality if needed.
     */
    suspend fun exportAnimatedWebpSticker(
        sourceUriString: String,
        spec: AnimatedWebpStickerSpec,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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

    /**
     * Renders a crisp 16:9 (1280x720) YouTube/Social Thumbnail supporting Standard, Split Screen,
     * and Smartphone Device Mockup templates with Arabic typography, outline/shadow, badge, and QR.
     */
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
                // Draw glowing accent radial circle + realistic smartphone bezel on left half
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (spec.accentColorInt and 0x00FFFFFF) or 0x44000000
                }
                canvas.drawCircle(w * 0.25f, h * 0.52f, 270f, glow)
                val phoneOuter = RectF(130f, 55f, 455f, 665f)
                val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = spec.accentColorInt
                    setStyle(Paint.Style.STROKE)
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

                // Camera notch pill
                canvas.drawRoundRect(RectF(phoneOuter.centerX() - 38f, phoneOuter.top + 26f, phoneOuter.centerX() + 38f, phoneOuter.top + 40f), 7f, 7f, bezelPaint)
            }
        }

        // Accent border frame
        val frameStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.accentColorInt
            setStyle(Paint.Style.STROKE)
            strokeWidth = 10f
        }
        canvas.drawRect(5f, 5f, w - 5f, h - 5f, frameStroke)

        val fontRes = if (spec.useCairoFont) R.font.cairo else R.font.tajawal
        val typeface = runCatching { ResourcesCompat.getFont(context, fontRes) }.getOrNull() ?: Typeface.DEFAULT_BOLD

        // Top badge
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

        // Headline & subheadline on right side (or bottom in split mode)
        val textWidth = if (spec.layoutMode == ThumbnailLayoutMode.PHONE_MOCKUP) 680 else 760
        val textLeft = if (spec.layoutMode == ThumbnailLayoutMode.PHONE_MOCKUP) 530f else (w - textWidth - 52f)
        val headlineTop = if (spec.layoutMode == ThumbnailLayoutMode.SPLIT_SCREEN) 435f else 175f

        val strokeTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF05080F.toInt()
            textSize = 68f
            this.typeface = typeface
            setStyle(Paint.Style.STROKE)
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

        // Optional ZXing QR code badge at bottom-left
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

    suspend fun saveThumbnailPng(bitmap: Bitmap, baseName: String = "Thumb16x9", saveFolderUri: String = ""): Result<LosslessOperationOutput> =
        withContext(Dispatchers.IO) {
            runCatching {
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
