package com.example.data.local.stage9

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.abs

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
        out.write(0xF7)
        out.write(0x00)
        out.write(0x00)

        for (i in 0 until 256) {
            out.write(paletteR[i])
            out.write(paletteG[i])
            out.write(paletteB[i])
        }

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
