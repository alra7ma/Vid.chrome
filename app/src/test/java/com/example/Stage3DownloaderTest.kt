package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.downloader.AdBlockFilter
import com.example.data.remote.downloader.HlsDashMuxerEngine
import com.example.data.remote.downloader.NetworkClientProvider
import com.example.data.remote.downloader.SubtitleConverter
import com.example.data.remote.downloader.YoutubeDlEngine
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.db.VidyohatekDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.Proxy
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage3DownloaderTest {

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
    fun vtt_to_srt_converter_cleans_tags_and_formats_timestamps() {
        val sampleVtt = """
            WEBVTT
            Kind: captions

            NOTE intro

            00:01.500 --> 00:04.250 align:start
            <c.colorE5E5E5>مرحباً بكم في</c> <b>فيديوهاتك</b>

            01:02:03.4 --> 01:02:06.000
            <v Speaker>السطر الثاني</v>
        """.trimIndent()

        val srt = SubtitleConverter.convertVttToSrt(sampleVtt)
        assertTrue(srt.contains("1\n00:00:01,500 --> 00:00:04,250\nمرحباً بكم في <b>فيديوهاتك</b>"))
        assertTrue(srt.contains("2\n01:02:03,400 --> 01:02:06,000\nالسطر الثاني"))
        assertFalse(srt.contains("WEBVTT"))
        assertFalse(srt.contains("NOTE intro"))
    }

    @Test
    fun hls_parser_parses_master_variants_and_aes128_media_segments() {
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
            720p/playlist.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080p/playlist.m3u8
        """.trimIndent()

        val parsedMaster = HlsDashMuxerEngine.parseM3u8(masterM3u8, "https://cdn.example.com/live/master.m3u8")
        assertTrue(parsedMaster.isMaster)
        assertEquals(2, parsedMaster.variants.size)
        assertEquals("https://cdn.example.com/live/1080p/playlist.m3u8", parsedMaster.variants[1].uri)

        val mediaM3u8 = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x0000000000000000000000000000000A
            #EXTINF:6.0,
            seg10.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val parsedMedia = HlsDashMuxerEngine.parseM3u8(mediaM3u8, "https://cdn.example.com/vod/index.m3u8")
        assertFalse(parsedMedia.isMaster)
        assertFalse(parsedMedia.isLiveStream)
        assertEquals(1, parsedMedia.segments.size)
        assertEquals("AES-128", parsedMedia.segments[0].keyMethod)
        assertEquals("https://cdn.example.com/vod/key.bin", parsedMedia.segments[0].keyUri)
        assertEquals(10L, parsedMedia.segments[0].sequenceNumber)
    }

    @Test
    fun hls_aes128_segment_decryption_roundtrip_succeeds() {
        val plain = "Hello Vidyohatek MPEG-TS segment payload!".toByteArray(Charsets.UTF_8)
        val key = ByteArray(16) { (it + 1).toByte() }
        val iv = HlsDashMuxerEngine.buildHlsIv(42L, "")

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plain)

        val decrypted = HlsDashMuxerEngine.decryptAes128Segment(encrypted, key, iv)
        assertEquals(plain.toList(), decrypted.toList())
    }

    @Test
    fun network_link_extractor_proxy_parser_and_ad_blocker_work() {
        val desc = "شاهد المصدر https://youtu.be/abc123XYZ. وأيضاً https://example.com/file.mp4، ورابط مكرر https://youtu.be/abc123XYZ"
        val links = NetworkClientProvider.extractLinksFromText(desc)
        assertEquals(listOf("https://youtu.be/abc123XYZ", "https://example.com/file.mp4"), links)

        val socksProxy = NetworkClientProvider.parseProxySpec("socks5://127.0.0.1:1080")
        assertNotNull(socksProxy)
        assertEquals(Proxy.Type.SOCKS, socksProxy?.type())

        val httpProxy = NetworkClientProvider.parseProxySpec("192.168.1.5:8888")
        assertNotNull(httpProxy)
        assertEquals(Proxy.Type.HTTP, httpProxy?.type())

        assertTrue(AdBlockFilter.isAdOrTrackerUrl("https://googleads.g.doubleclick.net/pagead/id"))
        assertFalse(AdBlockFilter.isAdOrTrackerUrl("https://cdn.vimeo.com/video/1080p.mp4"))

        assertEquals("MP4", AdBlockFilter.detectMediaCandidateLabel("https://cdn.site.com/clip.mp4?token=123"))
        assertEquals("HLS (M3U8)", AdBlockFilter.detectMediaCandidateLabel("https://live.site.com/stream.m3u8"))
        assertNull(AdBlockFilter.detectMediaCandidateLabel("https://pagead2.googlesyndication.com/clip.mp4"))
    }

    @Test
    fun filename_template_and_series_numbering_formats_cleanly() {
        val formattedSeries = YoutubeDlEngine.formatOutputName(
            template = "{title}_{quality}",
            title = "درس المونتاج: الأول",
            quality = "1080p",
            uploader = "قناة المبدع",
            seriesIndex = 3
        )
        assertEquals("03 - درس المونتاج_ الأول_1080p", formattedSeries)
    }

    @Test
    fun room_v3_clipboard_duplicate_guard_and_playlist_watch_work() = runBlocking {
        val clipDao = database.clipboardLinkDao()
        clipDao.upsert(ClipboardLinkEntity(url = "https://example.com/v1.mp4", titleHint = "A"))
        clipDao.upsert(ClipboardLinkEntity(url = "https://example.com/v1.mp4", titleHint = "A2"))
        assertEquals(1, clipDao.observeRecent().first().size)

        val dlDao = database.downloadHistoryDao()
        dlDao.insert(
            DownloadHistoryEntity(
                title = "فيديو مكرر",
                sourceUrl = "https://example.com/video.mp4",
                mode = "EDITOR_READY",
                status = "COMPLETED"
            )
        )
        val duplicate = dlDao.findExistingByUrlAndMode("https://example.com/video.mp4", "EDITOR_READY")
        assertNotNull(duplicate)

        val watchDao = database.playlistWatchDao()
        val wId = watchDao.insert(
            PlaylistWatchEntity(
                title = "سلسلة دروس",
                playlistUrl = "https://youtube.com/playlist?list=PL123"
            )
        )
        watchDao.updateWatchState(wId, 12, "[\"id1\",\"id2\"]", "محدثة", 1000L)
        val watches = watchDao.observeAll().first()
        assertEquals(1, watches.size)
        assertEquals(12, watches.first().itemCount)
    }
}
