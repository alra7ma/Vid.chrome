package com.example.data.local.stage9

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.min

/**
 * Pure-Kotlin standard RIFF Animated WebP container writer (`VP8X` + `ANIM` + `ANMF`)
 * compatible with WhatsApp & Telegram 512x512 Animated Stickers.
 */
object SimpleAnimatedWebpWriter {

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

        body.write("VP8X".toByteArray(Charsets.US_ASCII))
        writeIntLE(body, 10)
        val flags = 0x02 or (if (hasAlpha) 0x10 else 0x00)
        body.write(flags)
        body.write(0); body.write(0); body.write(0)
        writeUInt24LE(body, (width - 1).coerceAtLeast(0))
        writeUInt24LE(body, (height - 1).coerceAtLeast(0))

        body.write("ANIM".toByteArray(Charsets.US_ASCII))
        writeIntLE(body, 6)
        writeIntLE(body, 0x00000000)
        writeShortLE(body, 0)

        val dur = frameDurationMs.coerceIn(20, 10_000)
        for (frameData in extracted) {
            val anmfPayload = ByteArrayOutputStream()
            writeUInt24LE(anmfPayload, 0)
            writeUInt24LE(anmfPayload, 0)
            writeUInt24LE(anmfPayload, (width - 1).coerceAtLeast(0))
            writeUInt24LE(anmfPayload, (height - 1).coerceAtLeast(0))
            writeUInt24LE(anmfPayload, dur)
            anmfPayload.write(0x03)
            anmfPayload.write(frameData.payloadBytes)

            val anmfBytes = anmfPayload.toByteArray()
            body.write("ANMF".toByteArray(Charsets.US_ASCII))
            writeIntLE(body, anmfBytes.size)
            body.write(anmfBytes)
            if (anmfBytes.size % 2 != 0) body.write(0x00)
        }

        val bodyBytes = body.toByteArray()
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
