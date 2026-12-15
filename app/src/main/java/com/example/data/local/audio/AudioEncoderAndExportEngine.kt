package com.example.data.local.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioMetadataTags
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.EncodedAudioOutput
import com.example.data.model.PcmAudioBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

internal class AudioEncoderAndExportEngine(private val context: Context) {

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
                        AudioTagReadWriteEngine.writeWavPcm16(resampled, outFile)
                    }
                    AudioExportFormat.FLAC -> {
                        outFile = File(workDir, "$safeBase.flac")
                        AudioTagReadWriteEngine.writeLosslessFlacFile(resampled, outFile, tags, coverBytes)
                    }
                    AudioExportFormat.M4A_AAC -> {
                        outFile = File(workDir, "$safeBase.m4a")
                        AudioPlatformCodecMuxer.encodeAacM4aNative(resampled, outFile, bitrateOption.kbps * 1000)
                    }
                    AudioExportFormat.MP3 -> {
                        val mp3File = File(workDir, "$safeBase.mp3")
                        val rawWav = File(workDir, "src_tmp.wav")
                        AudioTagReadWriteEngine.writeWavPcm16(resampled, rawWav)
                        val ffmpegOk = AudioPlatformCodecMuxer.tryTranscodeWithBundledFfmpeg(
                            context = context,
                            inputWav = rawWav,
                            outputFile = mp3File,
                            codecArgs = listOf("-c:a", "libmp3lame", "-b:a", "${bitrateOption.kbps}k", "-ar", "${sampleRateOption.hz}")
                        )
                        if (ffmpegOk && mp3File.exists() && mp3File.length() > 128L) {
                            AudioTagReadWriteEngine.prependId3v23Tag(mp3File, tags, coverBytes)
                            outFile = mp3File
                        } else {
                            val m4aFallback = File(workDir, "$safeBase.m4a")
                            AudioPlatformCodecMuxer.encodeAacM4aNative(resampled, m4aFallback, bitrateOption.kbps * 1000)
                            actualFormat = AudioExportFormat.M4A_AAC
                            outFile = m4aFallback
                            note = "تم التصدير بصيغة M4A/AAC عالية التوافق (مرمّز MP3 غير متاح على هذه المعمارية)"
                        }
                    }
                    AudioExportFormat.OGG -> {
                        val oggFile = File(workDir, "$safeBase.ogg")
                        val rawWav = File(workDir, "src_tmp.wav")
                        AudioTagReadWriteEngine.writeWavPcm16(resampled, rawWav)
                        val ffmpegOk = AudioPlatformCodecMuxer.tryTranscodeWithBundledFfmpeg(
                            context = context,
                            inputWav = rawWav,
                            outputFile = oggFile,
                            codecArgs = listOf("-c:a", "libvorbis", "-b:a", "${bitrateOption.kbps}k", "-ar", "${sampleRateOption.hz}")
                        )
                        if (ffmpegOk && oggFile.exists() && oggFile.length() > 128L) {
                            outFile = oggFile
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            AudioPlatformCodecMuxer.tryEncodeOggOpusApi29(resampled, oggFile, bitrateOption.kbps * 1000)
                        ) {
                            outFile = oggFile
                        } else {
                            val flacFallback = File(workDir, "$safeBase.flac")
                            AudioTagReadWriteEngine.writeLosslessFlacFile(resampled, flacFallback, tags, coverBytes)
                            actualFormat = AudioExportFormat.FLAC
                            outFile = flacFallback
                            note = "تم الحفظ بصيغة FLAC بدون فقد لتعذر مرمّز OGG بالعتاد"
                        }
                    }
                }

                if (!outFile.exists() || outFile.length() == 0L) {
                    throw IllegalStateException("فشل إنشاء ملف الصوت النهائي")
                }

                val savedUri = AudioPlatformCodecMuxer.saveAudioFileToStorage(
                    context = context,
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
        }.rethrowIfCancellation()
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
}
