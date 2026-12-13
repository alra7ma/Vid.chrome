package com.example.data.audio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

data class EncodedAudioOutput(
    val uriString: String,
    val fileName: String,
    val format: AudioExportFormat,
    val sizeBytes: Long,
    val durationMs: Long,
    val usedNativeFallbackNote: String? = null
)

class AudioCodecAndTagEngine(private val context: Context) {

    /**
     * Decodes any audio or video Uri into stereo/mono floating-point PCM buffer (-1f..1f).
     */
    suspend fun decodeUriToPcm(
        uriString: String,
        maxDurationMs: Long = 240_000L
    ): Result<PcmAudioBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = MediaEdgeCaseGuards.validateReadableMediaUri(context, uriString).getOrThrow()
            // Fast path for local WAV file URI
            if (uri.scheme == "file" && uri.path?.endsWith(".wav", true) == true) {
                val f = File(uri.path!!)
                if (f.exists()) return@runCatching readWavPcm16(f)
            }

            // Copy content:// WAV if RIFF header detected
            if (uri.scheme == "content") {
                val firstBytes = ByteArray(12)
                val readHeader = context.contentResolver.openInputStream(uri)?.use { it.read(firstBytes) } ?: 0
                if (readHeader == 12 &&
                    String(firstBytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(firstBytes, 8, 4, Charsets.US_ASCII) == "WAVE"
                ) {
                    val tmpWav = File(context.cacheDir, "dec_wav_${System.currentTimeMillis()}.wav")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            tmpWav.outputStream().use { out -> inp.copyTo(out) }
                        }
                        return@runCatching readWavPcm16(tmpWav)
                    } finally {
                        tmpWav.delete()
                    }
                }
            }

            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                var audioIdx = -1
                var audioFmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioIdx = i
                        audioFmt = fmt
                        break
                    }
                }
                if (audioIdx < 0 || audioFmt == null) {
                    throw IllegalStateException("الملف المختار لا يحتوي على مسار صوتي صالح")
                }

                extractor.selectTrack(audioIdx)
                val mime = audioFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val initialSr = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(audioFmt, MediaFormat.KEY_SAMPLE_RATE, 44100)
                var currentSr = initialSr
                var currentCh = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(audioFmt, MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 2)

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(audioFmt, null, null, 0)
                codec.start()

                val leftChunks = ArrayList<FloatArray>()
                val rightChunks = ArrayList<FloatArray>()
                var totalFrames = 0
                val maxFrames = ((maxDurationMs * initialSr) / 1000L).toInt().coerceAtLeast(initialSr * 10)
                val info = MediaCodec.BufferInfo()
                var inDone = false
                var outDone = false

                while (!outDone && totalFrames < maxFrames) {
                    if (!inDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)
                            if (buf != null) {
                                val readSize = extractor.readSampleData(buf, 0)
                                if (readSize < 0 || extractor.sampleTime > maxDurationMs * 1_000L) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, readSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val newFmt = codec.outputFormat
                        currentSr = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(newFmt, MediaFormat.KEY_SAMPLE_RATE, currentSr)
                        currentCh = com.example.core.util.MediaCodecCompatUtils.getIntOrDefault(newFmt, MediaFormat.KEY_CHANNEL_COUNT, currentCh).coerceIn(1, 8)
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val shorts = ShortArray(shortBuf.remaining())
                            shortBuf.get(shorts)
                            val ch = currentCh.coerceAtLeast(1)
                            val frames = shorts.size / ch
                            if (frames > 0) {
                                val cL = FloatArray(frames)
                                val cR = FloatArray(frames)
                                for (f in 0 until frames) {
                                    val base = f * ch
                                    cL[f] = shorts[base] / 32768f
                                    cR[f] = if (ch >= 2) shorts[base + 1] / 32768f else cL[f]
                                }
                                leftChunks += cL
                                rightChunks += cR
                                totalFrames += frames
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outDone = true
                        }
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                        break
                    }
                }

                if (totalFrames == 0) {
                    throw IllegalStateException("تعذر فك ترميز عينات الصوت من الملف")
                }

                val outL = FloatArray(totalFrames)
                val outR = FloatArray(totalFrames)
                var offset = 0
                for (i in leftChunks.indices) {
                    val l = leftChunks[i]
                    val r = rightChunks[i]
                    l.copyInto(outL, offset)
                    r.copyInto(outR, offset)
                    offset += l.size
                }
                PcmAudioBuffer(outL, outR, currentSr, min(2, currentCh))
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }
    }

    /**
     * Encodes [buffer] into MP3, M4A/AAC, WAV, OGG, or FLAC with custom SampleRate, Bitrate,
     * ID3 / Vorbis tags & Cover Art, then saves to SAF or MediaStore (Music or Ringtones).
     */
    suspend fun encodeAndSaveAudio(
        buffer: PcmAudioBuffer,
        baseName: String,
        format: AudioExportFormat,
        bitrateOption: AudioBitrateOption,
        sampleRateOption: AudioSampleRateOption,
        tags: AudioMetadataTags = AudioMetadataTags(),
        isRingtone: Boolean = false,
        saveFolderUri: String = ""
    ): Result<EncodedAudioOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val resampled = AudioDspProcessor.resampleBuffer(buffer, sampleRateOption.hz)
            val estWavBytes = resampled.frameCount.toLong() * 4L
            val spaceCheck = StoragePreflightGuard.checkSpace(
                targetDir = context.cacheDir,
                estimatedOutputBytes = estWavBytes.coerceAtLeast(16L * 1024L * 1024L),
                minSafetyMarginMb = 32
            )
            if (spaceCheck is StorageCheckResult.Insufficient) {
                throw IllegalStateException(spaceCheck.messageAr)
            }
            val safeBase = baseName.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_").ifBlank {
                "Vidyohatek_Audio_${System.currentTimeMillis()}"
            }
            val workDir = File(context.cacheDir, "audio_enc_${System.currentTimeMillis()}").apply { mkdirs() }

            try {
                val coverBytes = loadCoverArtJpegBytes(tags.coverArtUri)
                var actualFormat = format
                var note: String? = null
                val outFile: File

                when (format) {
                    AudioExportFormat.WAV -> {
                        outFile = File(workDir, "$safeBase.wav")
                        writeWavPcm16(resampled, outFile)
                    }
                    AudioExportFormat.FLAC -> {
                        outFile = File(workDir, "$safeBase.flac")
                        writeLosslessFlacFile(resampled, outFile, tags, coverBytes)
                    }
                    AudioExportFormat.M4A_AAC -> {
                        outFile = File(workDir, "$safeBase.m4a")
                        encodeAacM4aNative(resampled, outFile, bitrateOption.kbps * 1000)
                    }
                    AudioExportFormat.MP3 -> {
                        val mp3File = File(workDir, "$safeBase.mp3")
                        val rawWav = File(workDir, "src_tmp.wav")
                        writeWavPcm16(resampled, rawWav)
                        val ffmpegOk = tryTranscodeWithBundledFfmpeg(
                            inputWav = rawWav,
                            outputFile = mp3File,
                            codecArgs = listOf(
                                "-c:a", "libmp3lame",
                                "-b:a", "${bitrateOption.kbps}k",
                                "-ar", "${sampleRateOption.hz}"
                            )
                        )
                        if (ffmpegOk && mp3File.exists() && mp3File.length() > 128L) {
                            prependId3v23Tag(mp3File, tags, coverBytes)
                            outFile = mp3File
                        } else {
                            // Graceful native Android MediaCodec AAC fallback
                            val m4aFallback = File(workDir, "$safeBase.m4a")
                            encodeAacM4aNative(resampled, m4aFallback, bitrateOption.kbps * 1000)
                            actualFormat = AudioExportFormat.M4A_AAC
                            outFile = m4aFallback
                            note = "تم التصدير بصيغة M4A/AAC عالية التوافق (مرمّز MP3 غير متاح على هذه المعمارية)"
                        }
                    }
                    AudioExportFormat.OGG -> {
                        val oggFile = File(workDir, "$safeBase.ogg")
                        val rawWav = File(workDir, "src_tmp.wav")
                        writeWavPcm16(resampled, rawWav)
                        val ffmpegOk = tryTranscodeWithBundledFfmpeg(
                            inputWav = rawWav,
                            outputFile = oggFile,
                            codecArgs = listOf(
                                "-c:a", "libvorbis",
                                "-b:a", "${bitrateOption.kbps}k",
                                "-ar", "${sampleRateOption.hz}"
                            )
                        )
                        if (ffmpegOk && oggFile.exists() && oggFile.length() > 128L) {
                            outFile = oggFile
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            tryEncodeOggOpusApi29(resampled, oggFile, bitrateOption.kbps * 1000)
                        ) {
                            outFile = oggFile
                        } else {
                            val flacFallback = File(workDir, "$safeBase.flac")
                            writeLosslessFlacFile(resampled, flacFallback, tags, coverBytes)
                            actualFormat = AudioExportFormat.FLAC
                            outFile = flacFallback
                            note = "تم الحفظ بصيغة FLAC بدون فقد لتعذر مرمّز OGG بالعتاد"
                        }
                    }
                }

                if (!outFile.exists() || outFile.length() == 0L) {
                    throw IllegalStateException("فشل إنشاء ملف الصوت النهائي")
                }

                val savedUri = saveAudioFileToStorage(
                    sourceFile = outFile,
                    fileName = outFile.name,
                    mimeType = actualFormat.mimeType,
                    isRingtone = isRingtone,
                    tags = tags,
                    durationMs = resampled.durationMs,
                    saveFolderUri = saveFolderUri
                ) ?: throw IllegalStateException("تعذر حفظ الملف الصوتي في وحدة التخزين")

                EncodedAudioOutput(
                    uriString = savedUri,
                    fileName = outFile.name,
                    format = actualFormat,
                    sizeBytes = outFile.length(),
                    durationMs = resampled.durationMs,
                    usedNativeFallbackNote = note
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    private fun tryTranscodeWithBundledFfmpeg(
        inputWav: File,
        outputFile: File,
        codecArgs: List<String>
    ): Boolean {
        return runCatching {
            FFmpeg.getInstance().init(context.applicationContext)
            val candidates = listOf(
                File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
                File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
                File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg")
            )
            val bin = candidates.firstOrNull { it.exists() && it.canExecute() } ?: return false
            val env = mutableMapOf<String, String>()
            val ldPaths = listOfNotNull(
                context.applicationInfo.nativeLibraryDir,
                File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").takeIf { it.exists() }?.absolutePath
            ).joinToString(":")
            env["LD_LIBRARY_PATH"] = ldPaths

            val cmd = mutableListOf(bin.absolutePath, "-y", "-i", inputWav.absolutePath)
            cmd += codecArgs
            cmd += outputFile.absolutePath

            val pb = ProcessBuilder(cmd)
            pb.environment().putAll(env)
            val proc = pb.start()
            com.example.core.util.MediaCodecCompatUtils.waitForProcessCompat(proc, 45_000L)
        }.getOrDefault(false)
    }

    internal fun encodeAacM4aNative(
        buffer: PcmAudioBuffer,
        outputFile: File,
        bitrateBps: Int
    ) {
        val sr = buffer.sampleRate
        val ch = 2
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(mime, sr, ch).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps.coerceIn(64_000, 320_000))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val codec = MediaCodec.createEncoderByType(mime)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val totalFrames = buffer.frameCount
            var cursor = 0
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val maxFramesForBuf = (inBuf.capacity() / (ch * 2)).coerceAtLeast(1)
                            val chunkFrames = min(maxFramesForBuf, totalFrames - cursor)
                            if (chunkFrames <= 0) {
                                val eosPtsUs = (cursor.toLong() * 1_000_000L) / sr.coerceAtLeast(1)
                                codec.queueInputBuffer(inIdx, 0, 0, eosPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val sb = inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                for (f in 0 until chunkFrames) {
                                    val l = (buffer.left[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                    val r = (buffer.right[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                    sb.put(l)
                                    sb.put(r)
                                }
                                val ptsUs = (cursor.toLong() * 1_000_000L) / sr.coerceAtLeast(1)
                                codec.queueInputBuffer(inIdx, 0, chunkFrames * ch * 2, ptsUs, 0)
                                cursor += chunkFrames
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, outBuf, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun tryEncodeOggOpusApi29(
        buffer: PcmAudioBuffer,
        outputFile: File,
        bitrateBps: Int
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val opusBuf = AudioDspProcessor.resampleBuffer(buffer, 48_000)
            val mime = MediaFormat.MIMETYPE_AUDIO_OPUS
            val fmt = MediaFormat.createAudioFormat(mime, 48_000, 2).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps.coerceIn(32_000, 256_000))
            }
            val codec = MediaCodec.createEncoderByType(mime)
            var muxer: MediaMuxer? = null
            var started = false
            var trackIdx = -1
            try {
                codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
                val info = MediaCodec.BufferInfo()
                var cursor = 0
                var inDone = false
                var outDone = false
                while (!outDone) {
                    if (!inDone) {
                        val idx = codec.dequeueInputBuffer(10_000L)
                        if (idx >= 0) {
                            val buf = codec.getInputBuffer(idx)!!
                            buf.clear()
                            val chunk = min(buf.capacity() / 4, opusBuf.frameCount - cursor)
                            if (chunk <= 0) {
                                codec.queueInputBuffer(idx, 0, 0, (cursor * 1_000_000L) / 48_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                for (f in 0 until chunk) {
                                    sb.put((opusBuf.left[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                    sb.put((opusBuf.right[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                }
                                codec.queueInputBuffer(idx, 0, chunk * 4, (cursor * 1_000_000L) / 48_000L, 0)
                                cursor += chunk
                            }
                        }
                    }
                    val oIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    if (oIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        trackIdx = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    } else if (oIdx >= 0) {
                        val ob = codec.getOutputBuffer(oIdx)
                        if (ob != null && started && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIdx, ob, info)
                        }
                        codec.releaseOutputBuffer(oIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                }
                true
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                if (started) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
            }
        }.getOrDefault(false)
    }

    private fun loadCoverArtJpegBytes(coverUriStr: String): ByteArray? {
        if (coverUriStr.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(coverUriStr)
            context.contentResolver.openInputStream(uri)?.use { inp ->
                val bmp = BitmapFactory.decodeStream(inp) ?: return@runCatching null
                val scaled = Bitmap.createScaledBitmap(bmp, 400, 400, true)
                if (scaled !== bmp) bmp.recycle()
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                scaled.recycle()
                baos.toByteArray()
            }
        }.getOrNull()
    }

    private fun saveAudioFileToStorage(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        isRingtone: Boolean,
        tags: AudioMetadataTags,
        durationMs: Long,
        saveFolderUri: String
    ): String? {
        if (saveFolderUri.isNotBlank() && !isRingtone) {
            val safUri = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val created = tree?.createFile(mimeType, fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (safUri != null) return safUri
        }

        val targetSubDir = if (isRingtone) {
            "${Environment.DIRECTORY_RINGTONES}/Vidyohatek"
        } else {
            "${Environment.DIRECTORY_MUSIC}/Vidyohatek"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, targetSubDir)
                put(MediaStore.Audio.AudioColumns.TITLE, tags.title.ifBlank { fileName.substringBeforeLast('.') })
                if (tags.artist.isNotBlank()) put(MediaStore.Audio.AudioColumns.ARTIST, tags.artist)
                if (tags.album.isNotBlank()) put(MediaStore.Audio.AudioColumns.ALBUM, tags.album)
                put(MediaStore.Audio.AudioColumns.DURATION, durationMs)
                if (isRingtone) {
                    put(MediaStore.Audio.AudioColumns.IS_RINGTONE, 1)
                } else {
                    put(MediaStore.Audio.AudioColumns.IS_MUSIC, 1)
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val rootDir = Environment.getExternalStoragePublicDirectory(
                if (isRingtone) Environment.DIRECTORY_RINGTONES else Environment.DIRECTORY_MUSIC
            )
            val dir = File(rootDir, "Vidyohatek").apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }

    companion object {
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
                header.putInt(16) // PCM fmt chunk size
                header.putShort(1) // PCM format = 1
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
                            bb.short // audioFormat
                            channels = bb.short.toInt().coerceIn(1, 2)
                            sampleRate = bb.int.coerceAtLeast(8000)
                            bb.int // byteRate
                            bb.short // blockAlign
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

        /**
         * Pure-Kotlin Lossless FLAC writer (fLaC magic + STREAMINFO + VORBIS_COMMENT + PICTURE + Verbatim PCM16 frames).
         * Standard-compliant lossless FLAC playable in Media3/ExoPlayer, VLC, Android & desktop players!
         */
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
            val hasPic = coverJpeg != null && coverJpeg.isNotEmpty()
            val picPayload = if (hasPic) buildFlacPictureBlock(coverJpeg!!) else null

            FileOutputStream(outFile).use { fos ->
                fos.write("fLaC".toByteArray(Charsets.US_ASCII))

                // Block 0: STREAMINFO (type = 0, length = 34)
                val streamInfoLast = vorbisPayload.isEmpty() && picPayload == null
                fos.write((if (streamInfoLast) 0x80 else 0x00))
                fos.write(0); fos.write(0); fos.write(34)

                val minFrameSize = blockSize * 4 + 16
                val si = ByteArray(34)
                si[0] = (blockSize ushr 8).toByte(); si[1] = (blockSize and 0xFF).toByte() // min blocksize
                si[2] = (blockSize ushr 8).toByte(); si[3] = (blockSize and 0xFF).toByte() // max blocksize
                si[4] = ((minFrameSize ushr 16) and 0xFF).toByte()
                si[5] = ((minFrameSize ushr 8) and 0xFF).toByte()
                si[6] = (minFrameSize and 0xFF).toByte()
                si[7] = si[4]; si[8] = si[5]; si[9] = si[6]
                // sr (20 bits), ch-1 (3 bits = 1 for stereo), bps-1 (5 bits = 15), totalSamples (36 bits)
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

                // Block 1: VORBIS_COMMENT (type = 4)
                if (vorbisPayload.isNotEmpty()) {
                    val isLast = picPayload == null
                    fos.write((if (isLast) 0x84 else 0x04))
                    writeUInt24BE(fos, vorbisPayload.size)
                    fos.write(vorbisPayload)
                }

                // Block 2: PICTURE (type = 6)
                if (picPayload != null) {
                    fos.write(0x86)
                    writeUInt24BE(fos, picPayload.size)
                    fos.write(picPayload)
                }

                // Write verbatim audio frames (uncompressed lossless FLAC frames)
                val srCode = when (sr) {
                    44100 -> 9
                    48000 -> 10
                    22050 -> 6
                    16000 -> 5
                    else -> 0 // get from STREAMINFO
                }
                var frameNumber = 0L
                var offset = 0
                val n = buffer.frameCount
                while (offset < n) {
                    val count = min(blockSize, n - offset)
                    val frameOut = ByteArrayOutputStream(count * 4 + 24)
                    // Sync code 0xFFF8 (fixed blocksize strategy)
                    frameOut.write(0xFF)
                    frameOut.write(0xF8)
                    val bsCode = if (count == 4096) 12 else 7 // 12=4096, 7=16-bit bs at end of header
                    frameOut.write(((bsCode shl 4) or srCode))
                    // channel assignment = 0x1 (L/R independent stereo), sample size = 0x4 (16-bit) -> (1 shl 4) | (4 shl 1) = 0x18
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

                    // Left & Right VERBATIM subframes: header 0x02 (type=000001 -> verbatim << 1, zero wasted bits)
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

        /**
         * Prepends standard ID3v2.3 metadata + optional JPEG cover art (APIC) to an MP3 file.
         */
        fun prependId3v23Tag(mp3File: File, tags: AudioMetadataTags, coverJpeg: ByteArray? = null) {
            val frames = ByteArrayOutputStream()
            fun addTextFrame(frameId: String, value: String) {
                if (value.isBlank()) return
                val textBytes = value.toByteArray(Charsets.UTF_8)
                val payload = ByteArray(1 + textBytes.size)
                payload[0] = 0x03 // UTF-8 encoding byte (recognized cleanly across Android/iOS/Desktop ID3 parsers)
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
                apic.write(0x00) // ISO-8859-1 MIME
                apic.write("image/jpeg".toByteArray(Charsets.US_ASCII))
                apic.write(0x00)
                apic.write(0x03) // Cover (front)
                apic.write(0x00) // Empty description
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
            header[3] = 3 // v2.3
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
            writeIntBE(baos, 3) // Cover (front)
            val mime = "image/jpeg".toByteArray(Charsets.US_ASCII)
            writeIntBE(baos, mime.size)
            baos.write(mime)
            writeIntBE(baos, 0) // desc length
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
                out.write((0xC0 or (value ushr 6).toInt()))
                out.write((0x80 or (value and 0x3F).toInt()))
            } else {
                out.write((0xE0 or ((value ushr 12).toInt() and 0x0F)))
                out.write((0x80 or ((value ushr 6).toInt() and 0x3F)))
                out.write((0x80 or (value and 0x3F).toInt()))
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
}
