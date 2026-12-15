package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.db.PlaybackProgressEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.remote.network.DlnaMediaCaster
import com.example.data.remote.network.QrCodeGenerator
import com.example.data.local.player.SimpleAnimatedGifWriter
import com.example.data.local.player.SubtitleParser
import com.example.data.local.tasks.AutomationPipelineRunner
import com.example.data.model.PipelineStepAction
import com.example.data.model.TaskCategory
import com.example.data.local.tasks.TaskCenterManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage2EnginesTest {

    private lateinit var context: Context
    private lateinit var database: VidyohatekDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun subtitle_parser_handles_srt_arabic_cues_and_offset() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            مرحباً بكم في استوديو فيديوهاتك

            2
            00:00:05,000 --> 00:00:08,200
            هذا سطر <b>تجريبي</b> للترجمة
        """.trimIndent()

        val cues = SubtitleParser.parse(srt)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals("هذا سطر تجريبي للترجمة", cues[1].text)

        val hit = SubtitleParser.findActiveCue(cues, positionMs = 2000L, offsetMs = 0L)
        assertEquals(1, hit?.index)

        val shifted = SubtitleParser.findActiveCue(cues, positionMs = 2000L, offsetMs = 1000L)
        assertEquals(null, shifted) // effective pos = 1000ms before 1500ms start

        val searchResults = SubtitleParser.searchCues(cues, "تجريبي")
        assertEquals(1, searchResults.size)
        assertEquals(2, searchResults.first().index)
    }

    @Test
    fun subtitle_parser_handles_webvtt() {
        val vtt = """
            WEBVTT

            00:02.000 --> 00:05.500 align:middle
            First line VTT
        """.trimIndent()

        val cues = SubtitleParser.parse(vtt)
        assertEquals(1, cues.size)
        assertEquals(2000L, cues[0].startMs)
        assertEquals(5500L, cues[0].endMs)
        assertEquals("First line VTT", cues[0].text)
    }

    @Test
    fun animated_gif_writer_produces_valid_gif89a_bytes() {
        val bmp1 = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bmp2 = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        val out = ByteArrayOutputStream()
        SimpleAnimatedGifWriter.writeAnimatedGif(listOf(bmp1, bmp2), delayCentis = 12, out = out)
        val bytes = out.toByteArray()

        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        assertEquals("GIF89a", header)
        assertEquals(0x3B, bytes.last().toInt() and 0xFF)
        assertTrue(bytes.size > 800)
    }

    @Test
    fun dlna_ssdp_and_xml_parsers_extract_renderer() {
        val ssdpResponse = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.50:49152/description.xml
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent()

        val loc = DlnaMediaCaster.parseSsdpLocation(ssdpResponse)
        assertEquals("http://192.168.1.50:49152/description.xml", loc)

        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room OLED TV</friendlyName>
                <manufacturer>LG Electronics</manufacturer>
                <UDN>uuid:tv-12345</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val device = DlnaMediaCaster.parseDeviceXml(xml, loc!!)
        assertNotNull(device)
        assertEquals("Living Room OLED TV", device!!.friendlyName)
        assertEquals("http://192.168.1.50:49152/upnp/control/AVTransport1", device.avTransportControlUrl)
    }

    @Test
    fun qr_code_generator_builds_bitmap() {
        val bmp = QrCodeGenerator.generateQrBitmap("http://192.168.1.25:8765", 200)
        assertNotNull(bmp)
        assertEquals(200, bmp!!.width)
        assertEquals(200, bmp.height)
    }

    @Test
    fun automation_steps_roundtrip_and_room_stage2_daos_persist() = runBlocking {
        val steps = listOf(
            PipelineStepAction.REFRESH_LIBRARY,
            PipelineStepAction.SCAN_DUPLICATES,
            PipelineStepAction.START_WIFI_PORTAL
        )
        val encoded = AutomationPipelineRunner.encodeSteps(steps)
        val decoded = AutomationPipelineRunner.decodeSteps(encoded)
        assertEquals(steps, decoded)

        val progressDao = database.playbackProgressDao()
        progressDao.upsert(
            PlaybackProgressEntity(
                videoUri = "content://video/99",
                videoTitle = "محاضرة خوارزميات",
                positionMs = 45_000L,
                durationMs = 120_000L,
                playbackSpeed = 1.25f,
                skipSilenceEnabled = true
            )
        )
        val loaded = progressDao.getByUri("content://video/99")
        assertNotNull(loaded)
        assertEquals(45_000L, loaded!!.positionMs)
        assertTrue(loaded.skipSilenceEnabled)

        val abDao = database.abLoopBookmarkDao()
        abDao.insert(
            AbLoopBookmarkEntity(
                videoUri = "content://video/99",
                videoTitle = "محاضرة خوارزميات",
                startMs = 10_000L,
                endMs = 25_000L,
                label = "شرح التعقيد الزمني"
            )
        )
        val savedAb = abDao.observeForVideo("content://video/99").first()
        assertEquals(1, savedAb.size)
        assertEquals(25_000L, savedAb.first().endMs)

        val taskManager = TaskCenterManager(database.taskLogDao())
        taskManager.startTask("t1", "مهمة تجريبية", "تفاصيل", TaskCategory.CLIP_EXPORT, indeterminate = false)
        assertEquals(1, taskManager.activeTasks.value.size)
        taskManager.updateTask("t1", 0.5f, "نصف التنفيذ")
        assertEquals(0.5f, taskManager.activeTasks.value.first().progress, 0.01f)
        taskManager.finishTask("t1", "CLIP_EXPORT", "اكتملت المهمة", "نجاح", success = true)
        assertTrue(taskManager.activeTasks.value.isEmpty())
        assertEquals(1, database.taskLogDao().observeRecent().first().size)
    }
}
