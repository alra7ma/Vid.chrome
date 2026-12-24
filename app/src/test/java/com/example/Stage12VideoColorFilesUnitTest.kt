package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.stage8.CompressionEstimator
import com.example.data.local.stage9.VideoDoctorAndComplianceEngine
import com.example.data.model.CompressionResolutionPreset
import com.example.data.model.MediaHealthReport
import com.example.data.model.MotionOffsetSample
import com.example.data.model.NormalizedCropRect
import com.example.data.model.TargetSocialPlatform
import com.example.data.model.VideoCompressionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    @Test
    fun stage12RoadmapEntry_isMarkedCompleted() {
        val stage12 = com.example.core.ui.VidyohatekRoadmapStages.first { it.stageNumber == 12 }
        assertTrue(stage12.isCompleted)
    }
}
