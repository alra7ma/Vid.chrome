package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.stage9.AdvancedGifWriter
import com.example.data.local.stage9.GifWebpAndThumbnailEngine
import com.example.data.model.MediaHealthReport
import com.example.data.local.stage9.Mp4MetadataStripper
import com.example.data.local.stage9.SimpleAnimatedWebpWriter
import com.example.data.model.TargetSocialPlatform
import com.example.data.model.ThumbnailDesignSpec
import com.example.data.model.ThumbnailLayoutMode
import com.example.data.local.stage9.VideoDoctorAndComplianceEngine
import com.example.data.local.stage9.VisualDiffAndOcrEngine
import com.example.core.ui.VidyohatekRoadmapStages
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage9VideoDoctorStudiosTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(out.size)
        System.arraycopy(type.toByteArray(Charsets.US_ASCII), 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun stcoBox(offsets: List<Int>): ByteArray {
        val payload = ByteArray(8 + offsets.size * 4)
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(0) // version + flags
        bb.putInt(offsets.size)
        offsets.forEach { bb.putInt(it) }
        return box("stco", payload)
    }

    private fun fakeStillWebp(vp8PayloadSize: Int = 18): ByteArray {
        val chunk = ByteArray(8 + vp8PayloadSize)
        System.arraycopy("VP8 ".toByteArray(Charsets.US_ASCII), 0, chunk, 0, 4)
        ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(vp8PayloadSize)
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        val totalSize = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4 + chunk.size).array()
        out.write(totalSize)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(chunk)
        return out.toByteArray()
    }

    @Test
    fun platformComplianceChecker_flagsAspectSizeAndDurationAccurately() {
        val horizontalLargeReport = MediaHealthReport(
            uriString = "content://test/1",
            displayName = "sample.mp4",
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            fps = 30f,
            videoCodec = "video/avc",
            audioCodec = "audio/mp4a-latm",
            videoBitrateBps = 6_000_000L,
            audioBitrateBps = 128_000L,
            audioSampleRateHz = 44100,
            audioChannels = 2,
            durationMs = 75_000L,
            sizeBytes = 24L * 1024L * 1024L,
            sha256Hex = "a".repeat(64),
            hasMoovFirst = true,
            containerType = "ISO-BMFF (MP4/MOV)",
            metadataTagsFound = emptyList(),
            healthScore = 100,
            healthNotes = emptyList()
        )

        val shorts = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(
            horizontalLargeReport,
            TargetSocialPlatform.YOUTUBE_SHORTS
        )
        assertFalse(shorts.isCompliant)
        assertTrue(shorts.requiresVerticalCrop)
        assertEquals(60_000L, shorts.recommendedMaxDurationMs)

        val whatsapp = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(
            horizontalLargeReport,
            TargetSocialPlatform.WHATSAPP_STATUS
        )
        assertFalse(whatsapp.isCompliant)
        assertTrue(whatsapp.issues.any { it.code == "SIZE_EXCEEDED" })
        assertTrue(whatsapp.issues.any { it.code == "DURATION_EXCEEDED" })

        val telegram = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(
            horizontalLargeReport,
            TargetSocialPlatform.TELEGRAM_VIDEO
        )
        assertTrue(telegram.isCompliant)
        assertTrue(telegram.issues.isEmpty())
    }

    @Test
    fun mp4MetadataStripper_removesPrivacyBoxesAndPatchesChunkOffsets() {
        val ftyp = box("ftyp", ByteArray(16))
        val topUdta = box("udta", "GPS:+24.7,+46.6".toByteArray())
        val nestedUdta = box("udta", "Camera:Pixel".toByteArray())
        val mdatPayload = ByteArray(64)
        val mdat = box("mdat", mdatPayload)

        // Precompute initial mdat payload start offset
        val emptyStco = stcoBox(listOf(0))
        val preMoov = box("moov", nestedUdta + box("trak", emptyStco))
        val origMdatOffset = ftyp.size + preMoov.size + topUdta.size + 8

        val validMoov = box("moov", nestedUdta + box("trak", stcoBox(listOf(origMdatOffset))))
        val inputFile = tempFolder.newFile("with_gps.mp4")
        inputFile.writeBytes(ftyp + validMoov + topUdta + mdat)

        val outputFile = tempFolder.newFile("clean_no_gps.mp4")
        val removed = Mp4MetadataStripper.stripPrivacyAtoms(inputFile, outputFile)

        assertTrue(removed.isNotEmpty())
        val outBoxes = Mp4MetadataStripper.readTopBoxes(outputFile)
        assertFalse(outBoxes.any { it.type == "udta" || it.type == "meta" })
        assertEquals(listOf("ftyp", "moov", "mdat"), outBoxes.map { it.type })

        // Verify moov no longer contains nested udta and stco matches new mdat offset + 8
        val outBytes = outputFile.readBytes()
        val moovSlice = outBoxes.first { it.type == "moov" }
        val moovStr = String(outBytes, moovSlice.offset.toInt(), moovSlice.size.toInt(), Charsets.US_ASCII)
        assertFalse(moovStr.contains("Camera:Pixel"))

        val mdatSlice = outBoxes.first { it.type == "mdat" }
        val expectedChunkOffset = mdatSlice.offset.toInt() + 8
        val stcoIdx = moovStr.indexOf("stco")
        assertTrue(stcoIdx > 0)
        val actualOffset = ByteBuffer.wrap(outBytes, moovSlice.offset.toInt() + stcoIdx + 12, 4)
            .order(ByteOrder.BIG_ENDIAN).int
        assertEquals(expectedChunkOffset, actualOffset)
    }

    @Test
    fun visualFrameDiff_detectsIdenticalVsModifiedFrames() {
        val bmpA = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 120, 200))
        }
        val bmpSame = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 120, 200))
        }
        val identical = VisualDiffAndOcrEngine.computeFrameVisualDiffSync(bmpA, bmpSame)
        assertEquals(99.0, identical.psnrDb, 0.01)
        assertEquals(0f, identical.diffPercent, 0.01f)

        val bmpDiff = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 120, 200))
            for (y in 0 until 32) {
                for (x in 0 until 64) {
                    setPixel(x, y, Color.rgb(240, 30, 30))
                }
            }
        }
        val diff = VisualDiffAndOcrEngine.computeFrameVisualDiffSync(bmpA, bmpDiff)
        assertTrue(diff.mse > 100.0)
        assertTrue(diff.psnrDb < 35.0)
        assertTrue(diff.diffPercent in 40f..60f)
        assertEquals(64, diff.diffHeatmapBitmap.width)
    }

    @Test
    fun animatedWebpStickerWriter_emitsValidRiffVp8xAnimAnmf512x512() {
        val frames = listOf(fakeStillWebp(20), fakeStillWebp(19), fakeStillWebp(24))
        val out = ByteArrayOutputStream()
        SimpleAnimatedWebpWriter.writeAnimatedWebpFromEncodedFrames(
            stillWebpFrames = frames,
            width = 512,
            height = 512,
            frameDurationMs = 83,
            out = out
        )
        val bytes = out.toByteArray()
        assertTrue(bytes.size > 60)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("VP8X", String(bytes, 12, 4, Charsets.US_ASCII))

        // Verify VP8X width-1 = 511 and height-1 = 511
        val wMinus1 = (bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or ((bytes[26].toInt() and 0xFF) shl 16)
        val hMinus1 = (bytes[27].toInt() and 0xFF) or ((bytes[28].toInt() and 0xFF) shl 8) or ((bytes[29].toInt() and 0xFF) shl 16)
        assertEquals(511, wMinus1)
        assertEquals(511, hMinus1)
        assertEquals(0x02, bytes[20].toInt() and 0x02) // Animation flag

        val ascii = String(bytes, Charsets.US_ASCII)
        assertTrue(ascii.contains("ANIM"))
        assertTrue(ascii.contains("ANMF"))
    }

    @Test
    fun advancedDitheredGif_andThumbnail16x9_renderCleanlyAcrossAllLayouts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val f1 = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(20, 90, 200)) }
        val f2 = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(220, 140, 40)) }

        val gifOut = ByteArrayOutputStream()
        AdvancedGifWriter.writeAnimatedGif(listOf(f1, f2), delayCentis = 8, out = gifOut, floydSteinbergDither = true)
        val gifBytes = gifOut.toByteArray()
        assertEquals("GIF89a", String(gifBytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B.toByte(), gifBytes.last())

        val engine = GifWebpAndThumbnailEngine(context)
        ThumbnailLayoutMode.entries.forEach { mode ->
            val rendered = engine.renderThumbnail16x9(
                spec = ThumbnailDesignSpec(
                    layoutMode = mode,
                    headlineAr = "اختبار التصميم المصغر",
                    subheadAr = "تطبيق فيديوهاتك",
                    badgeText = "جديد",
                    qrPayload = "https://example.com"
                ),
                primaryBitmap = f1,
                secondaryBitmap = f2
            )
            assertEquals(1280, rendered.width)
            assertEquals(720, rendered.height)
            rendered.recycle()
        }
        f1.recycle()
        f2.recycle()
    }

    @Test
    fun selfContainedHtmlAlbum_andPdfDocument_andStage9RoadmapVerify() {
        val frame = Bitmap.createBitmap(120, 68, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        val report = MediaHealthReport(
            uriString = "content://video/9",
            displayName = "TestClip.mp4",
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            fps = 60f,
            videoCodec = "video/avc",
            audioCodec = "audio/mp4a-latm",
            videoBitrateBps = 5_000_000L,
            audioBitrateBps = 192_000L,
            audioSampleRateHz = 48000,
            audioChannels = 2,
            durationMs = 12_000L,
            sizeBytes = 8_000_000L,
            sha256Hex = "deadbeef".repeat(8),
            hasMoovFirst = true,
            containerType = "ISO-BMFF",
            metadataTagsFound = emptyList(),
            healthScore = 100,
            healthNotes = emptyList()
        )
        val html = VisualDiffAndOcrEngine.buildSelfContainedHtmlString(
            report = report,
            frames = listOf(1000L to frame, 5000L to frame),
            ocrText = "Sample OCR Heading"
        )
        assertTrue(html.contains("<html dir=\"rtl\" lang=\"ar\">"))
        assertTrue(html.contains("data:image/jpeg;base64,"))
        assertTrue(html.contains("deadbeef"))
        assertTrue(html.contains("Sample OCR Heading"))
        frame.recycle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val wallpaperComp = android.content.ComponentName(context, com.example.service.VidyohatekLiveWallpaperService::class.java)
        val svcInfo = pm.getServiceInfo(wallpaperComp, 0)
        assertEquals("android.permission.BIND_WALLPAPER", svcInfo.permission)

        val stage9 = VidyohatekRoadmapStages.first { it.stageNumber == 9 }
        assertTrue(stage9.isCompleted)
    }
}
