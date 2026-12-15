package com.example.data.local.stage9

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.suspendRunCatching
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.ComplianceIssue
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.MediaHealthReport
import com.example.data.model.PlatformComplianceResult
import com.example.data.model.TargetSocialPlatform
import com.example.data.model.VideoCompressionCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

class VideoDoctorAndComplianceEngine(
    private val context: Context,
    losslessTools: LosslessVideoToolsEngine
) {
    private val complianceAndRepairOps = VideoComplianceAndRepairOps(context, losslessTools)
    private val publishKitOps = SocialPublishKitOps(context, losslessTools)

    suspend fun inspectMediaHealth(uriString: String, displayNameHint: String = ""): Result<MediaHealthReport> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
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

    suspend fun repairContainerAndFastStart(sourceUriString: String, saveFolderUri: String = ""): Result<LosslessOperationOutput> =
        complianceAndRepairOps.repairContainerAndFastStart(sourceUriString, saveFolderUri)

    suspend fun autoFixForPlatform(
        sourceUriString: String,
        compliance: PlatformComplianceResult,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> =
        complianceAndRepairOps.autoFixForPlatform(sourceUriString, compliance, saveFolderUri, onProgress)

    suspend fun stripMetadataLossless(
        sourceUriString: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        complianceAndRepairOps.stripMetadataLossless(sourceUriString, saveFolderUri)

    suspend fun fineTuneAudioSyncLossless(
        sourceUriString: String,
        audioOffsetMs: Int,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        complianceAndRepairOps.fineTuneAudioSyncLossless(sourceUriString, audioOffsetMs, saveFolderUri)

    suspend fun generateSocialPublishKit(
        kitTitle: String,
        videoUriString: String,
        coverBitmap: Bitmap?,
        chaptersText: String,
        srtText: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> =
        publishKitOps.generateSocialPublishKit(kitTitle, videoUriString, coverBitmap, chaptersText, srtText, saveFolderUri)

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
