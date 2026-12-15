package com.example.data.local.audio

import com.example.data.model.AudioMetadataTags
import com.example.data.model.PcmAudioBuffer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

internal object AudioTagReadWriteEngine {

    fun writeWavPcm16(buffer: PcmAudioBuffer, outFile: File) {
        val n = buffer.frameCount
        val channels = 2
        val bitsPerSample = 16
        val byteRate = buffer.sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = n * blockAlign
        val chunkSize = 36 + dataSize

        FileOutputStream(outFile).use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(chunkSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(channels.toShort())
            header.putInt(buffer.sampleRate)
            header.putInt(byteRate)
            header.putShort(blockAlign.toShort())
            header.putShort(bitsPerSample.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)
            fos.write(header.array())

            val pcmBuf = ByteBuffer.allocate(4096 * blockAlign).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < n) {
                pcmBuf.clear()
                val end = min(n, i + 4096)
                for (k in i until end) {
                    pcmBuf.putShort((buffer.left[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                    pcmBuf.putShort((buffer.right[k].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                }
                fos.write(pcmBuf.array(), 0, pcmBuf.position())
                i = end
            }
            fos.flush()
        }
    }

    fun readWavPcm16(file: File): PcmAudioBuffer {
        RandomAccessFile(file, "r").use { raf ->
            val riff = ByteArray(12)
            raf.readFully(riff)
            if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF") {
                throw IllegalArgumentException("ملف WAV غير صالح")
            }
            var channels = 2
            var sampleRate = 44100
            var bitsPerSample = 16
            var dataBytes = ByteArray(0)

            while (raf.filePointer + 8 <= raf.length()) {
                val idBytes = ByteArray(4)
                raf.readFully(idBytes)
                val id = String(idBytes, Charsets.US_ASCII)
                val lenBuf = ByteArray(4)
                raf.readFully(lenBuf)
                val size = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
                if (size < 0 || raf.filePointer + size > raf.length() + 1) break
                when (id) {
                    "fmt " -> {
                        val fmt = ByteArray(size)
                        raf.readFully(fmt)
                        val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        bb.short
                        channels = bb.short.toInt().coerceIn(1, 2)
                        sampleRate = bb.int.coerceAtLeast(8000)
                        bb.int
                        bb.short
                        bitsPerSample = bb.short.toInt()
                    }
                    "data" -> {
                        dataBytes = ByteArray(size)
                        raf.readFully(dataBytes)
                        break
                    }
                    else -> raf.skipBytes(size)
                }
            }

            val bytesPerSample = max(1, bitsPerSample / 8)
            val frameSize = bytesPerSample * channels
            val frames = dataBytes.size / frameSize
            val left = FloatArray(frames)
            val right = FloatArray(frames)
            val sb = ByteBuffer.wrap(dataBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            for (f in 0 until frames) {
                val l = sb.get() / 32768f
                val r = if (channels >= 2) sb.get() / 32768f else l
                left[f] = l
                right[f] = r
            }
            return PcmAudioBuffer(left, right, sampleRate, channels)
        }
    }

    fun writeLosslessFlacFile(
        buffer: PcmAudioBuffer,
        outFile: File,
        tags: AudioMetadataTags = AudioMetadataTags(),
        coverJpeg: ByteArray? = null
    ) {
        val sr = buffer.sampleRate.coerceIn(8000, 96000)
        val totalSamples = buffer.frameCount.toLong()
        val blockSize = 4096

        val vorbisPayload = buildVorbisCommentBlock(tags)
        val picPayload = if (coverJpeg != null && coverJpeg.isNotEmpty()) buildFlacPictureBlock(coverJpeg) else null

        FileOutputStream(outFile).use { fos ->
            fos.write("fLaC".toByteArray(Charsets.US_ASCII))

            val streamInfoLast = vorbisPayload.isEmpty() && picPayload == null
            fos.write(if (streamInfoLast) 0x80 else 0x00)
            fos.write(0); fos.write(0); fos.write(34)

            val minFrameSize = blockSize * 4 + 16
            val si = ByteArray(34)
            si[0] = (blockSize ushr 8).toByte(); si[1] = (blockSize and 0xFF).toByte()
            si[2] = (blockSize ushr 8).toByte(); si[3] = (blockSize and 0xFF).toByte()
            si[4] = ((minFrameSize ushr 16) and 0xFF).toByte()
            si[5] = ((minFrameSize ushr 8) and 0xFF).toByte()
            si[6] = (minFrameSize and 0xFF).toByte()
            si[7] = si[4]; si[8] = si[5]; si[9] = si[6]
            val chMinus1 = 1
            val bpsMinus1 = 15
            si[10] = ((sr ushr 12) and 0xFF).toByte()
            si[11] = ((sr ushr 4) and 0xFF).toByte()
            si[12] = (((sr and 0x0F) shl 4) or (chMinus1 shl 1) or ((bpsMinus1 ushr 4) and 1)).toByte()
            si[13] = (((bpsMinus1 and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F)).toByte()
            si[14] = ((totalSamples ushr 24) and 0xFF).toByte()
            si[15] = ((totalSamples ushr 16) and 0xFF).toByte()
            si[16] = ((totalSamples ushr 8) and 0xFF).toByte()
            si[17] = (totalSamples and 0xFF).toByte()
            fos.write(si)

            if (vorbisPayload.isNotEmpty()) {
                val isLast = picPayload == null
                fos.write(if (isLast) 0x84 else 0x04)
                writeUInt24BE(fos, vorbisPayload.size)
                fos.write(vorbisPayload)
            }

            if (picPayload != null) {
                fos.write(0x86)
                writeUInt24BE(fos, picPayload.size)
                fos.write(picPayload)
            }

            val srCode = when (sr) {
                44100 -> 9
                48000 -> 10
                22050 -> 6
                16000 -> 5
                else -> 0
            }
            var frameNumber = 0L
            var offset = 0
            val n = buffer.frameCount
            while (offset < n) {
                val count = min(blockSize, n - offset)
                val frameOut = ByteArrayOutputStream(count * 4 + 24)
                frameOut.write(0xFF)
                frameOut.write(0xF8)
                val bsCode = if (count == 4096) 12 else 7
                frameOut.write((bsCode shl 4) or srCode)
                frameOut.write(0x18)
                writeUtf8CodedInt(frameOut, frameNumber)
                if (bsCode == 7) {
                    val bm1 = count - 1
                    frameOut.write((bm1 ushr 8) and 0xFF)
                    frameOut.write(bm1 and 0xFF)
                }
                val headerBytes = frameOut.toByteArray()
                val crc8 = computeFlacCrc8(headerBytes)
                frameOut.write(crc8)

                frameOut.write(0x02)
                for (k in 0 until count) {
                    val s = (buffer.left[offset + k].coerceIn(-1f, 1f) * 32767f).toInt().toShort().toInt()
                    frameOut.write((s ushr 8) and 0xFF)
                    frameOut.write(s and 0xFF)
                }
                frameOut.write(0x02)
                for (k in 0 until count) {
                    val s = (buffer.right[offset + k].coerceIn(-1f, 1f) * 32767f).toInt().toShort().toInt()
                    frameOut.write((s ushr 8) and 0xFF)
                    frameOut.write(s and 0xFF)
                }

                val bodyBytes = frameOut.toByteArray()
                val crc16 = computeFlacCrc16(bodyBytes)
                frameOut.write((crc16 ushr 8) and 0xFF)
                frameOut.write(crc16 and 0xFF)
                fos.write(frameOut.toByteArray())

                offset += count
                frameNumber++
            }
            fos.flush()
        }
    }

    fun prependId3v23Tag(mp3File: File, tags: AudioMetadataTags, coverJpeg: ByteArray? = null) {
        val frames = ByteArrayOutputStream()
        fun addTextFrame(frameId: String, value: String) {
            if (value.isBlank()) return
            val textBytes = value.toByteArray(Charsets.UTF_8)
            val payload = ByteArray(1 + textBytes.size)
            payload[0] = 0x03
            textBytes.copyInto(payload, 1)
            frames.write(frameId.toByteArray(Charsets.US_ASCII))
            writeIntBE(frames, payload.size)
            frames.write(0); frames.write(0)
            frames.write(payload)
        }
        addTextFrame("TIT2", tags.title)
        addTextFrame("TPE1", tags.artist)
        addTextFrame("TALB", tags.album)
        addTextFrame("TCON", tags.genre)
        addTextFrame("TYER", tags.year)

        if (coverJpeg != null && coverJpeg.isNotEmpty()) {
            val apic = ByteArrayOutputStream()
            apic.write(0x00)
            apic.write("image/jpeg".toByteArray(Charsets.US_ASCII))
            apic.write(0x00)
            apic.write(0x03)
            apic.write(0x00)
            apic.write(coverJpeg)
            val apicBytes = apic.toByteArray()
            frames.write("APIC".toByteArray(Charsets.US_ASCII))
            writeIntBE(frames, apicBytes.size)
            frames.write(0); frames.write(0)
            frames.write(apicBytes)
        }

        val framesArr = frames.toByteArray()
        if (framesArr.isEmpty()) return

        val origBytes = mp3File.readBytes()
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte(); header[1] = 'D'.code.toByte(); header[2] = '3'.code.toByte()
        header[3] = 3
        header[4] = 0
        header[5] = 0
        val sz = framesArr.size
        header[6] = ((sz ushr 21) and 0x7F).toByte()
        header[7] = ((sz ushr 14) and 0x7F).toByte()
        header[8] = ((sz ushr 7) and 0x7F).toByte()
        header[9] = (sz and 0x7F).toByte()

        FileOutputStream(mp3File).use { fos ->
            fos.write(header)
            fos.write(framesArr)
            fos.write(origBytes)
        }
    }

    private fun buildVorbisCommentBlock(tags: AudioMetadataTags): ByteArray {
        val entries = buildList {
            if (tags.title.isNotBlank()) add("TITLE=${tags.title}")
            if (tags.artist.isNotBlank()) add("ARTIST=${tags.artist}")
            if (tags.album.isNotBlank()) add("ALBUM=${tags.album}")
            if (tags.genre.isNotBlank()) add("GENRE=${tags.genre}")
            if (tags.year.isNotBlank()) add("DATE=${tags.year}")
            if (tags.comment.isNotBlank()) add("COMMENT=${tags.comment}")
        }
        if (entries.isEmpty()) return ByteArray(0)
        val baos = ByteArrayOutputStream()
        val vendor = "Vidyohatek Audio Studio".toByteArray(Charsets.UTF_8)
        writeIntLE(baos, vendor.size)
        baos.write(vendor)
        writeIntLE(baos, entries.size)
        entries.forEach { e ->
            val b = e.toByteArray(Charsets.UTF_8)
            writeIntLE(baos, b.size)
            baos.write(b)
        }
        return baos.toByteArray()
    }

    private fun buildFlacPictureBlock(jpeg: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        writeIntBE(baos, 3)
        val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
        writeIntBE(baos, mime.size)
        baos.write(mime)
        writeIntBE(baos, 0)
        writeIntBE(baos, 400); writeIntBE(baos, 400); writeIntBE(baos, 24); writeIntBE(baos, 0)
        writeIntBE(baos, jpeg.size)
        baos.write(jpeg)
        return baos.toByteArray()
    }

    private fun writeUInt24BE(out: FileOutputStream, v: Int) {
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeIntBE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeUtf8CodedInt(out: ByteArrayOutputStream, value: Long) {
        if (value < 0x80) {
            out.write(value.toInt())
        } else if (value < 0x800) {
            out.write(0xC0 or (value ushr 6).toInt())
            out.write(0x80 or (value and 0x3F).toInt())
        } else {
            out.write(0xE0 or ((value ushr 12).toInt() and 0x0F))
            out.write(0x80 or ((value ushr 6).toInt() and 0x3F))
            out.write(0x80 or (value and 0x3F).toInt())
        }
    }

    private fun computeFlacCrc8(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (i in 0 until 8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc
    }

    private fun computeFlacCrc16(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (i in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return crc
    }
}
