package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.editor.ColorMatchEngine
import com.example.data.local.editor.CubeLutParser
import com.example.data.local.editor.PerspectiveMath
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.player.SubtitleParser
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.ChapterMarker
import com.example.data.model.PerspectiveWarpCorners
import com.example.data.remote.downloader.HlsDashMuxerEngine
import com.example.data.remote.downloader.SubtitleConverter
import com.example.data.remote.downloader.YoutubeDlEngine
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage12ColorSubtitlesAndStreamsUnitTest {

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
}
