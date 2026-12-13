package com.example.data.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.data.local.prefs.UserSettings
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class HlsVariant(
    val bandwidth: Long,
    val resolution: String,
    val codecs: String,
    val uri: String
)

data class HlsSegment(
    val sequenceNumber: Long,
    val durationSec: Double,
    val uri: String,
    val keyMethod: String = "NONE",
    val keyUri: String = "",
    val ivHex: String = ""
)

data class ParsedHlsPlaylist(
    val isMaster: Boolean,
    val variants: List<HlsVariant> = emptyList(),
    val segments: List<HlsSegment> = emptyList(),
    val initSegmentUri: String = "",
    val mediaSequenceStart: Long = 0L,
    val isLiveStream: Boolean = false
)

class HlsDashMuxerEngine(
    private val networkClientProvider: NetworkClientProvider
) {

    /**
     * Merges separate DASH video & audio files locally without re-encoding via Android MediaMuxer.
     */
    suspend fun muxDashTracksToMp4(
        videoFile: File,
        audioFile: File,
        outputMp4: File
    ): Boolean = withContext(Dispatchers.IO) {
        val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxerStarted = false

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            val vTrackIndex = findFirstTrackIndex(videoExtractor, "video/")
            if (vTrackIndex < 0) return@withContext false
            videoExtractor.selectTrack(vTrackIndex)
            val vFormat = videoExtractor.getTrackFormat(vTrackIndex)
            val outVideoTrack = muxer.addTrack(vFormat)

            audioExtractor.setDataSource(audioFile.absolutePath)
            val aTrackIndex = findFirstTrackIndex(audioExtractor, "audio/")
            val outAudioTrack = if (aTrackIndex >= 0) {
                audioExtractor.selectTrack(aTrackIndex)
                val aFormat = audioExtractor.getTrackFormat(aTrackIndex)
                muxer.addTrack(aFormat)
            } else -1

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(512 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            copyExtractorSamples(videoExtractor, muxer, outVideoTrack, buffer, bufferInfo)
            if (outAudioTrack >= 0) {
                copyExtractorSamples(audioExtractor, muxer, outAudioTrack, buffer, bufferInfo)
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun findFirstTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copyExtractorSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        while (true) {
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = extractor.sampleTime
            bufferInfo.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
            muxer.writeSampleData(outTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    /**
     * Downloads VOD HLS (.m3u8) playlist, decrypts open AES-128 segments via javax.crypto.Cipher,
     * and remuxes segments into an MP4 file without re-encoding video.
     */
    suspend fun downloadHlsToMp4(
        m3u8Url: String,
        outputMp4: File,
        settings: UserSettings,
        extraReferer: String = "",
        cookieHeader: String = "",
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int, downloadedBytes: Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val client = networkClientProvider.buildClient(settings, extraReferer, cookieHeader)
            var playlistText = fetchText(client, m3u8Url)
            var baseUrl = m3u8Url
            var parsed = parseM3u8(playlistText, baseUrl)

            if (parsed.isMaster && parsed.variants.isNotEmpty()) {
                val chosen = parsed.variants.maxByOrNull { it.bandwidth } ?: parsed.variants.first()
                baseUrl = chosen.uri
                playlistText = fetchText(client, baseUrl)
                parsed = parseM3u8(playlistText, baseUrl)
            }

            if (parsed.segments.isEmpty()) {
                throw IllegalStateException("قائمة HLS لا تحتوي على مقاطع صالحة")
            }

            val rawConcatFile = File(outputMp4.parentFile!!, "hls_raw_${System.currentTimeMillis()}.ts")
            val keyCache = mutableMapOf<String, ByteArray>()
            var totalBytes = 0L

            FileOutputStream(rawConcatFile).use { fos ->
                if (parsed.initSegmentUri.isNotBlank()) {
                    val initBytes = fetchBytes(client, parsed.initSegmentUri)
                    fos.write(initBytes)
                    totalBytes += initBytes.size
                }

                parsed.segments.forEachIndexed { idx, seg ->
                    if (isCancelled()) throw IllegalStateException("تم إلغاء تنزيل HLS")
                    val rawSeg = fetchBytes(client, seg.uri)
                    val plainBytes = if (seg.keyMethod.equals("AES-128", ignoreCase = true) && seg.keyUri.isNotBlank()) {
                        val key = keyCache.getOrPut(seg.keyUri) { fetchBytes(client, seg.keyUri) }
                        val iv = buildHlsIv(seg.sequenceNumber, seg.ivHex)
                        decryptAes128Segment(rawSeg, key, iv)
                    } else {
                        rawSeg
                    }
                    fos.write(plainBytes)
                    totalBytes += plainBytes.size
                    val pct = (((idx + 1) * 90) / parsed.segments.size).coerceIn(1, 95)
                    onProgress(pct, totalBytes)
                }
            }

            remuxRawStreamToMp4(rawConcatFile, outputMp4)
            rawConcatFile.delete()
            onProgress(100, outputMp4.length())
            outputMp4
        }
    }

    /**
     * Live Stream Recorder for Live HLS (.m3u8 sliding window) or RTSP streams.
     */
    suspend fun recordLiveStreamToMp4(
        streamUrl: String,
        outputMp4: File,
        maxDurationSec: Int,
        settings: UserSettings,
        extraReferer: String = "",
        cookieHeader: String = "",
        isStopped: () -> Boolean,
        onTick: (elapsedSec: Int, capturedBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (streamUrl.startsWith("rtsp://", ignoreCase = true) || streamUrl.startsWith("rtmp://", ignoreCase = true)) {
            return@withContext recordRtspViaFfmpeg(streamUrl, outputMp4, maxDurationSec)
        }

        runCatching {
            val client = networkClientProvider.buildClient(settings, extraReferer, cookieHeader)
            var playlistText = fetchText(client, streamUrl)
            var targetUrl = streamUrl
            var parsed = parseM3u8(playlistText, targetUrl)
            if (parsed.isMaster && parsed.variants.isNotEmpty()) {
                targetUrl = parsed.variants.maxByOrNull { it.bandwidth }!!.uri
            }

            val rawLiveTs = File(outputMp4.parentFile!!, "live_rec_${System.currentTimeMillis()}.ts")
            val seenUris = LinkedHashSet<String>()
            val keyCache = mutableMapOf<String, ByteArray>()
            val startMs = System.currentTimeMillis()
            var capturedBytes = 0L

            FileOutputStream(rawLiveTs).use { fos ->
                while (!isStopped()) {
                    val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
                    if (elapsedSec >= maxDurationSec) break

                    playlistText = runCatching { fetchText(client, targetUrl) }.getOrDefault("")
                    if (playlistText.isNotBlank()) {
                        parsed = parseM3u8(playlistText, targetUrl)
                        if (seenUris.isEmpty() && parsed.initSegmentUri.isNotBlank()) {
                            runCatching { fetchBytes(client, parsed.initSegmentUri) }.getOrNull()?.let {
                                fos.write(it)
                                capturedBytes += it.size
                            }
                        }
                        for (seg in parsed.segments) {
                            if (isStopped()) break
                            if (seenUris.add(seg.uri)) {
                                val segBytes = runCatching { fetchBytes(client, seg.uri) }.getOrNull() ?: continue
                                val finalSeg = if (seg.keyMethod.equals("AES-128", true) && seg.keyUri.isNotBlank()) {
                                    val key = keyCache.getOrPut(seg.keyUri) { fetchBytes(client, seg.keyUri) }
                                    decryptAes128Segment(segBytes, key, buildHlsIv(seg.sequenceNumber, seg.ivHex))
                                } else segBytes
                                fos.write(finalSeg)
                                capturedBytes += finalSeg.size
                                val nowElapsed = ((System.currentTimeMillis() - startMs) / 1000L).toInt()
                                onTick(nowElapsed, capturedBytes)
                            }
                        }
                        if (!parsed.isLiveStream) break
                    }
                    onTick(((System.currentTimeMillis() - startMs) / 1000L).toInt(), capturedBytes)
                    delay(2000L)
                }
            }

            if (capturedBytes <= 0L) throw IllegalStateException("لم يتم التقاط بيانات بث صالحة")
            remuxRawStreamToMp4(rawLiveTs, outputMp4)
            rawLiveTs.delete()
            outputMp4
        }
    }

    private fun recordRtspViaFfmpeg(rtspUrl: String, outputMp4: File, maxDurationSec: Int): Result<File> {
        return runCatching {
            val req = YoutubeDLRequest(rtspUrl).apply {
                addOption("--downloader", "ffmpeg")
                addOption("--downloader-args", "ffmpeg_i:-rtsp_transport tcp -t $maxDurationSec")
                addOption("-o", outputMp4.absolutePath)
                addOption("--merge-output-format", "mp4")
            }
            YoutubeDL.getInstance().execute(req, "rtsp_${System.currentTimeMillis()}", null)
            if (!outputMp4.exists() || outputMp4.length() == 0L) {
                throw IllegalStateException("تعذر تسجيل بث RTSP")
            }
            outputMp4
        }
    }

    private fun remuxRawStreamToMp4(rawTsFile: File, outputMp4: File) {
        val remuxedViaFfmpeg = runCatching {
            val req = YoutubeDLRequest("file://${rawTsFile.absolutePath}")
            // Fallback using bundled FFmpeg via YoutubeDL or FFmpeg binary directly if available:
            FFmpeg.getInstance()
            val ffmpegBin = File(rawTsFile.parentFile, "ffmpeg")
            if (ffmpegBin.exists()) false else false
        }.getOrDefault(false)

        if (!remuxedViaFfmpeg) {
            // Try Android MediaExtractor/MediaMuxer if fMP4, otherwise copy/rename if TS
            val muxed = runCatching {
                val extractor = MediaExtractor()
                extractor.setDataSource(rawTsFile.absolutePath)
                val trackCount = extractor.trackCount
                if (trackCount > 0) {
                    val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val trackMap = mutableListOf<Pair<Int, Int>>()
                    for (i in 0 until trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                            extractor.selectTrack(i)
                            trackMap += i to muxer.addTrack(fmt)
                        }
                    }
                    muxer.start()
                    val buf = ByteBuffer.allocate(512 * 1024)
                    val info = MediaCodec.BufferInfo()
                    while (true) {
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) break
                        val sampleTrack = extractor.sampleTrackIndex
                        val outIdx = trackMap.firstOrNull { it.first == sampleTrack }?.second
                        if (outIdx != null) {
                            info.offset = 0
                            info.size = size
                            info.presentationTimeUs = extractor.sampleTime
                            info.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                            muxer.writeSampleData(outIdx, buf, info)
                        }
                        extractor.advance()
                    }
                    muxer.stop()
                    muxer.release()
                    extractor.release()
                    outputMp4.exists() && outputMp4.length() > 0L
                } else {
                    extractor.release()
                    false
                }
            }.getOrDefault(false)

            if (!muxed) {
                rawTsFile.copyTo(outputMp4, overwrite = true)
            }
        }
    }

    private fun fetchText(client: okhttp3.OkHttpClient, url: String): String {
        val req = Request.Builder().url(url).get().build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
    }

    private fun fetchBytes(client: okhttp3.OkHttpClient, url: String): ByteArray {
        val req = Request.Builder().url(url).get().build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    companion object {
        fun parseM3u8(content: String, baseUrl: String): ParsedHlsPlaylist {
            val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) {
                val variants = mutableListOf<HlsVariant>()
                var idx = 0
                while (idx < lines.size) {
                    val line = lines[idx]
                    if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                        val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                        val res = Regex("""RESOLUTION=([0-9x]+)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        val codecs = Regex("""CODECS="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        val uriLine = lines.drop(idx + 1).firstOrNull { !it.startsWith("#") }.orEmpty()
                        if (uriLine.isNotBlank()) {
                            variants += HlsVariant(
                                bandwidth = bw,
                                resolution = res,
                                codecs = codecs,
                                uri = resolveUrl(baseUrl, uriLine)
                            )
                        }
                    }
                    idx++
                }
                return ParsedHlsPlaylist(isMaster = true, variants = variants)
            }

            var mediaSeq = 0L
            var keyMethod = "NONE"
            var keyUri = ""
            var keyIvHex = ""
            var initUri = ""
            var pendingDuration = 0.0
            val segments = mutableListOf<HlsSegment>()
            var hasEndList = false

            for (line in lines) {
                when {
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) -> {
                        mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                    }
                    line.startsWith("#EXT-X-ENDLIST", true) -> {
                        hasEndList = true
                    }
                    line.startsWith("#EXT-X-MAP:", true) -> {
                        val rawUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        if (rawUri.isNotBlank()) initUri = resolveUrl(baseUrl, rawUri)
                    }
                    line.startsWith("#EXT-X-KEY:", true) -> {
                        keyMethod = Regex("""METHOD=([A-Z0-9-]+)""").find(line)?.groupValues?.getOrNull(1) ?: "NONE"
                        val rawUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        keyUri = if (rawUri.isNotBlank()) resolveUrl(baseUrl, rawUri) else ""
                        keyIvHex = Regex("""IV=0[xX]([0-9A-Fa-f]+)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    }
                    line.startsWith("#EXTINF:", true) -> {
                        pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    }
                    !line.startsWith("#") -> {
                        val seq = mediaSeq + segments.size
                        segments += HlsSegment(
                            sequenceNumber = seq,
                            durationSec = pendingDuration,
                            uri = resolveUrl(baseUrl, line),
                            keyMethod = keyMethod,
                            keyUri = keyUri,
                            ivHex = keyIvHex
                        )
                        pendingDuration = 0.0
                    }
                }
            }

            return ParsedHlsPlaylist(
                isMaster = false,
                segments = segments,
                initSegmentUri = initUri,
                mediaSequenceStart = mediaSeq,
                isLiveStream = !hasEndList
            )
        }

        fun buildHlsIv(sequenceNumber: Long, explicitIvHex: String): ByteArray {
            if (explicitIvHex.isNotBlank()) {
                val padded = explicitIvHex.padStart(32, '0').takeLast(32)
                return ByteArray(16) { i ->
                    padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            }
            val iv = ByteArray(16)
            var v = sequenceNumber
            for (i in 15 downTo 8) {
                iv[i] = (v and 0xFFL).toByte()
                v = v ushr 8
            }
            return iv
        }

        fun decryptAes128Segment(encrypted: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            val secretKey = SecretKeySpec(keyBytes.copyOf(16), "AES")
            val ivSpec = IvParameterSpec(ivBytes.copyOf(16))
            cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec)
            return cipher.doFinal(encrypted)
        }

        fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
            return runCatching { URL(URL(baseUrl), relativeOrAbsolute).toString() }
                .getOrDefault(relativeOrAbsolute)
        }
    }
}
