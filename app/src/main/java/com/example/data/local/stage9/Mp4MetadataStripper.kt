package com.example.data.local.stage9

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure-Kotlin ISO-BMFF (MP4/MOV) privacy metadata stripper.
 * Strips top-level `udta`/`meta`/`uuid` atoms and nested `udta`/`meta` atoms inside `moov`/`trak`,
 * while updating `stco`/`co64` chunk offsets when byte positions change before `mdat`.
 */
object Mp4MetadataStripper {

    private val STRIP_TOP_BOXES = setOf("udta", "meta", "uuid")
    private val STRIP_CHILD_BOXES = setOf("udta", "meta", "uuid")
    private val CONTAINER_PATCH_ATOMS = setOf("moov", "trak", "edts", "mdia", "minf", "dinf", "stbl", "mvex")

    data class BoxSlice(val type: String, val offset: Long, val size: Long, val headerSize: Int)

    fun readTopBoxes(file: File): List<BoxSlice> {
        val list = mutableListOf<BoxSlice>()
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8 <= len) {
                raf.seek(pos)
                raf.readFully(hdr, 0, 8)
                val size32 = ByteBuffer.wrap(hdr, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val type = String(hdr, 4, 4, Charsets.US_ASCII)
                val (size, hdrSize) = when (size32) {
                    0L -> (len - pos) to 8
                    1L -> {
                        if (pos + 16 > len) break
                        raf.readFully(hdr, 8, 8)
                        ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long to 16
                    }
                    else -> size32 to 8
                }
                if (size < hdrSize || pos + size > len) break
                list += BoxSlice(type, pos, size, hdrSize)
                pos += size
            }
        }
        return list
    }

    fun stripPrivacyAtoms(inputFile: File, outputFile: File): List<String> {
        val boxes = readTopBoxes(inputFile)
        val removed = mutableListOf<String>()
        val mdat = boxes.firstOrNull { it.type == "mdat" }
        val moov = boxes.firstOrNull { it.type == "moov" }

        val cleanedMoov: ByteArray? = if (moov != null) {
            val rawMoov = ByteArray(moov.size.toInt())
            RandomAccessFile(inputFile, "r").use { raf ->
                raf.seek(moov.offset)
                raf.readFully(rawMoov)
            }
            val (filteredMoov, nestedRemoved) = filterContainerChildren(rawMoov, moov.headerSize, rawMoov.size, STRIP_CHILD_BOXES)
            removed += nestedRemoved
            filteredMoov
        } else null

        val droppedBeforeMdatBytes = boxes
            .filter { mdat != null && it.offset < mdat.offset && it.type in STRIP_TOP_BOXES }
            .sumOf { it.size }
        val moovDeltaBeforeMdat = if (moov != null && mdat != null && moov.offset < mdat.offset && cleanedMoov != null) {
            cleanedMoov.size.toLong() - moov.size
        } else 0L

        val chunkDelta = -droppedBeforeMdatBytes + moovDeltaBeforeMdat
        if (cleanedMoov != null && chunkDelta != 0L) {
            patchChunkOffsets(cleanedMoov, 8, cleanedMoov.size, chunkDelta)
        }

        RandomAccessFile(inputFile, "r").use { raf ->
            FileOutputStream(outputFile).use { out ->
                val buf = ByteArray(32 * 1024)
                for (box in boxes) {
                    if (box.type in STRIP_TOP_BOXES) {
                        removed += box.type
                        continue
                    }
                    if (box.type == "moov" && cleanedMoov != null) {
                        out.write(cleanedMoov)
                        continue
                    }
                    raf.seek(box.offset)
                    var rem = box.size
                    while (rem > 0) {
                        val toRead = min(rem, buf.size.toLong()).toInt()
                        val read = raf.read(buf, 0, toRead)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        rem -= read
                    }
                }
                out.flush()
            }
        }
        return removed.distinct()
    }

    private fun filterContainerChildren(
        parentBytes: ByteArray,
        hdrSize: Int,
        end: Int,
        dropTypes: Set<String>
    ): Pair<ByteArray, List<String>> {
        val parentType = String(parentBytes, 4, 4, Charsets.US_ASCII)
        val out = ByteArrayOutputStream()
        out.write(parentBytes, 0, hdrSize)
        val removed = mutableListOf<String>()
        var pos = hdrSize
        while (pos + 8 <= end) {
            val sz32 = ByteBuffer.wrap(parentBytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(parentBytes, pos + 4, 4, Charsets.US_ASCII)
            val (boxSize, childHdr) = if (sz32 == 1L && pos + 16 <= end) {
                ByteBuffer.wrap(parentBytes, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long.toInt() to 16
            } else sz32.toInt() to 8
            if (boxSize < childHdr || pos + boxSize > end) break

            if (type in dropTypes) {
                removed += "$parentType/$type"
            } else if (type == "trak") {
                val slice = parentBytes.copyOfRange(pos, pos + boxSize)
                val (cleanedChild, childRemoved) = filterContainerChildren(slice, childHdr, slice.size, dropTypes)
                removed += childRemoved
                out.write(cleanedChild)
            } else {
                out.write(parentBytes, pos, boxSize)
            }
            pos += boxSize
        }
        val result = out.toByteArray()
        ByteBuffer.wrap(result, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(result.size)
        return result to removed
    }

    private fun patchChunkOffsets(data: ByteArray, start: Int, end: Int, delta: Long) {
        var pos = start
        while (pos + 8 <= end) {
            val sz32 = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(data, pos + 4, 4, Charsets.US_ASCII)
            val (boxSize, hdrSize) = if (sz32 == 1L && pos + 16 <= end) {
                ByteBuffer.wrap(data, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long.toInt() to 16
            } else sz32.toInt() to 8
            if (boxSize < hdrSize || pos + boxSize > end) break
            val pStart = pos + hdrSize
            val pEnd = pos + boxSize
            when (type) {
                "stco" -> {
                    if (pStart + 8 <= pEnd) {
                        val count = ByteBuffer.wrap(data, pStart + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                        var ePos = pStart + 8
                        for (i in 0 until count) {
                            if (ePos + 4 > pEnd) break
                            val oldOff = ByteBuffer.wrap(data, ePos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            ByteBuffer.wrap(data, ePos, 4).order(ByteOrder.BIG_ENDIAN).putInt((oldOff + delta).toInt())
                            ePos += 4
                        }
                    }
                }
                "co64" -> {
                    if (pStart + 8 <= pEnd) {
                        val count = ByteBuffer.wrap(data, pStart + 4, 4).order(ByteOrder.BIG_ENDIAN).int
                        var ePos = pStart + 8
                        for (i in 0 until count) {
                            if (ePos + 8 > pEnd) break
                            val oldOff = ByteBuffer.wrap(data, ePos, 8).order(ByteOrder.BIG_ENDIAN).long
                            ByteBuffer.wrap(data, ePos, 8).order(ByteOrder.BIG_ENDIAN).putLong(oldOff + delta)
                            ePos += 8
                        }
                    }
                }
                in CONTAINER_PATCH_ATOMS -> patchChunkOffsets(data, pStart, pEnd, delta)
            }
            pos += boxSize
        }
    }
}
