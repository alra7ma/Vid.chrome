package com.example.data.stage9

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.core.util.MediaEdgeCaseGuards
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage8.LosslessVideoToolsEngine
import com.example.data.stage8.VideoCompressionCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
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

        // Compute new moov bytes without nested udta/meta/uuid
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
        val out = java.io.ByteArrayOutputStream()
        // Reserve 8-byte header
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

class VideoDoctorAndComplianceEngine(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {

    /**
     * Performs deep media inspection: video/audio codecs, FPS, bitrates, exact SHA-256,
     * Fast-Start moov location, privacy metadata tags, and file integrity health score.
     */
    suspend fun inspectMediaHealth(uriString: String, displayNameHint: String = ""): Result<MediaHealthReport> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = MediaEdgeCaseGuards.validateReadableMediaUri(context, uriString).getOrThrow()
                var sizeBytes = 0L
                val sha256 = computeSha256(uri) { len -> sizeBytes = len }
                val cleanName = displayNameHint.ifBlank {
                    DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment ?: "video.mp4"
                }

                val mmr = MediaMetadataRetriever()
                var width = 0
                var height = 0
                var rotation = 0
                var durationMs = 0L
                var overallBitrate = 0L
                val metaTags = mutableListOf<String>()

                try {
                    mmr.setDataSource(context, uri)
                    width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    overallBitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L

                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let {
                        if (it.isNotBlank()) metaTags += "الموقع الجغرافي GPS: $it"
                    }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let {
                        if (it.isNotBlank()) metaTags += "تاريخ الإنشاء: $it"
                    }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_AUTHOR)?.let {
                        if (it.isNotBlank()) metaTags += "المؤلف/الجهاز: $it"
                    }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_WRITER)?.let {
                        if (it.isNotBlank()) metaTags += "الكاتب/البرنامج: $it"
                    }
                } finally {
                    runCatching { mmr.release() }
                }

                var videoCodec = "غير معروف"
                var audioCodec = "بدون صوت"
                var videoBitrate = overallBitrate
                var audioBitrate = 0L
                var sampleRate = 0
                var channels = 0
                var fps = 30f
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    var vTrack = -1
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && vTrack < 0) {
                            vTrack = i
                            videoCodec = mime
                            if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                videoBitrate = fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                            }
                            if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                fps = runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) }
                                    .getOrElse { fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                            } else {
                                // Estimate FPS from first 15 frame PTS diffs
                                extractor.selectTrack(i)
                                var prevUs = -1L
                                val diffs = mutableListOf<Long>()
                                var samples = 0
                                while (samples < 16) {
                                    val pts = extractor.sampleTime
                                    if (pts < 0) break
                                    if (prevUs >= 0 && pts > prevUs) diffs += (pts - prevUs)
                                    prevUs = pts
                                    if (!extractor.advance()) break
                                    samples++
                                }
                                if (diffs.isNotEmpty()) {
                                    val avgDiffUs = diffs.average()
                                    if (avgDiffUs > 1000.0) fps = (1_000_000.0 / avgDiffUs).toFloat()
                                }
                            }
                        } else if (mime.startsWith("audio/") && audioCodec == "بدون صوت") {
                            audioCodec = mime
                            sampleRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
                            channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
                            audioBitrate = if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong() else 128_000L
                        }
                    }
                } finally {
                    runCatching { extractor.release() }
                }

                // Inspect MP4 container atoms
                var hasMoovFirst = true
                var containerType = cleanName.substringAfterLast('.', "mp4").uppercase()
                val tempProbe = File(context.cacheDir, "probe_${System.currentTimeMillis()}.mp4")
                try {
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        tempProbe.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var totalRead = 0L
                            while (totalRead < 8 * 1024 * 1024L) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                totalRead += r
                            }
                        }
                    }
                    if (tempProbe.length() > 16) {
                        val topBoxes = Mp4MetadataStripper.readTopBoxes(tempProbe)
                        if (topBoxes.any { it.type == "ftyp" }) containerType = "ISO-BMFF (MP4/MOV)"
                        val moovIdx = topBoxes.indexOfFirst { it.type == "moov" }
                        val mdatIdx = topBoxes.indexOfFirst { it.type == "mdat" }
                        if (moovIdx >= 0 && mdatIdx >= 0) {
                            hasMoovFirst = moovIdx < mdatIdx
                        } else if (mdatIdx >= 0 && moovIdx < 0) {
                            // moov wasn't found in the first 8MB prefix, meaning it's at the tail of the file!
                            hasMoovFirst = false
                        }
                    }
                } finally {
                    tempProbe.delete()
                }

                val notes = mutableListOf<String>()
                var score = 100
                if (width <= 0 || height <= 0) {
                    score -= 35
                    notes += "تعذر قراءة أبعاد الفيديو — قد يكون التغليف تالفاً."
                }
                if (durationMs <= 0L) {
                    score -= 25
                    notes += "المدة الزمنية غير مقروءة — يُنصح بإعادة التغليف."
                }
                if (!hasMoovFirst) {
                    score -= 10
                    notes += "ذرة moov في نهاية الملف (ليس Fast-Start) — قد يتأخر التشغيل المباشر عبر الويب."
                }
                if (metaTags.isNotEmpty()) {
                    notes += "تم رصد ${metaTags.size} بيانات وصفية قد تكشف الموقع أو نوع الجهاز."
                }
                if (videoCodec.contains("av1", ignoreCase = true) || videoCodec.contains("vp9", ignoreCase = true)) {
                    notes += "الترميز ($videoCodec) قد يكون غير مدعوم مباشرة في بعض منصات التواصل القديمة."
                }
                if (notes.isEmpty()) {
                    notes += "ملف سليم تماماً ومغلف بمعيار MP4 متوافق للبث المباشر والمونتاج."
                }

                MediaHealthReport(
                    uriString = uriString,
                    displayName = cleanName,
                    width = width.coerceAtLeast(1),
                    height = height.coerceAtLeast(1),
                    rotationDegrees = rotation,
                    fps = fps.coerceIn(1f, 240f),
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    videoBitrateBps = videoBitrate,
                    audioBitrateBps = audioBitrate,
                    audioSampleRateHz = sampleRate,
                    audioChannels = channels,
                    durationMs = durationMs,
                    sizeBytes = sizeBytes,
                    sha256Hex = sha256,
                    hasMoovFirst = hasMoovFirst,
                    containerType = containerType,
                    metadataTagsFound = metaTags,
                    healthScore = score.coerceIn(10, 100),
                    healthNotes = notes
                )
            }
        }

    /**
     * Repairs broken MP4/MKV headers/sync and moves `moov` atom to the beginning cleanly.
     */
    suspend fun repairContainerAndFastStart(sourceUriString: String, saveFolderUri: String = ""): Result<LosslessOperationOutput> =
        withContext(Dispatchers.IO) {
            runCatching {
                val remuxed = losslessTools.remuxContainerLossless(
                    videoUriString = sourceUriString,
                    targetFormat = com.example.data.stage8.LosslessContainerFormat.MP4,
                    saveFolderUri = ""
                ).getOrThrow()
                val remuxUri = remuxed.outputUris.firstOrNull()
                    ?: throw IllegalStateException("تعذر إصلاح الحاوية")
                val fsResult = losslessTools.optimizeMp4FastStart(remuxUri, saveFolderUri).getOrThrow()
                fsResult.copy(note = "تم إعادة بناء التغليف وإصلاح التزامن + تفعيل Fast-Start بنجاح")
            }
        }

    /**
     * One-tap Auto-Fix for Social Platform Compliance: crops aspect if required, limits duration,
     * converts to H.264/AAC, and compresses safely under the platform's MB threshold.
     */
    @OptIn(UnstableApi::class)
    suspend fun autoFixForPlatform(
        sourceUriString: String,
        compliance: PlatformComplianceResult,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> {
        val platform = compliance.platform
        val workDir = File(context.cacheDir, "pfix_${System.currentTimeMillis()}").apply { mkdirs() }
        val outName = "${platform.name}_${System.currentTimeMillis()}.mp4"
        val outFile = File(workDir, outName)

        return try {
            onProgress(10)
            val mediaBuilder = MediaItem.Builder().setUri(Uri.parse(sourceUriString))
            compliance.recommendedMaxDurationMs?.let { maxDur ->
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(maxDur)
                        .build()
                )
            }

            val videoEffects = mutableListOf<Effect>()
            if (compliance.requiresVerticalCrop) {
                videoEffects += Presentation.createForAspectRatio(
                    9f / 16f,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            }
            if (compliance.recommendedMaxHeight > 0) {
                videoEffects += Presentation.createForHeight(compliance.recommendedMaxHeight)
            }

            val edited = EditedMediaItem.Builder(mediaBuilder.build())
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
            val composition = Composition.Builder(EditedMediaItemSequence(listOf(edited))).build()

            val targetBps = if (compliance.recommendedMaxMb != null) {
                val durSec = ((compliance.recommendedMaxDurationMs ?: 30_000L) / 1000.0).coerceAtLeast(1.0)
                val bits = compliance.recommendedMaxMb * 1024.0 * 1024.0 * 8.0 * 0.88
                (bits / durSec - 128_000.0).toInt().coerceIn(500_000, 6_000_000)
            } else {
                4_500_000
            }

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder().setBitrate(targetBps).build()
                )
                .build()

            val txRes = suspendCancellableCoroutine<Result<Unit>> { cont ->
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(Result.success(Unit))
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            if (cont.isActive) cont.resume(Result.failure(exportException))
                        }
                    })
                    .build()
                transformer.start(composition, outFile.absolutePath)
                cont.invokeOnCancellation { transformer.cancel() }
            }
            if (txRes.isFailure || !outFile.exists()) {
                throw txRes.exceptionOrNull() ?: IllegalStateException("تعذر الإصلاح التلقائي للمنصة")
            }
            onProgress(95)

            val savedUri = withContext(Dispatchers.IO) {
                losslessTools.saveVideoOrContainerToStorage(outFile, outName, "video/mp4", saveFolderUri)
            } ?: throw IllegalStateException("فشل حفظ الفيديو المهيأ للمنصة")

            onProgress(100)
            Result.success(
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outFile.length(),
                    note = "تم تجهيز الفيديو متوافقاً بالكامل مع معايير ${platform.labelAr}"
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * Strips EXIF / GPS / Device / Encoder metadata cleanly using MediaMuxer track stream copy +
     * ISO-BMFF `udta`/`meta` atom removal without re-encoding video or audio.
     */
    suspend fun stripMetadataLossless(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val workDir = File(context.cacheDir, "strip_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val srcFile = File(workDir, "src.mp4")
                context.contentResolver.openInputStream(Uri.parse(sourceUriString))?.use { inp ->
                    srcFile.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("تعذر قراءة الملف المصدر")

                val muxClean = File(workDir, "muxed.mp4")
                val extractor = MediaExtractor()
                var muxer: MediaMuxer? = null
                var started = false
                try {
                    extractor.setDataSource(srcFile.absolutePath)
                    muxer = MediaMuxer(muxClean.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val trackMap = mutableMapOf<Int, Int>()
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        }
                    }
                    if (trackMap.isEmpty()) throw IllegalStateException("لا توجد مسارات وسائط صالحة")
                    muxer.start()
                    started = true
                    val buf = ByteBuffer.allocate(1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var baseUs = -1L
                    while (true) {
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) break
                        val pts = extractor.sampleTime
                        if (baseUs < 0) baseUs = pts
                        val dst = trackMap[extractor.sampleTrackIndex]
                        if (dst != null) {
                            info.set(
                                0,
                                sz,
                                (pts - baseUs).coerceAtLeast(0L),
                                com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                            )
                            muxer.writeSampleData(dst, buf, info)
                        }
                        extractor.advance()
                    }
                } finally {
                    runCatching { extractor.release() }
                    if (started) runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                val finalName = "PrivacyClean_${System.currentTimeMillis()}.mp4"
                val finalFile = File(workDir, finalName)
                val removedBoxes = Mp4MetadataStripper.stripPrivacyAtoms(muxClean, finalFile)
                val savedUri = losslessTools.saveVideoOrContainerToStorage(finalFile, finalName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ النسخة الخالية من البيانات الوصفية")

                val summary = if (removedBoxes.isNotEmpty()) {
                    "تم حذف GPS والبيانات الوصفية (${removedBoxes.joinToString(", ")}) بدون إعادة ترميز"
                } else {
                    "تم إنشاء نسخة نظيفة تماماً خالية من GPS وبيانات الجهاز والكاميرا"
                }
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(finalName),
                    totalOutputBytes = finalFile.length(),
                    note = summary
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    /**
     * Lossless Live Audio Sync Fine-Tuner export: shifts audio PTS relative to video by [audioOffsetMs]
     * (-2000ms .. +2000ms) using MediaMuxer without re-encoding video or audio!
     */
    suspend fun fineTuneAudioSyncLossless(
        sourceUriString: String,
        audioOffsetMs: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val offsetUs = audioOffsetMs.coerceIn(-2000, 2000) * 1000L
            val workDir = File(context.cacheDir, "sync_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val outName = "Synced_${if (audioOffsetMs >= 0) "+${audioOffsetMs}" else audioOffsetMs}ms_${System.currentTimeMillis()}.mp4"
                val outFile = File(workDir, outName)
                val extractor = MediaExtractor()
                var muxer: MediaMuxer? = null
                var started = false
                try {
                    extractor.setDataSource(context, Uri.parse(sourceUriString), null)
                    muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    var videoSrc = -1
                    var audioSrc = -1
                    val trackMap = mutableMapOf<Int, Int>()
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") && videoSrc < 0) {
                            videoSrc = i
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        } else if (mime.startsWith("audio/") && audioSrc < 0) {
                            audioSrc = i
                            extractor.selectTrack(i)
                            trackMap[i] = muxer.addTrack(fmt)
                        }
                    }
                    if (videoSrc < 0 || audioSrc < 0) {
                        throw IllegalStateException("يجب أن يحتوي الفيديو على مسار فيديو ومسار صوت معاً")
                    }
                    muxer.start()
                    started = true

                    val buf = ByteBuffer.allocate(1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    var baseUs = -1L
                    var lastAudioPtsUs = -1L
                    var lastVideoPtsUs = -1L

                    while (true) {
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) break
                        val rawPts = extractor.sampleTime
                        if (baseUs < 0L) baseUs = rawPts
                        val relPts = (rawPts - baseUs).coerceAtLeast(0L)
                        val src = extractor.sampleTrackIndex
                        val dst = trackMap[src]
                        if (dst != null) {
                            if (src == audioSrc) {
                                val shifted = relPts + offsetUs
                                if (shifted >= 0L && shifted > lastAudioPtsUs) {
                                    lastAudioPtsUs = shifted
                                    info.set(
                                        0,
                                        sz,
                                        shifted,
                                        com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                                    )
                                    muxer.writeSampleData(dst, buf, info)
                                }
                            } else {
                                val safeV = max(relPts, lastVideoPtsUs + 1L)
                                lastVideoPtsUs = safeV
                                info.set(
                                    0,
                                    sz,
                                    safeV,
                                    com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                                )
                                muxer.writeSampleData(dst, buf, info)
                            }
                        }
                        extractor.advance()
                    }
                } finally {
                    runCatching { extractor.release() }
                    if (started) runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                val savedUri = losslessTools.saveVideoOrContainerToStorage(outFile, outName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ الفيديو بعد ضبط التزامن")

                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outFile.length(),
                    note = "تم تعديل تزامن الصوت بمقدار ${audioOffsetMs}ms بدون إعادة ترميز"
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    /**
     * Generates a complete Social Publish Kit in one organized folder:
     * Video MP4 + Cover PNG + YouTube Chapters (.txt) + Subtitles (.srt).
     */
    suspend fun generateSocialPublishKit(
        kitTitle: String,
        videoUriString: String,
        coverBitmap: Bitmap?,
        chaptersText: String,
        srtText: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val safeTitle = kitTitle.trim().replace(Regex("""[^\w\u0600-\u06FF_-]+"""), "_").ifBlank { "PublishKit" }
            val folderName = "${safeTitle}_${System.currentTimeMillis() % 100000}"

            val cleanChapters = chaptersText.trim().ifBlank {
                "00:00 المقدمة\n00:15 النقطة الرئيسية\n00:45 الخلاصة"
            }
            val cleanSrt = srtText.trim().ifBlank {
                "1\n00:00:00,000 --> 00:00:04,000\n$kitTitle\n"
            }

            val exportedUris = mutableListOf<String>()
            val exportedNames = mutableListOf<String>()
            var totalBytes = 0L

            if (saveFolderUri.isNotBlank()) {
                val rootTree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                    ?: throw IllegalStateException("تعذر الوصول للمجلد المحدد")
                val kitDir = rootTree.createDirectory(folderName)
                    ?: throw IllegalStateException("تعذر إنشاء مجلد حزمة النشر")

                kitDir.createFile("video/mp4", "$safeTitle.mp4")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        context.contentResolver.openInputStream(Uri.parse(videoUriString))?.use { inp ->
                            totalBytes += inp.copyTo(out)
                        }
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "$safeTitle.mp4"
                }

                if (coverBitmap != null) {
                    kitDir.createFile("image/png", "${safeTitle}_Cover.png")?.let { f ->
                        context.contentResolver.openOutputStream(f.uri)?.use { out ->
                            coverBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        }
                        exportedUris += f.uri.toString()
                        exportedNames += "${safeTitle}_Cover.png"
                    }
                }

                kitDir.createFile("text/plain", "${safeTitle}_Chapters.txt")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        out.write(cleanChapters.toByteArray(Charsets.UTF_8))
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "${safeTitle}_Chapters.txt"
                }

                kitDir.createFile("application/x-subrip", "$safeTitle.srt")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        out.write(cleanSrt.toByteArray(Charsets.UTF_8))
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "$safeTitle.srt"
                }

                LosslessOperationOutput(
                    outputUris = exportedUris,
                    outputNames = exportedNames,
                    totalOutputBytes = totalBytes,
                    note = "تم تصدير حزمة النشر الكاملة داخل مجلد: $folderName"
                )
            } else {
                // Save neatly inside Documents/Vidyohatek/PublishKits/<folderName>/ on Android 10+ via MediaStore
                val relSub = "${Environment.DIRECTORY_DOCUMENTS}/Vidyohatek/PublishKits/$folderName"
                saveTextToMediaStore(relSub, "${safeTitle}_Chapters.txt", "text/plain", cleanChapters)?.let {
                    exportedUris += it; exportedNames += "${safeTitle}_Chapters.txt"
                }
                saveTextToMediaStore(relSub, "$safeTitle.srt", "text/plain", cleanSrt)?.let {
                    exportedUris += it; exportedNames += "$safeTitle.srt"
                }
                if (coverBitmap != null) {
                    saveCoverPng(relSub, "${safeTitle}_Cover.png", coverBitmap)?.let {
                        exportedUris += it; exportedNames += "${safeTitle}_Cover.png"
                    }
                }
                saveVideoToDocumentsOrMovies(relSub, "$safeTitle.mp4", videoUriString)?.let { (uri, bytes) ->
                    exportedUris += uri; exportedNames += "$safeTitle.mp4"; totalBytes += bytes
                }

                LosslessOperationOutput(
                    outputUris = exportedUris,
                    outputNames = exportedNames,
                    totalOutputBytes = totalBytes,
                    note = "تم حفظ حزمة النشر الكاملة في Documents/Vidyohatek/PublishKits/$folderName (${exportedNames.size} ملفات)"
                )
            }
        }
    }

    private fun saveTextToMediaStore(relPath: String, name: String, mime: String, text: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), relPath.substringAfter("Documents/")).apply { mkdirs() }
            val f = File(dir, name).apply { writeText(text) }
            Uri.fromFile(f).toString()
        }
    }

    private fun saveCoverPng(relPath: String, name: String, bmp: Bitmap): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek/PublishKits")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), relPath.substringAfter("Documents/")).apply { mkdirs() }
            val f = File(dir, name)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(f).toString()
        }
    }

    private fun saveVideoToDocumentsOrMovies(relPath: String, name: String, srcUri: String): Pair<String, Long>? {
        val temp = File(context.cacheDir, "kit_$name")
        var copied = 0L
        context.contentResolver.openInputStream(Uri.parse(srcUri))?.use { inp ->
            temp.outputStream().use { out -> copied = inp.copyTo(out) }
        }
        val uri = losslessTools.saveVideoOrContainerToStorage(temp, name, "video/mp4", "")
        temp.delete()
        return uri?.let { it to copied }
    }

    private fun computeSha256(uri: Uri, onLength: (Long) -> Unit): String {
        val md = MessageDigest.getInstance("SHA-256")
        var total = 0L
        context.contentResolver.openInputStream(uri)?.use { inp ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val r = inp.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
                total += r
            }
        }
        onLength(total)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /**
         * Pure rule-engine for Pre-Upload Social Platform Compliance checking.
         */
        fun evaluatePlatformCompliance(
            report: MediaHealthReport,
            platform: TargetSocialPlatform
        ): PlatformComplianceResult {
            val issues = mutableListOf<ComplianceIssue>()
            var needsCrop = false
            var maxHeight = 0
            var maxMb: Float? = null
            var maxDur: Long? = null

            val actualMb = report.sizeBytes / (1024f * 1024f)
            if (actualMb > platform.maxSizeMb) {
                issues += ComplianceIssue(
                    "SIZE_EXCEEDED",
                    "الحجم الحالي (${String.format(java.util.Locale.US, "%.1f", actualMb)} MB) يتجاوز حد ${platform.labelAr} (${platform.maxSizeMb.toInt()} MB).",
                    isBlocker = true
                )
                maxMb = (platform.maxSizeMb * 0.9f).coerceAtLeast(2f)
            }

            if (report.durationMs > platform.maxDurationMs) {
                issues += ComplianceIssue(
                    "DURATION_EXCEEDED",
                    "المدة (${report.durationMs / 1000}ث) تتجاوز الحد الأقصى (${platform.maxDurationMs / 1000}ث).",
                    isBlocker = true
                )
                maxDur = platform.maxDurationMs
            }

            if (platform.enforceVerticalAspect) {
                val aspectDiff = abs(report.aspectRatio - platform.targetAspect)
                if (aspectDiff > 0.14f) {
                    issues += ComplianceIssue(
                        "ASPECT_NOT_VERTICAL",
                        "نسبة العرض الحالية (${report.effectiveWidth}×${report.effectiveHeight}) ليست 9:16 المطلوبة لـ ${platform.labelAr}.",
                        isBlocker = true
                    )
                    needsCrop = true
                }
            }

            if (report.effectiveHeight > platform.recommendedHeight) {
                issues += ComplianceIssue(
                    "RES_HIGH",
                    "الدقة أعلى من الموصى به (${platform.recommendedWidth}×${platform.recommendedHeight}) وقد تخفض المنصة جودته.",
                    isBlocker = false
                )
                maxHeight = platform.recommendedHeight
            }

            val codecLowCompat = report.videoCodec.contains("av1", true) ||
                report.videoCodec.contains("av01", true) ||
                report.videoCodec.contains("vp9", true) ||
                report.videoCodec.contains("mpeg4", true)
            if (codecLowCompat) {
                issues += ComplianceIssue(
                    "CODEC_REENCODE",
                    "الترميز (${report.videoCodec}) يُفضّل تحويله إلى H.264 لضمان عدم تأثر الألوان وجودة الرفع.",
                    isBlocker = false
                )
            }

            if (!report.hasMoovFirst) {
                issues += ComplianceIssue(
                    "NOT_FASTSTART",
                    "ذرة moov ليست في مقدمة الملف (ميزة Fast-Start تسرّع المعاينة والرفع).",
                    isBlocker = false
                )
            }

            val hasBlockers = issues.any { it.isBlocker }
            return PlatformComplianceResult(
                platform = platform,
                isCompliant = !hasBlockers && issues.isEmpty(),
                issues = issues,
                recommendedCodec = VideoCompressionCodec.H264_AVC,
                recommendedMaxHeight = if (maxHeight > 0) maxHeight else platform.recommendedHeight,
                recommendedMaxMb = maxMb,
                requiresVerticalCrop = needsCrop,
                recommendedMaxDurationMs = maxDur
            )
        }
    }
}
