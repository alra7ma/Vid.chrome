package com.example.data.local.stage8

import com.example.data.model.FastStartResult
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure-Kotlin ISO BMFF (MP4/MOV) Fast-Start relocator:
 * Moves `moov` atom before `mdat` and updates all `stco` (32-bit) and `co64` (64-bit)
 * chunk offset entries inside `moov` so instant progressive streaming works immediately.
 */
object Mp4FastStartRelocator {

    private data class TopBox(
        val type: String,
        val offset: Long,
        val size: Long,
        val headerSize: Int
    )

    private val CONTAINER_ATOMS = setOf(
        "moov", "trak", "edts", "mdia", "minf", "dinf", "stbl", "mvex", "udta"
    )

    fun relocateMoovToFront(inputFile: File, outputFile: File): FastStartResult {
        val boxes = readTopLevelBoxes(inputFile)
        val moov = boxes.firstOrNull { it.type == "moov" }
            ?: throw IllegalStateException("ملف MP4 لا يحتوي على ذرة moov صالحة")
        val mdat = boxes.firstOrNull { it.type == "mdat" }

        if (mdat == null || moov.offset < mdat.offset) {
            if (inputFile.absolutePath != outputFile.absolutePath) {
                inputFile.copyTo(outputFile, overwrite = true)
            }
            return FastStartResult(
                relocated = false,
                moovSizeBytes = moov.size.toInt(),
                updatedChunkOffsetsCount = 0
            )
        }

        val moovBytes = ByteArray(moov.size.toInt())
        RandomAccessFile(inputFile, "r").use { raf ->
            raf.seek(moov.offset)
            raf.readFully(moovBytes)
        }

        val shiftDelta = moov.size
        val patchedCount = patchMoovChunkOffsetsInPlace(moovBytes, 0, moovBytes.size, shiftDelta)

        RandomAccessFile(inputFile, "r").use { raf ->
            FileOutputStream(outputFile).use { out ->
                val buf = ByteArray(64 * 1024)
                var moovWritten = false
                for (box in boxes) {
                    if (box.type == "moov") continue
                    if (!moovWritten && box.offset >= mdat.offset) {
                        out.write(moovBytes)
                        moovWritten = true
                    }
                    copyRange(raf, out, box.offset, box.size, buf)
                }
                if (!moovWritten) {
                    out.write(moovBytes)
                }
                out.flush()
            }
        }

        return FastStartResult(
            relocated = true,
            moovSizeBytes = moovBytes.size,
            updatedChunkOffsetsCount = patchedCount
        )
    }

    private fun readTopLevelBoxes(file: File): List<TopBox> {
        val boxes = mutableListOf<TopBox>()
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8 <= len) {
                raf.seek(pos)
                raf.readFully(hdr, 0, 8)
                val size32 = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val type = String(hdr, 4, 4, Charsets.US_ASCII)
                val (boxSize, hdrSize) = when (size32) {
                    0L -> (len - pos) to 8
                    1L -> {
                        if (pos + 16 > len) break
                        raf.readFully(hdr, 8, 8)
                        val size64 = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                        size64 to 16
                    }
                    else -> size32 to 8
                }
                if (boxSize < hdrSize || pos + boxSize > len) break
                boxes += TopBox(type, pos, boxSize, hdrSize)
                pos += boxSize
            }
        }
        return boxes
    }

    private fun patchMoovChunkOffsetsInPlace(
        data: ByteArray,
        start: Int,
        end: Int,
        delta: Long
    ): Int {
        var pos = start
        var updated = 0
        while (pos + 8 <= end) {
            val size32 = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(data, pos + 4, 4, Charsets.US_ASCII)
            val (boxSize, hdrSize) = if (size32 == 1L && pos + 16 <= end) {
                ByteBuffer.wrap(data, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long.toInt() to 16
            } else {
                size32.toInt() to 8
            }
            if (boxSize < hdrSize || pos + boxSize > end) break
            val payloadStart = pos + hdrSize
            val payloadEnd = pos + boxSize

            when (type) {
                "stco" -> {
                    if (payloadStart + 8 <= payloadEnd) {
                        val count = ByteBuffer.wrap(data, payloadStart + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                        var entryPos = payloadStart + 8
                        for (i in 0 until count) {
                            if (entryPos + 4 > payloadEnd) break
                            val oldOff = ByteBuffer.wrap(data, entryPos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            val newOff = (oldOff + delta).toInt()
                            ByteBuffer.wrap(data, entryPos, 4).order(ByteOrder.BIG_ENDIAN).putInt(newOff)
                            entryPos += 4
                            updated++
                        }
                    }
                }
                "co64" -> {
                    if (payloadStart + 8 <= payloadEnd) {
                        val count = ByteBuffer.wrap(data, payloadStart + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                        var entryPos = payloadStart + 8
                        for (i in 0 until count) {
                            if (entryPos + 8 > payloadEnd) break
                            val oldOff = ByteBuffer.wrap(data, entryPos, 8).order(ByteOrder.BIG_ENDIAN).long
                            ByteBuffer.wrap(data, entryPos, 8).order(ByteOrder.BIG_ENDIAN).putLong(oldOff + delta)
                            entryPos += 8
                            updated++
                        }
                    }
                }
                in CONTAINER_ATOMS -> {
                    updated += patchMoovChunkOffsetsInPlace(data, payloadStart, payloadEnd, delta)
                }
            }
            pos += boxSize
        }
        return updated
    }

    private fun copyRange(
        raf: RandomAccessFile,
        out: FileOutputStream,
        offset: Long,
        length: Long,
        buf: ByteArray
    ) {
        raf.seek(offset)
        var remaining = length
        while (remaining > 0) {
            val toRead = min(remaining, buf.size.toLong()).toInt()
            val read = raf.read(buf, 0, toRead)
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
    }
}
