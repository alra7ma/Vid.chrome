package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.util.MediaCodecCompatUtils
import com.example.data.remote.network.LocalWifiHttpServer
import com.example.data.model.MediaHealthReport
import com.example.data.local.stage9.VisualDiffAndOcrEngine
import com.example.service.FloatingToolboxService
import com.example.service.ScreenRecordService
import com.example.service.VidyohatekLiveWallpaperService
import com.example.service.VidyohatekPlaybackService
import com.example.service.WifiShareService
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage14SecurityAndManifestAuditTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun wifiServer_sanitizesTransferFilenames_andConfinesPaths() {
        val baseDir = tempFolder.newFolder("wifi_uploads")
        val suspicious = "../../evil/../../secret_clip.mp4?token=1"
        val clean = LocalWifiHttpServer.sanitizeTransferFileName(suspicious)
        assertFalse(clean.contains(".."))
        assertFalse(clean.contains("/"))
        assertFalse(clean.contains("\\"))

        val resolved = LocalWifiHttpServer.resolveConfinedTransferFile(baseDir, suspicious)
        assertTrue(MediaCodecCompatUtils.isCanonicalChildOf(resolved, baseDir))
    }

    @Test
    fun wifiServer_validatesRemoteUrls_andRestrictsStreamUris() {
        assertTrue(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("https://cdn.example.com/video.mp4"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("http://192.168.1.50/clip.mp4"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("http://127.0.0.1:8080/secret"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("http://169.254.169.254/latest/meta-data/"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("file:///etc/passwd"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("javascript:alert(1)"))
        assertFalse(LocalWifiHttpServer.isAllowedRemoteDownloadUrl("content://media/external/video/1"))

        val pkg = "com.aistudio.vidyohatek.kmqxrz"
        val allowedMedia = Uri.parse("content://media/external/video/media/42")
        assertTrue(LocalWifiHttpServer.isAllowedStreamUri(pkg, allowedMedia, "video/mp4", isIndexedVideo = true))
        assertTrue(LocalWifiHttpServer.isAllowedStreamUri(pkg, allowedMedia, "audio/mp4", isIndexedVideo = false))

        val fileUri = Uri.parse("file:///data/data/$pkg/files/private_vault/secret.enc")
        assertFalse(LocalWifiHttpServer.isAllowedStreamUri(pkg, fileUri, "video/mp4", isIndexedVideo = true))

        val providerUri = Uri.parse("content://$pkg.fileprovider/backups/backup.zip")
        assertFalse(LocalWifiHttpServer.isAllowedStreamUri(pkg, providerUri, "application/zip", isIndexedVideo = false))

        val vaultUri = Uri.parse("content://media/external/file/vault_playback/tmp.mp4")
        assertFalse(LocalWifiHttpServer.isAllowedStreamUri(pkg, vaultUri, "video/mp4", isIndexedVideo = false))

        val unindexedText = Uri.parse("content://com.example.other/document/notes.txt")
        assertFalse(LocalWifiHttpServer.isAllowedStreamUri(pkg, unindexedText, "text/plain", isIndexedVideo = false))
    }

    @Test
    fun mediaCodecCompatUtils_confinementAndFlagMappingWorkOnApi24() {
        val sandbox = tempFolder.newFolder("sandbox")
        val sibling = tempFolder.newFolder("sandbox_evil")
        val validChild = File(sandbox, "inner/clip.mp4")
        val escapedChild = File(sandbox, "../sandbox_evil/leak.mp4")
        val siblingFile = File(sibling, "leak.mp4")

        assertTrue(MediaCodecCompatUtils.isCanonicalChildOf(validChild, sandbox))
        assertFalse(MediaCodecCompatUtils.isCanonicalChildOf(escapedChild, sandbox))
        assertFalse(MediaCodecCompatUtils.isCanonicalChildOf(siblingFile, sandbox))

        val syncCodec = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(MediaExtractor.SAMPLE_FLAG_SYNC)
        assertTrue((syncCodec and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0)
        val partialCodec = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)
        assertTrue((partialCodec and MediaCodec.BUFFER_FLAG_PARTIAL_FRAME) != 0)
        assertEquals(0, MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(MediaExtractor.SAMPLE_FLAG_ENCRYPTED))
    }

    @Test
    fun htmlAlbumReport_escapesUntrustedFilenameAndOcrCharacters() {
        val report = MediaHealthReport(
            uriString = "content://media/external/video/media/1",
            displayName = "clip_<script>alert(1)</script>.mp4",
            width = 1920,
            height = 1080,
            rotationDegrees = 0,
            fps = 30f,
            videoCodec = "video/avc",
            audioCodec = "audio/mp4a-latm",
            videoBitrateBps = 2_000_000L,
            audioBitrateBps = 128_000L,
            audioSampleRateHz = 48000,
            audioChannels = 2,
            durationMs = 5000L,
            sizeBytes = 1024L,
            sha256Hex = "abcdef0123456789",
            hasMoovFirst = true,
            containerType = "MP4",
            metadataTagsFound = emptyList(),
            healthScore = 95,
            healthNotes = emptyList()
        )
        val html = VisualDiffAndOcrEngine.buildSelfContainedHtmlString(
            report = report,
            frames = emptyList(),
            ocrText = "<img src=x onerror=alert(2)>"
        )
        assertFalse(html.contains("<script>"))
        assertFalse(html.contains("<img src=x"))
        assertTrue(html.contains("&lt;script&gt;"))
        assertTrue(html.contains("&lt;img src=x"))
    }

    @Test
    fun manifestAndFileProvider_registerAllServicesAndNarrowSharedPaths() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val expectedServices = listOf(
            VidyohatekPlaybackService::class.java,
            WifiShareService::class.java,
            VidyohatekLiveWallpaperService::class.java,
            ScreenRecordService::class.java,
            FloatingToolboxService::class.java
        )
        expectedServices.forEach { svcClass ->
            val info = pm.getServiceInfo(ComponentName(context, svcClass), PackageManager.GET_META_DATA)
            assertEquals(context.packageName, info.packageName)
        }

        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS)
        val fileProvider = pkgInfo.providers?.firstOrNull { it.authority == "${context.packageName}.fileprovider" }
        assertTrue("FileProvider must be declared", fileProvider != null)
        assertFalse("FileProvider must not be exported", fileProvider!!.exported)

        val parser = context.resources.getXml(R.xml.file_paths)
        val cachePaths = mutableListOf<String>()
        var eventType = parser.eventType
        while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "cache-path") {
                val p = parser.getAttributeValue(null, "path")
                    ?: parser.getAttributeValue("http://schemas.android.com/apk/res/android", "path")
                if (p != null) cachePaths += p
            }
            eventType = parser.next()
        }
        assertFalse("FileProvider must never expose root cache '.'", cachePaths.contains("."))
        assertTrue(cachePaths.contains("encrypted_zips/"))
        assertTrue(cachePaths.contains("diagnostics/"))
        assertTrue(cachePaths.contains("backups/"))
    }

    @Test
    fun roadmap_all14StagesMarkedCompleted_andAppIdMatchesConsistentReleaseId() {
        assertEquals(14, VidyohatekRoadmapStages.size)
        assertTrue(VidyohatekRoadmapStages.all { it.isCompleted })
        assertEquals("com.aistudio.vidyohatek.kmqxrz", BuildConfig.APPLICATION_ID)
    }
}
