package com.example.data.stage8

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
import androidx.documentfile.provider.DocumentFile
import com.example.data.audio.AudioBitrateOption
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.AudioDspProcessor
import com.example.data.audio.AudioExportFormat
import com.example.data.audio.AudioSampleRateOption
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

data class LosslessOperationOutput(
    val outputUris: List<String>,
    val outputNames: List<String>,
    val totalOutputBytes: Long,
    val note: String? = null
)

data class FastStartResult(
    val relocated: Boolean,
    val moovSizeBytes: Int,
    val updatedChunkOffsetsCount: Int
)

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
            // Already Fast-Start!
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

        // Compute how many bytes before mdat stay before moov vs where moov will sit.
        // We place ftyp (and any tiny leading boxes before mdat), then moov, then remaining boxes (skipping old moov).
        // Every chunk inside mdat shifts right by +moovBytes.size!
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

class LosslessVideoToolsEngine(
    private val context: Context,
    private val audioEngine: AudioCodecAndTagEngine
) {

    /**
     * Lossless rotation hint update (0 / 90 / 180 / 270) via MediaMuxer without re-encoding a single pixel.
     */
    suspend fun fixVideoRotationLossless(
        sourceUriString: String,
        rotationDegrees: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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

    /**
     * Lossless Fast-Start MP4 Optimization (relocates `moov` atom to the beginning of the file).
     */
    suspend fun optimizeMp4FastStart(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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

    /**
     * Lossless Video + Fast Audio Replacement: copies compressed video stream untouched while
     * replacing or encoding the audio track cleanly into M4A/AAC matched to video duration.
     */
    suspend fun replaceAudioLossless(
        videoUriString: String,
        newAudioUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val workDir = File(context.cacheDir, "audio_rep_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val videoDurationMs = probeVideoDurationMs(videoUriString).coerceAtLeast(1000L)
                // Decode new audio and match exact video duration (loop/trim cleanly), then encode AAC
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

    /**
     * Lossless Container Remuxer (MP4 / MOV / MKV) without re-encoding video or audio streams.
     */
    suspend fun remuxContainerLossless(
        videoUriString: String,
        targetFormat: LosslessContainerFormat,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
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
                        // Clean MediaMuxer MP4 fallback when native ffmpeg binary is unavailable on host
                        val fallbackFile = File(workDir, outName.substringBeforeLast('.') + ".mp4")
                        remuxViaMediaMuxer(srcFile, fallbackFile)
                        val saved = saveVideoOrContainerToStorage(fallbackFile, fallbackFile.name, "video/mp4", saveFolderUri)
                            ?: throw IllegalStateException("تعذر حفظ الملف المعاد تغليفه")
                        return@runCatching LosslessOperationOutput(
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

    /**
     * Multi-Mode Lossless Video Splitter (30s Status, 60s Stories, Fixed Duration, N Parts,
     * Max File Size MB, or Chapter Timestamps) synced cleanly to video Keyframes via MediaMuxer.
     */
    suspend fun splitVideoMultiMode(
        sourceUriString: String,
        mode: VideoSplitMode,
        customSeconds: Int = 30,
        equalPartsCount: Int = 3,
        maxPartSizeMb: Int = 20,
        chaptersText: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val totalDurationMs = probeVideoDurationMs(sourceUriString).coerceAtLeast(1000L)
            val segmentsMs: List<Pair<Long, Long>> = computeSplitSegments(
                mode = mode,
                totalDurationMs = totalDurationMs,
                customSeconds = customSeconds,
                equalPartsCount = equalPartsCount,
                chaptersText = chaptersText
            )

            val workDir = File(context.cacheDir, "split_${System.currentTimeMillis()}").apply { mkdirs() }
            val outUris = mutableListOf<String>()
            val outNames = mutableListOf<String>()
            var totalBytes = 0L

            try {
                if (mode == VideoSplitMode.MAX_SIZE_MB) {
                    val maxBytes = (maxPartSizeMb.coerceIn(2, 1000) * 1024L * 1024L) * 95L / 100L
                    val partFiles = splitLosslessByMaxSize(sourceUriString, workDir, maxBytes, onProgress)
                    partFiles.forEach { file ->
                        val saved = saveVideoOrContainerToStorage(file, file.name, "video/mp4", saveFolderUri)
                            ?: throw IllegalStateException("تعذر حفظ الجزء ${file.name}")
                        outUris += saved
                        outNames += file.name
                        totalBytes += file.length()
                    }
                } else {
                    segmentsMs.forEachIndexed { idx, (startMs, endMs) ->
                        val partName = "Part_${idx + 1}_${System.currentTimeMillis() % 10000}.mp4"
                        val partFile = File(workDir, partName)
                        extractSegmentLossless(sourceUriString, partFile, startMs * 1000L, endMs * 1000L)
                        if (partFile.exists() && partFile.length() > 512L) {
                            val saved = saveVideoOrContainerToStorage(partFile, partName, "video/mp4", saveFolderUri)
                                ?: throw IllegalStateException("تعذر حفظ الجزء $partName")
                            outUris += saved
                            outNames += partName
                            totalBytes += partFile.length()
                        }
                        onProgress(((idx + 1) * 100) / segmentsMs.size.coerceAtLeast(1))
                    }
                }

                if (outUris.isEmpty()) throw IllegalStateException("لم يتم إنتاج أي أجزاء صالحة من الفيديو")
                LosslessOperationOutput(
                    outputUris = outUris,
                    outputNames = outNames,
                    totalOutputBytes = totalBytes,
                    note = "تم تقسيم الفيديو إلى ${outUris.size} أجزاء بدون إعادة ترميز"
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    private fun extractSegmentLossless(
        sourceUriString: String,
        outFile: File,
        startUs: Long,
        endUs: Long
    ) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor.setDataSource(context, Uri.parse(sourceUriString), null)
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
            if (trackMap.isEmpty()) return
            extractor.seekTo(startUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()
            started = true
            copyExtractorSamples(extractor, muxer, trackMap, maxPtsUs = endUs)
        } finally {
            runCatching { extractor.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun splitLosslessByMaxSize(
        sourceUriString: String,
        workDir: File,
        maxBytesPerPart: Long,
        onProgress: (Int) -> Unit
    ): List<File> {
        val extractor = MediaExtractor()
        val files = mutableListOf<File>()
        try {
            extractor.setDataSource(context, Uri.parse(sourceUriString), null)
            val formats = mutableMapOf<Int, MediaFormat>()
            var videoTrack = -1
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    formats[i] = f
                    if (videoTrack < 0 && mime.startsWith("video/")) videoTrack = i
                }
            }
            if (formats.isEmpty()) return emptyList()

            fun startNewMuxer(index: Int): Triple<File, MediaMuxer, Map<Int, Int>> {
                val file = File(workDir, "SizePart_${index}_${System.currentTimeMillis() % 10000}.mp4")
                val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val map = formats.mapValues { (_, fmt) -> muxer.addTrack(fmt) }
                muxer.start()
                return Triple(file, muxer, map)
            }

            var partIdx = 1
            var (curFile, curMuxer, trackMap) = startNewMuxer(partIdx)
            var bytesInPart = 0L
            var partBaseUs = -1L
            val buf = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            try {
                while (true) {
                    val sz = extractor.readSampleData(buf, 0)
                    if (sz < 0) break
                    val srcTrack = extractor.sampleTrackIndex
                    val ptsUs = extractor.sampleTime
                    val flags = extractor.sampleFlags
                    val isVideoSync = srcTrack == videoTrack && (flags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0

                    if (bytesInPart >= maxBytesPerPart && (videoTrack < 0 || isVideoSync)) {
                        runCatching { curMuxer.stop() }
                        runCatching { curMuxer.release() }
                        files += curFile
                        partIdx++
                        val next = startNewMuxer(partIdx)
                        curFile = next.first
                        curMuxer = next.second
                        trackMap = next.third
                        bytesInPart = 0L
                        partBaseUs = ptsUs
                        onProgress(min(95, partIdx * 15))
                    }

                    if (partBaseUs < 0L) partBaseUs = ptsUs
                    val dst = trackMap[srcTrack]
                    if (dst != null) {
                        info.offset = 0
                        info.size = sz
                        info.presentationTimeUs = (ptsUs - partBaseUs).coerceAtLeast(0L)
                        info.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(flags)
                        curMuxer.writeSampleData(dst, buf, info)
                        bytesInPart += sz + 32L
                    }
                    extractor.advance()
                }
            } finally {
                runCatching { curMuxer.stop() }
                runCatching { curMuxer.release() }
            }
            if (curFile.exists() && curFile.length() > 512L) files += curFile
            onProgress(100)
        } finally {
            runCatching { extractor.release() }
        }
        return files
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

    private fun copyExtractorSamples(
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
                info.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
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
            com.example.core.util.MediaCodecCompatUtils.waitForProcessCompat(proc, 40_000L)
        }.getOrDefault(false)
    }

    private fun probeVideoDurationMs(uriString: String): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, Uri.parse(uriString))
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
        } catch (_: Throwable) {
            10_000L
        } finally {
            runCatching { mmr.release() }
        }
    }

    internal fun saveVideoOrContainerToStorage(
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

    companion object {
        fun computeSplitSegments(
            mode: VideoSplitMode,
            totalDurationMs: Long,
            customSeconds: Int = 30,
            equalPartsCount: Int = 3,
            chaptersText: String = ""
        ): List<Pair<Long, Long>> {
            val safeTotal = max(1000L, totalDurationMs)
            return when (mode) {
                VideoSplitMode.STATUS_30S -> chunkByDuration(safeTotal, 30_000L)
                VideoSplitMode.STORIES_60S -> chunkByDuration(safeTotal, 60_000L)
                VideoSplitMode.CUSTOM_DURATION -> chunkByDuration(safeTotal, (customSeconds.coerceIn(3, 3600)) * 1000L)
                VideoSplitMode.EQUAL_PARTS -> {
                    val count = equalPartsCount.coerceIn(2, 20)
                    val span = safeTotal / count
                    (0 until count).map { idx ->
                        val s = idx * span
                        val e = if (idx == count - 1) safeTotal else (idx + 1) * span
                        s to e
                    }
                }
                VideoSplitMode.MAX_SIZE_MB -> listOf(0L to safeTotal)
                VideoSplitMode.CHAPTER_TIMESTAMPS -> {
                    val starts = parseChapterTimestampsMs(chaptersText, safeTotal)
                    if (starts.isEmpty()) listOf(0L to safeTotal)
                    else starts.mapIndexed { idx, s ->
                        val e = if (idx < starts.lastIndex) starts[idx + 1] else safeTotal
                        s to max(s + 500L, e)
                    }
                }
            }
        }

        private fun chunkByDuration(totalMs: Long, stepMs: Long): List<Pair<Long, Long>> {
            val list = mutableListOf<Pair<Long, Long>>()
            var cur = 0L
            while (cur < totalMs) {
                val end = min(totalMs, cur + stepMs)
                if (end - cur >= 400L || list.isEmpty()) list += cur to end
                cur = end
            }
            return list
        }

        fun parseChapterTimestampsMs(chaptersText: String, totalDurationMs: Long): List<Long> {
            val regex = Regex("""(\d{1,2}:)?(\d{1,2}):(\d{2})""")
            val parsed = chaptersText.lineSequence()
                .mapNotNull { line ->
                    val m = regex.find(line) ?: return@mapNotNull null
                    val h = m.groupValues[1].trimEnd(':').toLongOrNull() ?: 0L
                    val min = m.groupValues[2].toLongOrNull() ?: 0L
                    val sec = m.groupValues[3].toLongOrNull() ?: 0L
                    ((h * 3600L) + (min * 60L) + sec) * 1000L
                }
                .filter { it < totalDurationMs - 300L }
                .distinct()
                .sorted()
                .toMutableList()
            if (parsed.isEmpty()) return emptyList()
            if (parsed.first() > 0L) parsed.add(0, 0L)
            return parsed
        }
    }
}
