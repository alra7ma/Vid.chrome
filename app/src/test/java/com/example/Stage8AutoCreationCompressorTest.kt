package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.model.PcmAudioBuffer
import com.example.data.local.stage8.AutoFolderHighlightPlanner
import com.example.data.local.stage8.BeatSyncDetector
import com.example.data.local.stage8.CanvasVideoCreationEngine
import com.example.data.model.CollageGridLayout
import com.example.data.local.stage8.CompressionEstimator
import com.example.data.model.CompressionResolutionPreset
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.local.stage8.Mp4FastStartRelocator
import com.example.data.model.VideoCompressionCodec
import com.example.data.model.VideoSplitMode
import com.example.data.model.VideoItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage8AutoCreationCompressorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(out.size)
        val tBytes = type.toByteArray(Charsets.US_ASCII)
        System.arraycopy(tBytes, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun intBe(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()

    @Test
    fun mp4FastStartRelocator_movesMoovBeforeMdatAndPatchesStcoOffsets() {
        // Construct valid MP4 layout: [ftyp (20B)] -> [mdat (40B payload)] -> [moov -> trak -> mdia -> minf -> stbl -> stco]
        val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(Charsets.US_ASCII)) // 20 bytes
        val chunkPayload1 = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55)
        val chunkPayload2 = byteArrayOf(0x66, 0x77, 0x88.toByte(), 0x99.toByte())
        val mdatBody = ByteArray(40)
        System.arraycopy(chunkPayload1, 0, mdatBody, 4, chunkPayload1.size)
        System.arraycopy(chunkPayload2, 0, mdatBody, 20, chunkPayload2.size)
        val mdat = box("mdat", mdatBody) // starts at offset 20, payload starts at 28 -> chunk1 @ 32, chunk2 @ 48

        val origChunk1Offset = ftyp.size + 8 + 4 // 32
        val origChunk2Offset = ftyp.size + 8 + 20 // 48

        val stcoPayload = ByteArrayOutputStream().apply {
            write(intBe(0)) // version + flags
            write(intBe(2)) // entry_count = 2
            write(intBe(origChunk1Offset))
            write(intBe(origChunk2Offset))
        }.toByteArray()

        val stco = box("stco", stcoPayload)
        val stbl = box("stbl", stco)
        val minf = box("minf", stbl)
        val mdia = box("mdia", minf)
        val trak = box("trak", mdia)
        val moov = box("moov", trak)

        val srcFile = tempFolder.newFile("slow_start.mp4")
        srcFile.writeBytes(ftyp + mdat + moov)

        val outFile = tempFolder.newFile("fast_start.mp4")
        val res1 = Mp4FastStartRelocator.relocateMoovToFront(srcFile, outFile)

        assertTrue("Expected moov to be relocated before mdat", res1.relocated)
        assertEquals(moov.size, res1.moovSizeBytes)
        assertEquals(2, res1.updatedChunkOffsetsCount)

        val outBytes = outFile.readBytes()
        assertEquals(srcFile.length().toInt(), outBytes.size)
        // New box order: ftyp (0..20), moov (20..20+moov.size), mdat (20+moov.size..)
        assertEquals("ftyp", String(outBytes, 4, 4, Charsets.US_ASCII))
        assertEquals("moov", String(outBytes, ftyp.size + 4, 4, Charsets.US_ASCII))
        assertEquals("mdat", String(outBytes, ftyp.size + moov.size + 4, 4, Charsets.US_ASCII))

        // Extract patched chunk offsets from inside output stco and confirm they point to exact chunk payloads!
        val stcoTagIdx = outBytes.indices.first { i ->
            i + 4 <= outBytes.size &&
                outBytes[i] == 's'.code.toByte() &&
                outBytes[i + 1] == 't'.code.toByte() &&
                outBytes[i + 2] == 'c'.code.toByte() &&
                outBytes[i + 3] == 'o'.code.toByte()
        }
        val newOff1 = ByteBuffer.wrap(outBytes, stcoTagIdx + 12, 4).order(ByteOrder.BIG_ENDIAN).int
        val newOff2 = ByteBuffer.wrap(outBytes, stcoTagIdx + 16, 4).order(ByteOrder.BIG_ENDIAN).int

        assertEquals(origChunk1Offset + moov.size, newOff1)
        assertEquals(origChunk2Offset + moov.size, newOff2)

        assertArrayEquals(chunkPayload1, outBytes.copyOfRange(newOff1, newOff1 + chunkPayload1.size))
        assertArrayEquals(chunkPayload2, outBytes.copyOfRange(newOff2, newOff2 + chunkPayload2.size))

        // Running again on already fast-start file should be a no-op
        val outFile2 = tempFolder.newFile("fast_start_again.mp4")
        val res2 = Mp4FastStartRelocator.relocateMoovToFront(outFile, outFile2)
        assertFalse(res2.relocated)
        assertEquals(0, res2.updatedChunkOffsetsCount)
    }

    @Test
    fun compressionEstimator_computesTargetMbAndHevcSavingsAccurately() {
        val est10Mb = CompressionEstimator.estimatePlan(
            durationMs = 60_000L,
            originalSizeBytes = 80L * 1024L * 1024L,
            codec = VideoCompressionCodec.H264_AVC,
            resolutionPreset = CompressionResolutionPreset.ORIGINAL,
            manualVideoBitrateKbps = 4000,
            targetFileSizeMb = 10f
        )
        // 10 MB = ~10,485,760 bytes; with headroom, estimated should stay <= 10.2 MB
        assertTrue(est10Mb.estimatedSizeBytes <= (10.2 * 1024 * 1024).toLong())
        assertTrue(est10Mb.recommendedMaxHeight in listOf(480, 720, 1080))

        val est25Mb = CompressionEstimator.estimatePlan(
            durationMs = 120_000L,
            originalSizeBytes = 150L * 1024L * 1024L,
            codec = VideoCompressionCodec.HEVC_H265,
            resolutionPreset = CompressionResolutionPreset.ORIGINAL,
            manualVideoBitrateKbps = 4000,
            targetFileSizeMb = 25f
        )
        assertTrue(est25Mb.estimatedSizeBytes <= (25.2 * 1024 * 1024).toLong())

        // Manual mode: HEVC saves ~44% size vs H264 at identical manual bitrate
        val h264Manual = CompressionEstimator.estimatePlan(
            durationMs = 60_000L,
            originalSizeBytes = 100L * 1024L * 1024L,
            codec = VideoCompressionCodec.H264_AVC,
            resolutionPreset = CompressionResolutionPreset.P1080,
            manualVideoBitrateKbps = 4000,
            targetFileSizeMb = null
        )
        val hevcManual = CompressionEstimator.estimatePlan(
            durationMs = 60_000L,
            originalSizeBytes = 100L * 1024L * 1024L,
            codec = VideoCompressionCodec.HEVC_H265,
            resolutionPreset = CompressionResolutionPreset.P1080,
            manualVideoBitrateKbps = 4000,
            targetFileSizeMb = null
        )
        assertTrue(hevcManual.estimatedSizeBytes < (h264Manual.estimatedSizeBytes * 0.65).toLong())
    }

    @Test
    fun losslessSplitter_computesAllModesAndChapterTimestampsCorrectly() {
        val status30 = LosslessVideoToolsEngine.computeSplitSegments(VideoSplitMode.STATUS_30S, 85_000L)
        assertEquals(listOf(0L to 30_000L, 30_000L to 60_000L, 60_000L to 85_000L), status30)

        val stories60 = LosslessVideoToolsEngine.computeSplitSegments(VideoSplitMode.STORIES_60S, 130_000L)
        assertEquals(3, stories60.size)

        val custom15 = LosslessVideoToolsEngine.computeSplitSegments(VideoSplitMode.CUSTOM_DURATION, 45_000L, customSeconds = 15)
        assertEquals(3, custom15.size)

        val equal4 = LosslessVideoToolsEngine.computeSplitSegments(VideoSplitMode.EQUAL_PARTS, 100_000L, equalPartsCount = 4)
        assertEquals(4, equal4.size)
        assertEquals(0L, equal4.first().first)
        assertEquals(100_000L, equal4.last().second)

        val chapters = """
            00:00 المقدمة
            00:35 الشرح العملي
            01:20 الخاتمة
        """.trimIndent()
        val chapterSegs = LosslessVideoToolsEngine.computeSplitSegments(
            VideoSplitMode.CHAPTER_TIMESTAMPS,
            totalDurationMs = 110_000L,
            chaptersText = chapters
        )
        assertEquals(
            listOf(0L to 35_000L, 35_000L to 80_000L, 80_000L to 110_000L),
            chapterSegs
        )
    }

    @Test
    fun beatSyncDetector_detects120BpmPulsesAndAlignsSlideDurations() {
        val sr = 44100
        val durSec = 8
        val n = sr * durSec
        val left = FloatArray(n)
        // Inject sharp kick pulses every 500ms (120 BPM): beats at 0.5s, 1.0s, 1.5s, ... 7.5s
        for (i in 0 until n) {
            val tSec = i.toDouble() / sr.toDouble()
            val modHalfSec = tSec % 0.5
            val env = if (modHalfSec < 0.08) exp(-modHalfSec * 45.0) else 0.0
            left[i] = (0.85 * env * sin(2.0 * PI * 90.0 * tSec)).toFloat()
        }
        val buf = PcmAudioBuffer(left, left.copyOf(), sr, 2)
        val analysis = BeatSyncDetector.detectBeatsFromPcm(buf)

        assertTrue("Expected >= 6 beats, got ${analysis.beatTimestampsMs.size}", analysis.beatTimestampsMs.size >= 6)
        assertTrue("Expected ~120 BPM, got ${analysis.detectedBpm}", abs(analysis.detectedBpm - 120) <= 12)

        val slideDurs = BeatSyncDetector.alignSlideDurationsToBeats(5, analysis.beatTimestampsMs)
        assertEquals(5, slideDurs.size)
        assertTrue(slideDurs.all { it >= 900L })
    }

    @Test
    fun collageLayoutHighlightPlannerAndArabicCardSplitter_workAccurately() {
        // 1. Collage grid geometry for all 4 layouts
        val w = 720f
        val h = 1280f
        CollageGridLayout.entries.forEach { layout ->
            val rects = CanvasVideoCreationEngine.computeCollageRects(layout, w, h)
            assertEquals(layout.slotCount, rects.size)
            rects.forEach { r ->
                assertTrue(r.left >= 0f && r.right <= w)
                assertTrue(r.top >= 0f && r.bottom <= h)
                assertTrue(r.width() > 80f && r.height() > 80f)
            }
        }

        // 2. Arabic script splitting preserves words intact
        val arabicScript = "النجاح يبدأ بخطوة عملية واحدة مدروسة كل صباح.\nركز دائماً على القيمة التي تقدمها للجمهور واستمر بالتطوير."
        val cards = CanvasVideoCreationEngine.splitScriptIntoCards(arabicScript, maxCharsPerCard = 45)
        assertTrue(cards.size >= 3)
        assertTrue(cards.all { it.isNotBlank() && it.length <= 45 })

        // 3. AutoFolderHighlightPlanner produces bounded segments across videos
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val planner = AutoFolderHighlightPlanner(
            ctx,
            LosslessVideoToolsEngine(ctx, AudioCodecAndTagEngine(ctx))
        )
        val videos = listOf(
            VideoItem(id = 1L, uriString = "content://v/1", title = "A.mp4", folderName = "Cam", durationMs = 18_000L, width = 1920, height = 1080, sizeBytes = 5_000_000L, mimeType = "video/mp4", formatLabel = "MP4", dateModifiedSec = 100L),
            VideoItem(id = 2L, uriString = "content://v/2", title = "B.mp4", folderName = "Cam", durationMs = 24_000L, width = 1920, height = 1080, sizeBytes = 8_000_000L, mimeType = "video/mp4", formatLabel = "MP4", dateModifiedSec = 101L),
            VideoItem(id = 3L, uriString = "content://v/3", title = "C.mp4", folderName = "Cam", durationMs = 15_000L, width = 1280, height = 720, sizeBytes = 4_000_000L, mimeType = "video/mp4", formatLabel = "MP4", dateModifiedSec = 102L)
        )
        val plan = planner.planHighlightSegments(videos, targetDurationSec = 25)
        assertTrue(plan.size >= 3)
        val totalMs = plan.sumOf { it.endMs - it.startMs }
        assertTrue("Expected total reel ~25s, got $totalMs ms", totalMs in 15_000L..28_000L)
        assertTrue(plan.all { it.endMs > it.startMs })
    }
}
