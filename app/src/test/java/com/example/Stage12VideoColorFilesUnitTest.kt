package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.remote.downloader.HlsDashMuxerEngine
import com.example.data.remote.downloader.SubtitleConverter
import com.example.data.remote.downloader.YoutubeDlEngine
import com.example.data.model.ChapterMarker
import com.example.data.local.editor.ColorMatchEngine
import com.example.data.local.editor.CubeLutParser
import com.example.data.model.EditableSubtitleCue
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.model.MotionOffsetSample
import com.example.data.model.NormalizedCropRect
import com.example.data.local.editor.PerspectiveMath
import com.example.data.model.PerspectiveWarpCorners
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.player.SubtitleParser
import com.example.data.local.stage8.CompressionEstimator
import com.example.data.model.CompressionResolutionPreset
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.VideoCompressionCodec
import com.example.data.model.MediaHealthReport
import com.example.data.model.TargetSocialPlatform
import com.example.data.local.stage9.VideoDoctorAndComplianceEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage12VideoColorFilesUnitTest {

    // 1. Target bitrate calculation for target file size
    @Test
    fun compressionEstimator_calculatesBitratesAndCapsAtBoundaries() {
        val target10Mb = CompressionEstimator.estimatePlan(
            durationMs = 60_000L,
            originalSizeBytes = 120L * 1024L * 1024L,
            codec = VideoCompressionCodec.H264_AVC,
            resolutionPreset = CompressionResolutionPreset.ORIGINAL,
            manualVideoBitrateKbps = 4_000,
            targetFileSizeMb = 10f,
            audioBitrateKbps = 128
        )
        assertTrue(target10Mb.estimatedSizeBytes <= (10.2f * 1024f * 1024f).toLong())
        assertTrue(target10Mb.calculatedVideoBitrateBps in 900_000..1_500_000)
        assertEquals(720, target10Mb.recommendedMaxHeight)

        // Very long video with tiny target size -> reduces audio bitrate to 64kbps & clamps video floor >= 180kbps
        val extremeTiny = CompressionEstimator.estimatePlan(
            durationMs = 1_200_000L, // 20 minutes
            originalSizeBytes = 600L * 1024L * 1024L,
            codec = VideoCompressionCodec.HEVC_H265,
            resolutionPreset = CompressionResolutionPreset.ORIGINAL,
            manualVideoBitrateKbps = 3_000,
            targetFileSizeMb = 15f,
            audioBitrateKbps = 192
        )
        assertEquals(64_000, extremeTiny.audioBitrateBps)
        assertTrue(extremeTiny.calculatedVideoBitrateBps >= 180_000)
        assertEquals(360, extremeTiny.recommendedMaxHeight)

        // Short clip with huge target caps video bitrate at 18 Mbps ceiling
        val highCap = CompressionEstimator.estimatePlan(
            durationMs = 4_000L,
            originalSizeBytes = 50L * 1024L * 1024L,
            codec = VideoCompressionCodec.H264_AVC,
            resolutionPreset = CompressionResolutionPreset.ORIGINAL,
            manualVideoBitrateKbps = 5_000,
            targetFileSizeMb = 100f
        )
        assertEquals(18_000_000, highCap.calculatedVideoBitrateBps)
        assertEquals(1080, highCap.recommendedMaxHeight)

        // Manual bitrate mode respects resolution preset and HEVC size advantage
        val manualHevc = CompressionEstimator.estimatePlan(
            durationMs = 30_000L,
            originalSizeBytes = 80L * 1024L * 1024L,
            codec = VideoCompressionCodec.HEVC_H265,
            resolutionPreset = CompressionResolutionPreset.P720,
            manualVideoBitrateKbps = 5_000,
            targetFileSizeMb = null
        )
        val manualH264 = CompressionEstimator.estimatePlan(
            durationMs = 30_000L,
            originalSizeBytes = 80L * 1024L * 1024L,
            codec = VideoCompressionCodec.H264_AVC,
            resolutionPreset = CompressionResolutionPreset.P720,
            manualVideoBitrateKbps = 5_000,
            targetFileSizeMb = null
        )
        assertEquals(720, manualHevc.recommendedMaxHeight)
        assertTrue(manualHevc.calculatedVideoBitrateBps < manualH264.calculatedVideoBitrateBps)
        assertTrue(manualHevc.estimatedSizeBytes < manualH264.estimatedSizeBytes)
    }

    // 2. Platform compliance rules (Shorts, TikTok, Reels, WhatsApp, Telegram)
    @Test
    fun platformComplianceRules_validateAllPlatformsIncludingRotationAndWarnings() {
        val compliantVertical = MediaHealthReport(
            uriString = "content://v/ok",
            displayName = "reel.mp4",
            width = 1280,
            height = 720,
            rotationDegrees = 90, // rotated 1280x720 -> effective 720x1280 (9:16, meets WhatsApp 720p cap)
            fps = 30f,
            videoCodec = "video/avc",
            audioCodec = "audio/mp4a-latm",
            videoBitrateBps = 2_500_000L,
            audioBitrateBps = 128_000L,
            audioSampleRateHz = 44100,
            audioChannels = 2,
            durationMs = 25_000L,
            sizeBytes = 10L * 1024L * 1024L,
            sha256Hex = "0".repeat(64),
            hasMoovFirst = true,
            containerType = "ISO-BMFF (MP4/MOV)",
            metadataTagsFound = emptyList(),
            healthScore = 100,
            healthNotes = emptyList()
        )
        listOf(
            TargetSocialPlatform.YOUTUBE_SHORTS,
            TargetSocialPlatform.TIKTOK,
            TargetSocialPlatform.INSTAGRAM_REELS,
            TargetSocialPlatform.WHATSAPP_STATUS
        ).forEach { platform ->
            val res = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(compliantVertical, platform)
            assertTrue("Expected ${platform.name} compliant, issues=${res.issues}", res.isCompliant)
            assertFalse(res.requiresVerticalCrop)
        }

        // Telegram recommends 1920x1080 landscape (does not require vertical aspect)
        val compliantLandscape = compliantVertical.copy(width = 1920, height = 1080, rotationDegrees = 0)
        val telegramOk = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(compliantLandscape, TargetSocialPlatform.TELEGRAM_VIDEO)
        assertTrue("Expected TELEGRAM_VIDEO compliant for 1920x1080, issues=${telegramOk.issues}", telegramOk.isCompliant)
        assertFalse(telegramOk.requiresVerticalCrop)

        // 1080x1920 triggers non-blocker RES_HIGH warning on WhatsApp (recommended 720x1280)
        val hdWhatsapp = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(
            compliantVertical.copy(width = 1920, height = 1080),
            TargetSocialPlatform.WHATSAPP_STATUS
        )
        assertFalse(hdWhatsapp.isCompliant)
        assertTrue(hdWhatsapp.issues.any { it.code == "RES_HIGH" && !it.isBlocker })

        // Adversarial 4K AV1 landscape non-fast-start large long video
        val problematic = compliantVertical.copy(
            width = 3840,
            height = 2160,
            rotationDegrees = 0,
            videoCodec = "video/av01",
            durationMs = 200_000L,
            sizeBytes = 620L * 1024L * 1024L,
            hasMoovFirst = false
        )
        val reels = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(problematic, TargetSocialPlatform.INSTAGRAM_REELS)
        assertFalse(reels.isCompliant)
        assertTrue(reels.requiresVerticalCrop)
        assertTrue(reels.issues.any { it.code == "SIZE_EXCEEDED" && it.isBlocker })
        assertTrue(reels.issues.any { it.code == "DURATION_EXCEEDED" && it.isBlocker })
        assertTrue(reels.issues.any { it.code == "ASPECT_NOT_VERTICAL" && it.isBlocker })
        assertTrue(reels.issues.any { it.code == "RES_HIGH" && !it.isBlocker })
        assertTrue(reels.issues.any { it.code == "CODEC_REENCODE" && !it.isBlocker })
        assertTrue(reels.issues.any { it.code == "NOT_FASTSTART" && !it.isBlocker })
    }

    // 3. Perceptual dHash & Hamming comparison
    @Test
    fun perceptualDHash_preservesGradientUnderBrightnessScalingAndSeparatesDifferentFrames() {
        // Horizontal ascending gradient across 9 columns x 8 rows
        val asc = IntArray(72) { idx ->
            val x = idx % 9
            20 + x * 18
        }
        // Brighter/contrast-scaled version preserves gradient direction -> identical dHash
        val ascScaled = IntArray(72) { idx ->
            val x = idx % 9
            (55 + x * 22).coerceAtMost(255)
        }
        // Horizontal descending gradient (inverted direction)
        val desc = IntArray(72) { idx ->
            val x = idx % 9
            230 - x * 22
        }

        val hAsc = DuplicateDetectorEngine.computeDHashFromLuma(asc)
        val hAscScaled = DuplicateDetectorEngine.computeDHashFromLuma(ascScaled)
        val hDesc = DuplicateDetectorEngine.computeDHashFromLuma(desc)

        assertEquals(0, DuplicateDetectorEngine.hammingDistance(hAsc, hAscScaled))
        assertEquals(64, DuplicateDetectorEngine.hammingDistance(hAsc, hDesc))

        val avgDistSame = DuplicateDetectorEngine.compareFrameSignatures(
            listOf(hAsc, hAscScaled),
            listOf(hAscScaled, hAsc)
        )
        assertEquals(0, avgDistSame)
        assertEquals(64, DuplicateDetectorEngine.compareFrameSignatures(emptyList(), listOf(hAsc)))
    }

    // 4. Scene Change Luma Delta & Black / Frozen frame analyzer
    @Test
    fun videoAnalyzer_sceneCutsBlackAndFrozenDetection_handlesContiguousMergeAndEmpty() {
        val emptyRes = VideoAnalyzerEngine.analyzeLumaSequence(emptyList(), 5_000L)
        assertTrue(emptyRes.sceneCutTimestampsMs.isEmpty())
        assertTrue(emptyRes.badSegments.isEmpty())

        val black = IntArray(24 * 16) { 8 }
        val shotA1 = IntArray(24 * 16) { 60 }
        val shotA2 = IntArray(24 * 16) { 61 } // frozen diff = 1.0 < 2.2
        val shotA3 = IntArray(24 * 16) { 61 } // contiguous frozen
        val shotB = IntArray(24 * 16) { 170 } // scene cut: diff = 109 > 38
        val endBlack = IntArray(24 * 16) { 4 }

        val samples = listOf(
            0L to black,
            500L to shotA1,
            1_000L to shotA2,
            1_500L to shotA3,
            2_000L to shotB,
            2_500L to endBlack
        )
        val res = VideoAnalyzerEngine.analyzeLumaSequence(samples, totalDurationMs = 3_000L)

        assertEquals(listOf(2_000L), res.sceneCutTimestampsMs)
        // Frozen frames at 1000..1500 and 1500..2000 merge into a single segment
        val frozenMerged = res.badSegments.filter { it.reasonAr.contains("متجمدة") }
        assertEquals(1, frozenMerged.size)
        assertEquals(1_000L, frozenMerged.first().startMs)
        assertEquals(2_000L, frozenMerged.first().endMs)
        assertEquals(500L, res.suggestedActiveStartMs)
        assertTrue(res.suggestedActiveEndMs <= 2_500L)
        assertEquals(110.0, VideoAnalyzerEngine.meanAbsDiff(shotA1, shotB), 0.01)
    }

    // 5. Black Bars Auto-Cropper (Letterbox & Pillarbox)
    @Test
    fun blackBarAutoCrop_detectsLetterboxPillarboxAndCleanFramesAccurately() {
        // 1) Letterbox 64x64 frame: top 12 rows black, bottom 12 rows black, middle bright
        val letterbox = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 64) {
                val color = if (y < 12 || y >= 52) Color.rgb(4, 4, 4) else Color.rgb(180, 170, 160)
                for (x in 0 until 64) setPixel(x, y, color)
            }
        }
        val letterRect = VideoAnalyzerEngine.detectBlackBarRectFromFrames(listOf(letterbox))
        assertEquals(0f, letterRect.left, 0.001f)
        assertEquals(1f, letterRect.right, 0.001f)
        assertEquals(12f / 64f, letterRect.top, 0.001f)
        assertEquals(1f - 12f / 64f, letterRect.bottom, 0.001f)

        // 2) Pillarbox 64x64 frame: left 10 cols black, right 8 cols black
        val pillarbox = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    val color = if (x < 10 || x >= 56) Color.BLACK else Color.rgb(120, 140, 190)
                    setPixel(x, y, color)
                }
            }
        }
        val pillarRect = VideoAnalyzerEngine.detectBlackBarRectFromFrames(listOf(pillarbox))
        assertEquals(10f / 64f, pillarRect.left, 0.001f)
        assertEquals(1f - 8f / 64f, pillarRect.right, 0.001f)
        assertEquals(0f, pillarRect.top, 0.001f)
        assertEquals(1f, pillarRect.bottom, 0.001f)

        // 3) Full bright frame yields no crop
        val clean = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 110, 130))
        }
        assertEquals(NormalizedCropRect(0f, 0f, 1f, 1f), VideoAnalyzerEngine.detectBlackBarRectFromFrames(listOf(clean)))

        letterbox.recycle()
        pillarbox.recycle()
        clean.recycle()
    }

    // 6. Stabilization motion estimation + moving average smoothing + interpolation
    @Test
    fun stabilizationSmoothing_recoversKnownBlockShiftAndAttenuatesJitter() {
        val w = 32
        val h = 32
        fun buildTexturedFrame(cx: Int, cy: Int): IntArray {
            val out = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val dx = x - cx
                    val dy = y - cy
                    out[y * w + x] = (220 - ((dx * dx + dy * dy) * 3)).coerceIn(0, 255)
                }
            }
            return out
        }
        val prev = buildTexturedFrame(16, 16)
        // Bright peak shifted right by +2 and up by -1 -> block SAD minimizes at dx = +2, dy = -1
        val cur = buildTexturedFrame(18, 15)
        val (dx, dy) = VideoAnalyzerEngine.estimateBlockShift(prev, cur, w, h)
        assertEquals(2f, dx, 0.01f)
        assertEquals(-1f, dy, 0.01f)

        val jitter = floatArrayOf(0f, 8f, -7f, 9f, -8f, 6f, 0f)
        val smoothed = VideoAnalyzerEngine.smoothMovingAverage(jitter, radius = 2)
        val rawEnergy = jitter.sumOf { (it * it).toDouble() }
        val smoothEnergy = smoothed.sumOf { (it * it).toDouble() }
        assertTrue("Moving average must sharply damp high-frequency jitter", smoothEnergy < rawEnergy * 0.25)

        val curve = listOf(MotionOffsetSample(0L, -0.02f, 0.04f), MotionOffsetSample(1_000L, 0.02f, 0.0f))
        val (ix, iy) = Media3VideoEditorEngine.interpolateEisOffset(curve, 500L)
        assertEquals(0.0f, ix, 0.0001f)
        assertEquals(0.02f, iy, 0.0001f)
    }

    // 7. 4-Corner Homography matrix
    @Test
    fun perspectiveHomography_mapsAllFourWarpedCornersToUnitQuad() {
        val identity = PerspectiveMath.computeInverseHomography3x3(PerspectiveWarpCorners(enabled = false))
        assertArrayEquals(
            floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            identity,
            0.0001f
        )

        val corners = PerspectiveWarpCorners(
            enabled = true,
            topLeftX = 0.14f, topLeftY = 0.08f,
            topRightX = 0.86f, topRightY = 0.12f,
            bottomLeftX = 0.04f, bottomLeftY = 0.94f,
            bottomRightX = 0.96f, bottomRightY = 0.90f
        )
        val h = PerspectiveMath.computeInverseHomography3x3(corners)

        fun project(sx: Float, sy: Float): Pair<Float, Float> {
            val u = h[0] * sx + h[3] * sy + h[6]
            val v = h[1] * sx + h[4] * sy + h[7]
            val w = h[2] * sx + h[5] * sy + h[8]
            return (u / w) to (v / w)
        }

        val (tlU, tlV) = project(corners.topLeftX, corners.topLeftY)
        val (trU, trV) = project(corners.topRightX, corners.topRightY)
        val (blU, blV) = project(corners.bottomLeftX, corners.bottomLeftY)
        val (brU, brV) = project(corners.bottomRightX, corners.bottomRightY)

        assertEquals(0f, tlU, 0.001f); assertEquals(0f, tlV, 0.001f)
        assertEquals(1f, trU, 0.001f); assertEquals(0f, trV, 0.001f)
        assertEquals(0f, blU, 0.001f); assertEquals(1f, blV, 0.001f)
        assertEquals(1f, brU, 0.001f); assertEquals(1f, brV, 0.001f)
    }

    // 8. Reinhard Color Match
    @Test
    fun reinhardColorMatch_alignsMeanAndVarianceWithinClampedBounds() {
        val lowContrastDark = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 24) {
                for (x in 0 until 24) {
                    val delta = if (x % 2 == 0) 0 else 20
                    setPixel(x, y, Color.rgb(40 + delta, 50 + delta, 90 + delta))
                }
            }
        }
        val highContrastWarm = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until 24) {
                for (x in 0 until 24) {
                    val delta = if (x % 2 == 0) 0 else 90
                    setPixel(x, y, Color.rgb(150 + delta, 110 + delta, 40 + delta))
                }
            }
        }

        val match = ColorMatchEngine.computeReinhardMatch(lowContrastDark, highContrastWarm)
        assertTrue(match.reinhardApplied)
        assertTrue(match.reinhardScaleR in 0.6f..1.6f)
        assertTrue(match.reinhardScaleR > 1.0f) // Target reference has higher RGB variance
        assertTrue(match.reinhardShiftR > 0f)    // Boost red mean
        assertTrue(match.reinhardShiftB < 0f)    // Reduce blue mean

        lowContrastDark.recycle()
        highContrastWarm.recycle()
    }

    // 9. White Balance Correction
    @Test
    fun whiteBalanceCorrection_neutralWarmCoolGreenAndBlackSafe() {
        val (neutralTemp, neutralTint) = ColorMatchEngine.computeWhiteBalanceCorrection(128, 128, 128)
        assertEquals(0f, neutralTemp, 0.001f)
        assertEquals(0f, neutralTint, 0.001f)

        // Warm reddish sample (R > B) -> negative temperature adjustment to cool it down
        val (warmTemp, _) = ColorMatchEngine.computeWhiteBalanceCorrection(235, 190, 120)
        assertTrue("Expected negative cool adjustment for warm cast, got $warmTemp", warmTemp < -0.3f)

        // Cool bluish sample (B > R) -> positive temperature adjustment to warm it up
        val (coolTemp, _) = ColorMatchEngine.computeWhiteBalanceCorrection(110, 170, 240)
        assertTrue("Expected positive warm adjustment for cool cast, got $coolTemp", coolTemp > 0.3f)

        // Green cast sample (G >> (R+B)/2) -> positive tint delta
        val (_, greenTint) = ColorMatchEngine.computeWhiteBalanceCorrection(120, 230, 120)
        assertTrue(greenTint > 0.3f)

        // Zero/black safe clamping
        val (blkTemp, blkTint) = ColorMatchEngine.computeWhiteBalanceCorrection(0, 0, 0)
        assertEquals(0f, blkTemp, 0.001f)
        assertEquals(0f, blkTint, 0.001f)
    }

    // 10. .srt reader + Auto-Break + Overlap Fix
    @Test
    fun srtEngine_parsesExportsAutoBreaksWordsAndResolvesOverlaps() {
        val messySrt = """
            2
            00:00:02.500 --> 00:00:05.500
            هذه ترجمة تجريبية تحتوي على كلمات عربية كثيرة لاختبار التقسيم الذكي للأسطر دون تقطيع الكلمات

            1
            00:00:00,800 --> 00:00:03,100
            <i>مرحباً</i> بكم جميعاً
        """.trimIndent()

        val parsed = Stage6SubtitleEngine.parseRawSubtitles(messySrt)
        assertEquals(2, parsed.size)
        assertEquals("مرحباً بكم جميعاً", parsed[1].text)

        val fixed = Stage6SubtitleEngine.fixOverlaps(parsed, minGapMs = 60L, minDurationMs = 500L)
        assertEquals(800L, fixed[0].startMs)
        assertTrue("Overlapping cues must maintain >= 60ms gap", fixed[1].startMs >= fixed[0].endMs + 60L)
        assertTrue(fixed.all { (it.endMs - it.startMs) >= 500L })

        val wrapped = Stage6SubtitleEngine.autoBreakLongLines(fixed, maxCharsPerLine = 28)
        assertTrue(wrapped[1].text.contains('\n'))
        assertTrue(wrapped[1].text.lines().all { it.length <= 28 })

        val exportedSrt = Stage6SubtitleEngine.exportToSrt(wrapped)
        val reparsed = Stage6SubtitleEngine.parseRawSubtitles(exportedSrt)
        assertEquals(wrapped.size, reparsed.size)
        assertEquals(wrapped[0].startMs, reparsed[0].startMs)
        assertEquals(wrapped[1].endMs, reparsed[1].endMs)
    }

    // 11. .vtt parser & converter
    @Test
    fun vttParserAndConverter_handlesHeadersNotesCueSettingsAndSearch() {
        val vtt = """
            WEBVTT - Demo Track

            NOTE This comment block should be ignored completely

            00:05.250 --> 00:09.500 align:center line:85%
            <v Host>أهلاً بكم في <b>فيديوهاتك</b>

            01:05:10.5 --> 01:05:14.000
            <c.yellow>الدرس النهائي</c>
        """.trimIndent()

        val cues = SubtitleParser.parse(vtt)
        assertEquals(2, cues.size)
        assertEquals(5_250L, cues[0].startMs)
        assertEquals(9_500L, cues[0].endMs)
        assertEquals("أهلاً بكم في فيديوهاتك", cues[0].text)
        assertEquals(3_910_500L, cues[1].startMs)

        assertNotNull(SubtitleParser.findActiveCue(cues, positionMs = 7_000L))
        assertNull(SubtitleParser.findActiveCue(cues, positionMs = 15_000L))
        assertEquals(1, SubtitleParser.searchCues(cues, "الدرس").size)

        val convertedSrt = SubtitleConverter.convertVttToSrt(vtt)
        assertTrue(convertedSrt.contains("1\n00:00:05,250 --> 00:00:09,500\n"))
        assertTrue(convertedSrt.contains("2\n01:05:10,500 --> 01:05:14,000\n"))
        assertFalse(convertedSrt.contains("WEBVTT"))
        assertFalse(convertedSrt.contains("NOTE"))
    }

    // 12. M3U8 parser & AES-128 decryption
    @Test
    fun m3u8AndAes128_parsesMasterLiveVodBuildsIvAndDecryptsPayload() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480
            low/stream.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            https://edge.cdn.test/hd/stream.m3u8
        """.trimIndent()
        val parsedMaster = HlsDashMuxerEngine.parseM3u8(master, "https://origin.test/video/master.m3u8")
        assertTrue(parsedMaster.isMaster)
        assertEquals(2, parsedMaster.variants.size)
        assertEquals("https://origin.test/video/low/stream.m3u8", parsedMaster.variants[0].uri)
        assertEquals("https://edge.cdn.test/hd/stream.m3u8", parsedMaster.variants[1].uri)

        val liveMedia = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:100
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="../keys/k.key",IV=0x00000000000000000000000000000064
            #EXTINF:4.5,
            chunk100.m4s
        """.trimIndent()
        val parsedLive = HlsDashMuxerEngine.parseM3u8(liveMedia, "https://origin.test/video/hd/index.m3u8")
        assertFalse(parsedLive.isMaster)
        assertTrue(parsedLive.isLiveStream) // no #EXT-X-ENDLIST
        assertEquals("https://origin.test/video/hd/init.mp4", parsedLive.initSegmentUri)
        assertEquals("https://origin.test/video/keys/k.key", parsedLive.segments[0].keyUri)
        assertEquals(100L, parsedLive.segments[0].sequenceNumber)
        assertEquals(4.5, parsedLive.segments[0].durationSec, 0.001)

        // Implicit sequence IV vs explicit hex IV
        val implicitIv = HlsDashMuxerEngine.buildHlsIv(0x1234L, "")
        val explicitIv = HlsDashMuxerEngine.buildHlsIv(999L, "00000000000000000000000000001234")
        assertArrayEquals(implicitIv, explicitIv)

        // Real AES-128-CBC encrypt & decrypt
        val payload = ByteArray(1024) { (it * 13 and 0xFF).toByte() }
        val key = ByteArray(16) { (0xA0 + it).toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(explicitIv))
        val encrypted = cipher.doFinal(payload)

        val decrypted = HlsDashMuxerEngine.decryptAes128Segment(encrypted, key, explicitIv)
        assertArrayEquals(payload, decrypted)
    }

    // 13. .cube 3D LUT parser & 2D atlas builder
    @Test
    fun cubeLutParser_validatesMalformedInputsAndBuildsExact2DAtlas() {
        val malformed = """
            LUT_3D_SIZE 4
            0.0 0.0 0.0
            1.0 1.0 1.0
        """.trimIndent()
        assertNull("Incomplete LUT entries must return null", CubeLutParser.parse(malformed))
        assertNull("Empty string must return null", CubeLutParser.parse(""))

        val cube2x2 = """
            # Header comment
            TITLE "Stage12 LUT"
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0
            LUT_3D_SIZE 2
            0.0 0.0 0.0 # Black
            1.0 0.0 0.0 # Red
            0.0 1.0 0.0 # Green
            1.0 1.0 0.0 # Yellow
            0.0 0.0 1.0 # Blue
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0 # White
        """.trimIndent()
        val parsed = CubeLutParser.parse(cube2x2)
        assertNotNull(parsed)
        assertEquals("Stage12 LUT", parsed!!.title)
        assertEquals(2, parsed.size)
        assertEquals(24, parsed.dataRgb.size)

        val atlas = CubeLutParser.build2DAtlasBitmap(parsed)
        assertEquals(4, atlas.width)
        assertEquals(2, atlas.height)
        // Check pixel positions in 2D atlas: x = b*N + r, y = g
        assertEquals(Color.BLACK, atlas.getPixel(0, 0))   // (r=0,g=0,b=0)
        assertEquals(Color.RED, atlas.getPixel(1, 0))     // (r=1,g=0,b=0)
        assertEquals(Color.GREEN, atlas.getPixel(0, 1))   // (r=0,g=1,b=0)
        assertEquals(Color.BLUE, atlas.getPixel(2, 0))    // (r=0,g=0,b=1)
        assertEquals(Color.WHITE, atlas.getPixel(3, 1))   // (r=1,g=1,b=1)
        atlas.recycle()
    }

    // 14. YouTube chapters formatter & parser
    @Test
    fun youtubeChapters_formatsShortLongAndParsesJsonAndTimestampLists() {
        // Auto-prepends 00:00 المقدمة and switches to HH:MM:SS when >= 1 hour
        val formattedLong = Stage6SubtitleEngine.formatYouTubeChapters(
            listOf(
                ChapterMarker("c3", "الخلاصة", 3_675_000L), // 01:01:15
                ChapterMarker("c2", "المحتوى الأساسي", 75_000L) // 00:01:15
            )
        )
        val lines = formattedLong.lines()
        assertEquals(3, lines.size)
        assertEquals("00:00:00 المقدمة", lines[0])
        assertEquals("00:01:15 المحتوى الأساسي", lines[1])
        assertEquals("01:01:15 الخلاصة", lines[2])

        // Splitter timestamp parser + JSON chapter extraction
        val parsedStarts = LosslessVideoToolsEngine.parseChapterTimestampsMs(formattedLong, totalDurationMs = 4_000_000L)
        assertEquals(listOf(0L, 75_000L, 3_675_000L), parsedStarts)

        val fakeJson = JSONObject().apply {
            put("chapters", JSONArray().apply {
                put(JSONObject().apply { put("title", "Intro"); put("start_time", 0.0); put("end_time", 42.5) })
                put(JSONObject().apply { put("title", "Invalid"); put("start_time", 50.0); put("end_time", 30.0) })
                put(JSONObject().apply { put("title", ""); put("start_time", 42.5); put("end_time", 120.0) })
            })
        }
        val ytChapters = YoutubeDlEngine.parseChaptersFromJson(fakeJson)
        assertEquals(2, ytChapters.size)
        assertEquals("Intro", ytChapters[0].title)
        assertEquals(42.5, ytChapters[0].endSec, 0.001)
        assertTrue(ytChapters[1].title.contains("فصل"))
    }

    @Test
    fun stage12RoadmapEntry_isMarkedCompleted() {
        val stage12 = com.example.core.ui.VidyohatekRoadmapStages.first { it.stageNumber == 12 }
        assertTrue(stage12.isCompleted)
    }
}
