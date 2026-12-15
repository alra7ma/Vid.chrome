package com.example.data.local.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.MediaCodecCompatUtils
import com.example.data.model.AudioMetadataTags
import com.example.data.model.PcmAudioBuffer
import com.yausername.ffmpeg.FFmpeg
import java.io.File
import java.nio.ByteOrder
import kotlin.math.min

internal object AudioPlatformCodecMuxer {

    fun tryTranscodeWithBundledFfmpeg(
        context: Context,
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
            MediaCodecCompatUtils.waitForProcessCompat(proc, 45_000L)
        }.getOrDefault(false)
    }

    fun encodeAacM4aNative(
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
                                    sb.put((buffer.left[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                    sb.put((buffer.right[cursor + f].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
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
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    fun tryEncodeOggOpusApi29(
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
                            val buf = codec.getInputBuffer(idx)
                            if (buf != null) {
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

    fun saveAudioFileToStorage(
        context: Context,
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

        val targetSubDir = if (isRingtone) "${Environment.DIRECTORY_RINGTONES}/Vidyohatek"
        else "${Environment.DIRECTORY_MUSIC}/Vidyohatek"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, targetSubDir)
                put(MediaStore.Audio.AudioColumns.TITLE, tags.title.ifBlank { fileName.substringBeforeLast('.') })
                if (tags.artist.isNotBlank()) put(MediaStore.Audio.AudioColumns.ARTIST, tags.artist)
                if (tags.album.isNotBlank()) put(MediaStore.Audio.AudioColumns.ALBUM, tags.album)
                put(MediaStore.Audio.AudioColumns.DURATION, durationMs)
                if (isRingtone) put(MediaStore.Audio.AudioColumns.IS_RINGTONE, 1)
                else put(MediaStore.Audio.AudioColumns.IS_MUSIC, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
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
}
