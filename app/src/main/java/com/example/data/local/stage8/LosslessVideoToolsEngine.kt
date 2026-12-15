package com.example.data.local.stage8

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.suspendRunCatching
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.model.LosslessContainerFormat
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.VideoSplitMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

class LosslessVideoToolsEngine(
    private val context: Context,
    audioEngine: AudioCodecAndTagEngine
) {
    private val muxerOps = LosslessMediaMuxerOps(context, audioEngine)

    suspend fun fixVideoRotationLossless(
        sourceUriString: String,
        rotationDegrees: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        muxerOps.fixVideoRotationLossless(sourceUriString, rotationDegrees, saveFolderUri)

    suspend fun optimizeMp4FastStart(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        muxerOps.optimizeMp4FastStart(sourceUriString, saveFolderUri)

    suspend fun replaceAudioLossless(
        videoUriString: String,
        newAudioUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        muxerOps.replaceAudioLossless(videoUriString, newAudioUriString, saveFolderUri)

    suspend fun remuxContainerLossless(
        videoUriString: String,
        targetFormat: LosslessContainerFormat,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        muxerOps.remuxContainerLossless(videoUriString, targetFormat, saveFolderUri)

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
        suspendRunCatching {
            val totalDurationMs = muxerOps.probeVideoDurationMs(sourceUriString).coerceAtLeast(1000L)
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
            muxerOps.copyExtractorSamples(extractor, muxer, trackMap, maxPtsUs = endUs)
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
                        info.flags = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(flags)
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

    internal fun saveVideoOrContainerToStorage(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        saveFolderUri: String
    ): String? = muxerOps.saveVideoOrContainerToStorage(sourceFile, fileName, mimeType, saveFolderUri)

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
