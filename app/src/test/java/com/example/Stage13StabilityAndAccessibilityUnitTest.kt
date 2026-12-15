package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.core.util.ActionDebouncer
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.core.util.ThumbnailBitmapPoolAndCache
import com.example.core.util.ltrIsolate
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.remote.downloader.HlsDashMuxerEngine
import com.example.data.remote.downloader.NetworkClientProvider
import com.example.data.remote.downloader.YoutubeDlEngine
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.media.DeviceVideoScanner
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.media.MediaPermissionsManager
import com.example.data.local.media.StorageAnalyzer
import com.example.data.repository.DownloaderGateway
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.data.local.stage8.CanvasVideoCreationEngine
import com.example.data.model.CompressionResolutionPreset
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.local.stage8.SmartCompressorEngine
import com.example.data.model.VideoCompressionCodec
import com.example.data.model.TargetSocialPlatform
import com.example.data.local.stage9.VideoDoctorAndComplianceEngine
import com.example.data.local.stage9.VisualDiffAndOcrEngine
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.SmartAlbumType
import com.example.data.model.SortOption
import com.example.service.FloatingToolboxService
import com.example.core.ui.AppRoute
import com.example.core.ui.DeepLinkAndIntentParser
import com.example.feature.downloader.DownloaderViewModel
import com.example.feature.gallery.GalleryViewModel
import com.example.feature.compressor.SmartCompressorTab
import com.example.feature.compressor.SmartCompressorViewModel
import com.example.feature.videodoctor.VideoDoctorViewModel
import com.example.worker.DownloadWorkScheduler
import com.example.worker.Stage8BatchScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage13StabilityAndAccessibilityUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: VidyohatekDatabase
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var studioRepo: StudioRepository
    private lateinit var mediaRepo: MediaRepository
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        runCatching { WorkManager.getInstance(context) }.onFailure {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        db = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsDataStore(context)
        val perms = MediaPermissionsManager(context)
        studioRepo = StudioRepository(
            projectDraftDao = db.projectDraftDao(),
            personalTemplateDao = db.personalTemplateDao(),
            automationRecipeDao = db.automationRecipeDao(),
            downloadHistoryDao = db.downloadHistoryDao(),
            playlistWatchDao = db.playlistWatchDao(),
            prompterDao = db.prompterDao(),
            vaultItemDao = db.vaultItemDao(),
            taskLogDao = db.taskLogDao(),
            settingsDataStore = settingsStore
        )
        mediaRepo = MediaRepository(
            context = context,
            permissionsManager = perms,
            videoScanner = DeviceVideoScanner(context, perms),
            duplicateEngine = DuplicateDetectorEngine(context, db.videoHashCacheDao()),
            storageAnalyzer = StorageAnalyzer(),
            codecInspector = HardwareCodecInspector(),
            videoTagDao = db.videoTagDao(),
            bookmarkDao = db.videoBookmarkDao(),
            taskLogDao = db.taskLogDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun thumbnailBitmapPoolAndCache_evictsLru_reusesMutableBitmap_andTrimsMemory() {
        val cache = ThumbnailBitmapPoolAndCache(maxMemoryKb = 512, maxPoolBytes = 2 * 1024 * 1024)

        assertNull(cache.get("missing"))
        val bmp1 = cache.acquireMutableBitmap(160, 120)
        cache.put("k1", bmp1)
        val fetched = cache.get("k1")
        assertSame(bmp1, fetched)

        // Fill beyond 512 KB cache limit to trigger LRU eviction into the reuse pool
        // Each 200x200 ARGB_8888 bitmap = 160 KB
        repeat(6) { idx ->
            val item = cache.acquireMutableBitmap(200, 200)
            cache.put("fill_$idx", item)
        }
        val metricsAfterFill = cache.metrics()
        assertEquals(1L, metricsAfterFill.hits)
        assertEquals(1L, metricsAfterFill.misses)
        assertTrue(metricsAfterFill.currentKb <= 512)
        assertTrue("Evicted mutable bitmaps should move to reuse pool", metricsAfterFill.pooledBitmaps > 0)

        // Reuse exact size from pool instead of allocating a fresh Bitmap
        val reused = cache.acquireMutableBitmap(200, 200)
        assertFalse(reused.isRecycled)
        assertEquals(200, reused.width)
        assertEquals(200, reused.height)
        assertEquals(metricsAfterFill.pooledBitmaps - 1, cache.metrics().pooledBitmaps)

        // scaleIntoPooledBitmap produces exact target dimensions and ARGB_8888
        val src = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val scaled = cache.scaleIntoPooledBitmap(src, 160, 90, recycleSource = true)
        assertTrue(src.isRecycled)
        assertEquals(160, scaled.width)
        assertEquals(90, scaled.height)
        assertEquals(Bitmap.Config.ARGB_8888, scaled.config)

        // System memory pressure trim clears everything
        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        val trimmedMetrics = cache.metrics()
        assertEquals(0, trimmedMetrics.currentKb)
        assertEquals(0, trimmedMetrics.pooledBitmaps)
    }

    @Test
    fun storagePreflightGuard_evaluatesSufficientAndInsufficientSpaceWithArabicLtrMessage() {
        val dir = tempFolder.root
        val ok = StoragePreflightGuard.checkSpace(
            targetDir = dir,
            estimatedOutputBytes = 20L * 1024L * 1024L,
            minSafetyMarginMb = 48,
            provider = { 512L * 1024L * 1024L }
        )
        assertTrue(ok is StorageCheckResult.Sufficient)

        val fail = StoragePreflightGuard.checkSpace(
            targetDir = dir,
            estimatedOutputBytes = 100L * 1024L * 1024L,
            minSafetyMarginMb = 48,
            safetyMultiplier = 1.25f,
            provider = { 24L * 1024L * 1024L }
        )
        assertTrue(fail is StorageCheckResult.Insufficient)
        val insufficient = fail as StorageCheckResult.Insufficient
        assertEquals(24L * 1024L * 1024L, insufficient.availableBytes)
        assertEquals(125L * 1024L * 1024L, insufficient.requiredBytes)
        assertTrue(insufficient.messageAr.contains("المساحة التخزينية المتاحة غير كافية"))
        assertTrue(insufficient.messageAr.contains("\u2066"))
    }

    @Test
    fun actionDebouncer_blocksRapidDuplicatesAndAllowsAfterWindow() {
        var nowMs = 1_000L
        val debouncer = ActionDebouncer(defaultWindowMs = 1_200L, clockMs = { nowMs })

        assertTrue(debouncer.shouldAllow("job_A"))
        nowMs = 1_500L
        assertFalse("Duplicate within 1200ms must be blocked", debouncer.shouldAllow("job_A"))
        assertTrue("Independent key must be allowed immediately", debouncer.shouldAllow("job_B"))

        nowMs = 2_200L
        assertTrue("Action must be allowed again once window expires", debouncer.shouldAllow("job_A"))
    }

    @Test
    fun mediaEdgeCaseGuards_rejectsBlankMissingEmptyFilesAndAcceptsValidFile() {
        assertTrue(MediaEdgeCaseGuards.validateReadableMediaUri(context, "").isFailure)
        assertTrue(MediaEdgeCaseGuards.validateReadableMediaUri(context, "file:///does/not/exist.mp4").isFailure)

        val emptyFile = tempFolder.newFile("empty_corrupted.mp4")
        val emptyRes = MediaEdgeCaseGuards.validateReadableMediaUri(context, Uri.fromFile(emptyFile).toString())
        assertTrue(emptyRes.isFailure)
        assertTrue(emptyRes.exceptionOrNull()?.message.orEmpty().contains("فارغ"))

        val validFile = tempFolder.newFile("valid_clip.mp4").apply {
            writeBytes(ByteArray(128) { 0x42 })
        }
        val validRes = MediaEdgeCaseGuards.validateReadableMediaUri(context, Uri.fromFile(validFile).toString())
        assertTrue(validRes.isSuccess)
    }

    @Test
    fun deepLinkAndIntentParser_resolvesShareSheetViewCustomLinksAndShortcuts() {
        val sendText = DeepLinkAndIntentParser.parseLaunchSpec(
            action = Intent.ACTION_SEND,
            mimeType = "text/plain",
            dataUri = null,
            extraText = "شاهد هذا المقطع https://vimeo.com/123456789 الآن"
        )
        assertEquals(AppRoute.Downloader(initialUrl = "https://vimeo.com/123456789"), sendText)

        val sharedVideoUri = Uri.parse("content://media/external/video/media/99")
        val sendVideo = DeepLinkAndIntentParser.parseLaunchSpec(
            action = Intent.ACTION_SEND,
            mimeType = "video/mp4",
            dataUri = null,
            streamUri = sharedVideoUri
        )
        assertEquals(AppRoute.EditorStudio(initialVideoUri = sharedVideoUri.toString()), sendVideo)

        val sharedAudioUri = Uri.parse("content://media/external/audio/media/77")
        val sendAudio = DeepLinkAndIntentParser.parseLaunchSpec(
            action = Intent.ACTION_SEND,
            mimeType = "audio/mpeg",
            dataUri = null,
            streamUri = sharedAudioUri
        )
        assertEquals(AppRoute.AudioStudio(initialMediaUri = sharedAudioUri.toString()), sendAudio)

        val viewVideo = DeepLinkAndIntentParser.parseLaunchSpec(
            action = Intent.ACTION_VIEW,
            mimeType = "video/mp4",
            dataUri = Uri.parse("content://media/external/video/media/15/clip.mp4")
        )
        assertTrue(viewVideo is AppRoute.VideoPlayer)
        assertEquals("clip.mp4", (viewVideo as AppRoute.VideoPlayer).videoTitle)

        assertEquals(
            AppRoute.EditorStudio(initialVideoUri = "content://v/1"),
            DeepLinkAndIntentParser.parseLaunchSpec(
                action = Intent.ACTION_VIEW,
                mimeType = null,
                dataUri = Uri.parse("vidyohatek://open/editor?uri=content%3A%2F%2Fv%2F1")
            )
        )
        assertEquals(
            AppRoute.Downloader(initialUrl = "https://example.com/v.mp4"),
            DeepLinkAndIntentParser.parseLaunchSpec(
                action = Intent.ACTION_VIEW,
                mimeType = null,
                dataUri = Uri.parse("vidyohatek://open/downloader?url=https%3A%2F%2Fexample.com%2Fv.mp4")
            )
        )
        assertEquals(
            AppRoute.Compressor(initialVideoUri = "content://v/2"),
            DeepLinkAndIntentParser.parseLaunchSpec(
                action = Intent.ACTION_VIEW,
                mimeType = null,
                dataUri = Uri.parse("vidyohatek://open/compressor?uri=content%3A%2F%2Fv%2F2")
            )
        )
        assertEquals(
            AppRoute.VideoDoctor(initialVideoUri = "content://v/3"),
            DeepLinkAndIntentParser.parseLaunchSpec(
                action = Intent.ACTION_VIEW,
                mimeType = null,
                dataUri = Uri.parse("vidyohatek://open/doctor?uri=content%3A%2F%2Fv%2F3")
            )
        )
        assertEquals(
            AppRoute.Vault,
            DeepLinkAndIntentParser.parseLaunchSpec(
                action = Intent.ACTION_VIEW,
                mimeType = null,
                dataUri = Uri.parse("vidyohatek://open/vault")
            )
        )

        assertEquals(
            AppRoute.Gallery,
            DeepLinkAndIntentParser.parseLaunchSpec(MainActivity.ACTION_SHORTCUT_GALLERY, null, null)
        )
        assertEquals(
            AppRoute.DuplicateFinder,
            DeepLinkAndIntentParser.parseLaunchSpec(MainActivity.ACTION_SHORTCUT_DUPLICATES, null, null)
        )
        assertEquals(
            AppRoute.StorageDashboard,
            DeepLinkAndIntentParser.parseLaunchSpec(MainActivity.ACTION_SHORTCUT_STORAGE, null, null)
        )
        assertEquals(
            AppRoute.CodecInspector,
            DeepLinkAndIntentParser.parseLaunchSpec(MainActivity.ACTION_SHORTCUT_CODECS, null, null)
        )
        assertEquals(
            AppRoute.Teleprompter,
            DeepLinkAndIntentParser.parseLaunchSpec(FloatingToolboxService.ACTION_OPEN_TELEPROMPTER, null, null)
        )
    }

    @Test
    fun savedStateHandle_restoresGalleryDownloaderCompressorAndDoctorViewModels() = runTest {
        // 1. GalleryViewModel
        val galleryHandle = SavedStateHandle()
        val galleryVm1 = GalleryViewModel(mediaRepo, studioRepo, galleryHandle)
        galleryVm1.updateQuery("مونتاج 4K")
        galleryVm1.selectAlbum(SmartAlbumType.ULTRA_HD_4K)
        galleryVm1.toggle60FpsOnly()
        galleryVm1.selectMinSizeMb(100)
        galleryVm1.selectSort(SortOption.SIZE_DESC)

        val galleryVm2 = GalleryViewModel(mediaRepo, studioRepo, galleryHandle)
        val restoredFilter = galleryVm2.uiState.value.filter
        assertEquals("مونتاج 4K", restoredFilter.query)
        assertEquals(SmartAlbumType.ULTRA_HD_4K, restoredFilter.selectedAlbum)
        assertTrue(restoredFilter.only60Fps)
        assertEquals(100, restoredFilter.minSizeMb)
        assertEquals(SortOption.SIZE_DESC, restoredFilter.sortOption)

        // 2. DownloaderViewModel
        val dlHandle = SavedStateHandle()
        val netProvider = NetworkClientProvider()
        val ytDl = YoutubeDlEngine(context, netProvider, HlsDashMuxerEngine(netProvider))
        val dlScheduler = DownloadWorkScheduler(context, db.downloadHistoryDao(), settingsStore)
        val dlGateway = DownloaderGateway(context)
        val dlVm1 = DownloaderViewModel(
            youtubeDlEngine = ytDl,
            downloadWorkScheduler = dlScheduler,
            downloadHistoryDao = db.downloadHistoryDao(),
            clipboardLinkDao = db.clipboardLinkDao(),
            playlistWatchDao = db.playlistWatchDao(),
            studioRepository = studioRepo,
            downloaderGateway = dlGateway,
            savedStateHandle = dlHandle
        )
        dlVm1.updateUrlInput("https://example.org/stream.m3u8")
        dlVm1.selectTab(2)
        dlVm1.selectMode(DownloadMode.AUDIO_ONLY)
        dlVm1.selectAudioFormat(AudioTargetFormat.MP3)
        dlVm1.updateClipRange("10", "45")

        val dlVm2 = DownloaderViewModel(
            youtubeDlEngine = ytDl,
            downloadWorkScheduler = dlScheduler,
            downloadHistoryDao = db.downloadHistoryDao(),
            clipboardLinkDao = db.clipboardLinkDao(),
            playlistWatchDao = db.playlistWatchDao(),
            studioRepository = studioRepo,
            downloaderGateway = dlGateway,
            savedStateHandle = dlHandle
        )
        assertEquals("https://example.org/stream.m3u8", dlVm2.uiState.value.urlInput)
        assertEquals(2, dlVm2.uiState.value.selectedTab)
        assertEquals(DownloadMode.AUDIO_ONLY, dlVm2.uiState.value.selectedMode)
        assertEquals(AudioTargetFormat.MP3, dlVm2.uiState.value.selectedAudioFormat)
        assertEquals("10", dlVm2.uiState.value.clipStartInput)
        assertEquals("45", dlVm2.uiState.value.clipEndInput)

        // 3. SmartCompressorViewModel
        val compHandle = SavedStateHandle()
        val audioEngine = AudioCodecAndTagEngine(context)
        val lossless = LosslessVideoToolsEngine(context, audioEngine)
        val compEngine = SmartCompressorEngine(context, lossless)
        val batchScheduler = Stage8BatchScheduler(context)
        val taskManager = TaskCenterManager(db.taskLogDao())

        val compVm1 = SmartCompressorViewModel(
            studioRepository = studioRepo,
            compressorEngine = compEngine,
            losslessTools = lossless,
            batchScheduler = batchScheduler,
            taskCenterManager = taskManager,
            savedStateHandle = compHandle
        )
        compVm1.selectTab(SmartCompressorTab.BATCH_AND_SPLIT)
        compVm1.setCodec(VideoCompressionCodec.HEVC_H265)
        compVm1.setResolutionPreset(CompressionResolutionPreset.P1080)
        compVm1.setTargetFileSizeMb(18f)

        val compVm2 = SmartCompressorViewModel(
            studioRepository = studioRepo,
            compressorEngine = compEngine,
            losslessTools = lossless,
            batchScheduler = batchScheduler,
            taskCenterManager = taskManager,
            savedStateHandle = compHandle
        )
        assertEquals(SmartCompressorTab.BATCH_AND_SPLIT, compVm2.uiState.value.activeTab)
        assertEquals(VideoCompressionCodec.HEVC_H265, compVm2.uiState.value.codec)
        assertEquals(CompressionResolutionPreset.P1080, compVm2.uiState.value.resolutionPreset)
        assertTrue(compVm2.uiState.value.useTargetFileSizeMode)
        assertEquals(18f, compVm2.uiState.value.targetFileSizeMb, 0.01f)

        // 4. VideoDoctorViewModel
        val docHandle = SavedStateHandle()
        val docEngine = VideoDoctorAndComplianceEngine(context, lossless)
        val canvasEngine = CanvasVideoCreationEngine(context, audioEngine, lossless)
        val diffEngine = VisualDiffAndOcrEngine(context, canvasEngine)

        val docVm1 = VideoDoctorViewModel(studioRepo, docEngine, diffEngine, taskManager, docHandle)
        docVm1.selectTab(1)
        docVm1.selectPlatform(TargetSocialPlatform.TIKTOK)
        docVm1.updateAudioSyncOffsetMs(-350)

        val docVm2 = VideoDoctorViewModel(studioRepo, docEngine, diffEngine, taskManager, docHandle)
        assertEquals(1, docVm2.uiState.value.selectedTab)
        assertEquals(TargetSocialPlatform.TIKTOK, docVm2.uiState.value.selectedPlatform)
        assertEquals(-350, docVm2.uiState.value.audioSyncOffsetMs)

        advanceUntilIdle()
    }

    @Test
    fun ltrIsolate_wrapsTechnicalTokensWithDirectionalIsolates() {
        listOf("#FF00AA", "1250 ms", "1920x1080", "https://example.com").forEach { token ->
            val isolated = ltrIsolate(token)
            assertEquals("\u2066$token\u2069", isolated)
            assertTrue(isolated.startsWith("\u2066"))
            assertTrue(isolated.endsWith("\u2069"))
        }
    }
}
