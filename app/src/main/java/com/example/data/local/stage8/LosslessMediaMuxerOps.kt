package com.example.data.local.stage8

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.core.util.suspendRunCatching
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.AudioDspProcessor
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.LosslessContainerFormat
import com.example.data.model.LosslessOperationOutput
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

internal class LosslessMediaMuxerOps(
    private val context: Context,
    private val audioEngine: AudioCodecAndTagEngine
) {

    suspend fun fixVideoRotationLossless(
        sourceUriString: String,
        rotationDegrees: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val cleanDeg = ((rotationDegrees % 360) + 360) % 360
            val outName = "Rotated_${cleanDeg}_${System.currentTimeMillis()}.mp4"
            val workFile = File(context.cacheDir, outName)
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            var started = false

            try {
                extractor.setDataSource(context, Uri.parse(sourceUriString), null)
                muxer = MediaMuxer(workFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                muxer.setOrientationHint(cleanDeg)

                val trackMap = mutableMapOf<Int, Int>()
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                        extractor.selectTrack(i)
                        trackMap[i] = muxer.addTrack(fmt)
                    }
                }
                if (trackMap.isEmpty()) throw IllegalStateException("لا توجد مسارات فيديو أو صوت صالحة")
                muxer.start()
                started = true
                copyExtractorSamples(extractor, muxer, trackMap)
            } finally {
                runCatching { extractor.release() }
                if (started) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
            }

            val savedUri = saveVideoOrContainerToStorage(workFile, outName, "video/mp4", saveFolderUri)
                ?: throw IllegalStateException("فشل حفظ الفيديو بعد تعديل التدوير")
            val size = workFile.length()
            workFile.delete()
            LosslessOperationOutput(
                outputUris = listOf(savedUri),
                outputNames = listOf(outName),
                totalOutputBytes = size,
                note = "تم تعديل اتجاه العرض إلى $cleanDeg° فوراً بدون إعادة ترميز"
            )
        }
    }

    suspend fun optimizeMp4FastStart(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val workDir = File(context.cacheDir, "faststart_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val srcFile = File(workDir, "src.mp4")
                context.contentResolver.openInputStream(Uri.parse(sourceUriString))?.use { inp ->
                    srcFile.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("تعذر فتح ملف الفيديو المصدر")

                val outName = "FastStart_${System.currentTimeMillis()}.mp4"
                val outFile = File(workDir, outName)
                val fsRes = Mp4FastStartRelocator.relocateMoovToFront(srcFile, outFile)

                val savedUri = saveVideoOrContainerToStorage(outFile, outName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ ملف Fast-Start")
                val msg = if (fsRes.relocated) {
                    "تم نقل ذرة moov (${fsRes.moovSizeBytes / 1024}KB) للبداية وتحديث ${fsRes.updatedChunkOffsetsCount} عنواناً للبث الفوري"
                } else {
                    "الملف مهيأ مسبقاً للبث الفوري (moov في المقدمة)"
                }
                LosslessOperationOutput(listOf(savedUri), listOf(outName), outFile.length(), msg)
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    suspend fun replaceAudioLossless(
        videoUriString: String,
        newAudioUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val workDir = File(context.cacheDir, "audio_rep_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val videoDurationMs = probeVideoDurationMs(videoUriString).coerceAtLeast(1000L)
                val pcm = audioEngine.decodeUriToPcm(newAudioUriString, maxDurationMs = videoDurationMs + 10_000L)
                    .getOrThrow()
                val fittedPcm = if (pcm.durationMs < videoDurationMs) {
                    AudioDspProcessor.extendSeamlessLoop(pcm, videoDurationMs, crossfadeMs = 250)
                } else {
                    AudioDspProcessor.sliceBuffer(pcm, 0L, videoDurationMs)
                }

                val encAudio = audioEngine.encodeAndSaveAudio(
                    buffer = fittedPcm,
                    baseName = "tmp_rep_aac",
                    format = AudioExportFormat.M4A_AAC,
                    bitrateOption = AudioBitrateOption.KBPS_192,
                    sampleRateOption = AudioSampleRateOption.HZ_44100
                ).getOrThrow()

                val localM4a = File(workDir, "audio_aac.m4a")
                context.contentResolver.openInputStream(Uri.parse(encAudio.uriString))?.use { inp ->
                    localM4a.outputStream().use { out -> inp.copyTo(out) }
                }

                val outName = "ReplacedAudio_${System.currentTimeMillis()}.mp4"
                val outMp4 = File(workDir, outName)

                val vExtractor = MediaExtractor()
                val aExtractor = MediaExtractor()
                var muxer: MediaMuxer? = null
                var started = false

                try {
                    vExtractor.setDataSource(context, Uri.parse(videoUriString), null)
                    aExtractor.setDataSource(localM4a.absolutePath)

                    var vTrackSrc = -1
                    var vFmt: MediaFormat? = null
                    for (i in 0 until vExtractor.trackCount) {
                        val f = vExtractor.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                            vTrackSrc = i
                            vFmt = f
                            break
                        }
                    }
                    var aTrackSrc = -1
                    var aFmt: MediaFormat? = null
                    for (i in 0 until aExtractor.trackCount) {
                        val f = aExtractor.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                            aTrackSrc = i
                            aFmt = f
                            break
                        }
                    }
                    if (vTrackSrc < 0 || vFmt == null || aTrackSrc < 0 || aFmt == null) {
                        throw IllegalStateException("تعذر قراءة مسار الفيديو أو الصوت البديل")
                    }

                    muxer = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val vDst = muxer.addTrack(vFmt)
                    val aDst = muxer.addTrack(aFmt)
                    vExtractor.selectTrack(vTrackSrc)
                    aExtractor.selectTrack(aTrackSrc)
                    muxer.start()
                    started = true

                    copyExtractorSamples(vExtractor, muxer, mapOf(vTrackSrc to vDst))
                    copyExtractorSamples(aExtractor, muxer, mapOf(aTrackSrc to aDst), maxPtsUs = videoDurationMs * 1000L)
                } finally {
                    runCatching { vExtractor.release() }
                    runCatching { aExtractor.release() }
                    if (started) runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                val savedUri = saveVideoOrContainerToStorage(outMp4, outName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ الفيديو بالصوت المستبدل")
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outMp4.length(),
                    note = "تم استبدال المسار الصوتي والحفاظ على الفيديو الأصلي بدون إعادة ترميز"
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    suspend fun remuxContainerLossless(
        videoUriString: String,
        targetFormat: LosslessContainerFormat,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val workDir = File(context.cacheDir, "remux_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val srcFile = File(workDir, "input_media")
                context.contentResolver.openInputStream(Uri.parse(videoUriString))?.use { inp ->
                    srcFile.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("تعذر قراءة الفيديو المصدر")

                val outName = "Remux_${System.currentTimeMillis()}.${targetFormat.ext}"
                val outFile = File(workDir, outName)
                var note: String? = null

                if (targetFormat == LosslessContainerFormat.MP4) {
                    remuxViaMediaMuxer(srcFile, outFile)
                    note = "تم إعادة التغليف إلى حاوية MP4 بدون إعادة ترميز"
                } else {
                    val ffmpegFormat = if (targetFormat == LosslessContainerFormat.MKV) "matroska" else "mov"
                    val ok = tryFfmpegStreamCopy(srcFile, outFile, ffmpegFormat)
                    if (ok && outFile.exists() && outFile.length() > 1024L) {
                        note = "تم التحويل الفوري لحاوية ${targetFormat.ext.uppercase()} بدون فقدان الجودة"
                    } else {
                        val fallbackFile = File(workDir, outName.substringBeforeLast('.') + ".mp4")
                        remuxViaMediaMuxer(srcFile, fallbackFile)
                        val saved = saveVideoOrContainerToStorage(fallbackFile, fallbackFile.name, "video/mp4", saveFolderUri)
                            ?: throw IllegalStateException("تعذر حفظ الملف المعاد تغليفه")
                        return@suspendRunCatching LosslessOperationOutput(
                            outputUris = listOf(saved),
                            outputNames = listOf(fallbackFile.name),
                            totalOutputBytes = fallbackFile.length(),
                            note = "تم إعادة التغليف بحاوية MP4 النظيفة (محرك ffmpeg غير متاح لحاوية ${targetFormat.ext.uppercase()} على هذا الجهاز)"
                        )
                    }
                }

                val savedUri = saveVideoOrContainerToStorage(outFile, outName, targetFormat.mimeType, saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ الملف المعاد تغليفه")
                LosslessOperationOutput(listOf(savedUri), listOf(outName), outFile.length(), note)
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    private fun remuxViaMediaMuxer(srcFile: File, outFile: File) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor.setDataSource(srcFile.absolutePath)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = mutableMapOf<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = muxer.addTrack(f)
                }
            }
            if (trackMap.isEmpty()) throw IllegalStateException("لا توجد مسارات صالحة لإعادة التغليف")
            muxer.start()
            started = true
            copyExtractorSamples(extractor, muxer, trackMap)
        } finally {
            runCatching { extractor.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    fun copyExtractorSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackMap: Map<Int, Int>,
        maxPtsUs: Long = Long.MAX_VALUE
    ) {
        val buf = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var basePtsUs = -1L
        while (true) {
            val sz = extractor.readSampleData(buf, 0)
            if (sz < 0) break
            val ptsUs = extractor.sampleTime
            if (ptsUs > maxPtsUs) break
            val srcTrack = extractor.sampleTrackIndex
            val dstTrack = trackMap[srcTrack]
            if (dstTrack != null) {
                if (basePtsUs < 0L) basePtsUs = ptsUs
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = (ptsUs - basePtsUs).coerceAtLeast(0L)
                info.flags = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                muxer.writeSampleData(dstTrack, buf, info)
            }
            extractor.advance()
        }
    }

    private fun tryFfmpegStreamCopy(inputFile: File, outputFile: File, formatName: String): Boolean {
        return runCatching {
            FFmpeg.getInstance().init(context.applicationContext)
            val candidates = listOf(
                File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
                File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
                File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg")
            )
            val bin = candidates.firstOrNull { it.exists() && it.canExecute() } ?: return false
            val cmd = listOf(
                bin.absolutePath, "-y", "-i", inputFile.absolutePath,
                "-c", "copy", "-f", formatName, outputFile.absolutePath
            )
            val proc = ProcessBuilder(cmd).start()
            MediaCodecCompatUtils.waitForProcessCompat(proc, 40_000L)
        }.getOrDefault(false)
    }

    fun probeVideoDurationMs(uriString: String): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, Uri.parse(uriString))
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("LosslessMediaMuxerOps", "probeVideoDurationMs failed for $uriString", t)
            10_000L
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun saveVideoOrContainerToStorage(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        saveFolderUri: String
    ): String? {
        if (saveFolderUri.isNotBlank()) {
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

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isMp4 = mimeType.equals("video/mp4", ignoreCase = true)
            val collection = if (isMp4) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPath = if (isMp4) "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Exports" else "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek/Exports"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }
}
