package com.example.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.AudiogramVideoGenerator
import com.example.data.downloader.DownloadMode
import com.example.data.downloader.DownloadRequestSpec
import com.example.data.downloader.HlsDashMuxerEngine
import com.example.data.downloader.NetworkClientProvider
import com.example.data.downloader.YoutubeDlEngine
import com.example.data.editor.Media3VideoEditorEngine
import com.example.data.editor.VideoAnalyzerEngine
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.media.DeviceVideoScanner
import com.example.data.media.DuplicateDetectorEngine
import com.example.data.media.HardwareCodecInspector
import com.example.data.media.MediaPermissionsManager
import com.example.data.media.StorageAnalyzer
import com.example.data.network.DlnaMediaCaster
import com.example.data.network.LocalWifiHttpServer
import com.example.data.player.ClipAndGifExporter
import com.example.data.player.FrameColorEngine
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.data.stage8.AutoFolderHighlightPlanner
import com.example.data.stage8.CanvasVideoCreationEngine
import com.example.data.stage8.LosslessVideoToolsEngine
import com.example.data.stage8.SmartCompressorEngine
import com.example.data.stage9.GifWebpAndThumbnailEngine
import com.example.data.stage9.VideoDoctorAndComplianceEngine
import com.example.data.stage9.VisualDiffAndOcrEngine
import com.example.data.stage10.ReactionAndMultiTakeEngine
import com.example.data.stage10.SelfieSegmentationEngine
import com.example.data.stage11.AesZipShareEngine
import com.example.data.stage11.PrivateVaultEngine
import com.example.data.stage11.SmartCleanerAndBackupEngine
import com.example.data.stage11.ThermalAndBatteryGuard
import com.example.data.tasks.AutomationPipelineRunner
import com.example.data.tasks.TaskCenterManager
import com.example.worker.DownloadWorkScheduler
import com.example.worker.Stage8BatchScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: VidyohatekDatabase by lazy { VidyohatekDatabase.getInstance(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val permissionsManager: MediaPermissionsManager by lazy { MediaPermissionsManager(appContext) }
    val videoScanner: DeviceVideoScanner by lazy { DeviceVideoScanner(appContext, permissionsManager) }
    val duplicateEngine: DuplicateDetectorEngine by lazy {
        DuplicateDetectorEngine(appContext, database.videoHashCacheDao())
    }
    val storageAnalyzer: StorageAnalyzer by lazy { StorageAnalyzer() }
    val codecInspector: HardwareCodecInspector by lazy { HardwareCodecInspector() }

    val studioRepository: StudioRepository by lazy {
        StudioRepository(
            projectDraftDao = database.projectDraftDao(),
            personalTemplateDao = database.personalTemplateDao(),
            automationRecipeDao = database.automationRecipeDao(),
            downloadHistoryDao = database.downloadHistoryDao(),
            playlistWatchDao = database.playlistWatchDao(),
            prompterDao = database.prompterDao(),
            vaultItemDao = database.vaultItemDao(),
            taskLogDao = database.taskLogDao(),
            settingsDataStore = settingsDataStore
        )
    }

    val mediaRepository: MediaRepository by lazy {
        MediaRepository(
            context = appContext,
            permissionsManager = permissionsManager,
            videoScanner = videoScanner,
            duplicateEngine = duplicateEngine,
            storageAnalyzer = storageAnalyzer,
            codecInspector = codecInspector,
            videoTagDao = database.videoTagDao(),
            bookmarkDao = database.videoBookmarkDao(),
            taskLogDao = database.taskLogDao()
        )
    }

    // Stage 2 Services & Engines
    val taskCenterManager: TaskCenterManager by lazy {
        TaskCenterManager(database.taskLogDao())
    }

    val frameColorEngine: FrameColorEngine by lazy {
        FrameColorEngine(appContext)
    }

    val clipAndGifExporter: ClipAndGifExporter by lazy {
        ClipAndGifExporter(appContext)
    }

    val sharedExoPlayer: ExoPlayer by lazy {
        createSharedExoPlayer()
    }

    // Stage 3: Super Downloader Engines & WorkManager Scheduler
    val networkClientProvider: NetworkClientProvider by lazy {
        NetworkClientProvider()
    }

    val hlsDashMuxerEngine: HlsDashMuxerEngine by lazy {
        HlsDashMuxerEngine(networkClientProvider)
    }

    val youtubeDlEngine: YoutubeDlEngine by lazy {
        YoutubeDlEngine(appContext, networkClientProvider, hlsDashMuxerEngine)
    }

    val downloadWorkScheduler: DownloadWorkScheduler by lazy {
        DownloadWorkScheduler(
            context = appContext,
            downloadHistoryDao = database.downloadHistoryDao(),
            settingsDataStore = settingsDataStore
        )
    }

    fun downloadHistoryDao() = database.downloadHistoryDao()

    val localWifiServer: LocalWifiHttpServer by lazy {
        LocalWifiHttpServer(
            context = appContext,
            mediaRepository = mediaRepository,
            projectDraftDao = database.projectDraftDao(),
            downloadHistoryDao = database.downloadHistoryDao(),
            taskCenterManager = taskCenterManager,
            onRemoteEnqueue = { url, customTitle ->
                appScope.launch {
                    downloadWorkScheduler.enqueueDownload(
                        DownloadRequestSpec(
                            sourceUrl = url,
                            title = customTitle,
                            mode = DownloadMode.EDITOR_READY,
                            allowDuplicate = true
                        )
                    )
                }
            }
        )
    }

    val dlnaMediaCaster: DlnaMediaCaster by lazy {
        DlnaMediaCaster(
            context = appContext,
            localWifiServer = localWifiServer,
            taskCenterManager = taskCenterManager
        )
    }

    val automationPipelineRunner: AutomationPipelineRunner by lazy {
        AutomationPipelineRunner(
            context = appContext,
            recipeDao = database.automationRecipeDao(),
            mediaRepository = mediaRepository,
            localWifiServer = localWifiServer,
            dlnaMediaCaster = dlnaMediaCaster,
            videoHashCacheDao = database.videoHashCacheDao(),
            projectDraftDao = database.projectDraftDao(),
            taskCenterManager = taskCenterManager
        )
    }

    // Stage 4: Multi-Track Video Editor Engines
    val videoAnalyzerEngine: VideoAnalyzerEngine by lazy {
        VideoAnalyzerEngine(appContext)
    }

    val media3VideoEditorEngine: Media3VideoEditorEngine by lazy {
        Media3VideoEditorEngine(appContext, videoAnalyzerEngine)
    }

    // Stage 7: Full Audio Engineering & Creative Studio
    val audioCodecAndTagEngine: AudioCodecAndTagEngine by lazy {
        AudioCodecAndTagEngine(appContext)
    }

    val audiogramVideoGenerator: AudiogramVideoGenerator by lazy {
        AudiogramVideoGenerator(appContext, audioCodecAndTagEngine)
    }

    // Stage 8: Auto Content Creation, Smart Compressor & Lossless Tools
    val losslessVideoToolsEngine: LosslessVideoToolsEngine by lazy {
        LosslessVideoToolsEngine(appContext, audioCodecAndTagEngine)
    }

    val smartCompressorEngine: SmartCompressorEngine by lazy {
        SmartCompressorEngine(appContext, losslessVideoToolsEngine)
    }

    val autoFolderHighlightPlanner: AutoFolderHighlightPlanner by lazy {
        AutoFolderHighlightPlanner(appContext, losslessVideoToolsEngine)
    }

    val canvasVideoCreationEngine: CanvasVideoCreationEngine by lazy {
        CanvasVideoCreationEngine(appContext, audioCodecAndTagEngine, losslessVideoToolsEngine)
    }

    val stage8BatchScheduler: Stage8BatchScheduler by lazy {
        Stage8BatchScheduler(appContext)
    }

    // Stage 9: Video Doctor, Compliance, Visual Diff, OCR, GIF/WebP & Thumbnail Studio
    val videoDoctorAndComplianceEngine: VideoDoctorAndComplianceEngine by lazy {
        VideoDoctorAndComplianceEngine(appContext, losslessVideoToolsEngine)
    }

    val visualDiffAndOcrEngine: VisualDiffAndOcrEngine by lazy {
        VisualDiffAndOcrEngine(appContext, canvasVideoCreationEngine)
    }

    val gifWebpAndThumbnailEngine: GifWebpAndThumbnailEngine by lazy {
        GifWebpAndThumbnailEngine(appContext)
    }

    // Stage 10: Capture, Teleprompter, Screen Recorder, Clapperboard & Offline Selfie Segmentation
    val selfieSegmentationEngine: SelfieSegmentationEngine by lazy {
        SelfieSegmentationEngine(appContext, losslessVideoToolsEngine)
    }

    val reactionAndMultiTakeEngine: ReactionAndMultiTakeEngine by lazy {
        ReactionAndMultiTakeEngine(appContext, audioCodecAndTagEngine, losslessVideoToolsEngine)
    }

    // Stage 11: Security, Vault, AES Encrypted ZIP, Thermal Guard, Smart Cleaner & Full Backup
    val privateVaultEngine: PrivateVaultEngine by lazy {
        PrivateVaultEngine(appContext, database.vaultItemDao())
    }

    val aesZipShareEngine: AesZipShareEngine by lazy {
        AesZipShareEngine(appContext, privateVaultEngine)
    }

    val thermalAndBatteryGuard: ThermalAndBatteryGuard by lazy {
        ThermalAndBatteryGuard(appContext)
    }

    val smartCleanerAndBackupEngine: SmartCleanerAndBackupEngine by lazy {
        SmartCleanerAndBackupEngine(
            context = appContext,
            database = database,
            settingsDataStore = settingsDataStore,
            codecInspector = codecInspector,
            thermalGuard = thermalAndBatteryGuard,
            vaultEngine = privateVaultEngine
        )
    }

    @OptIn(UnstableApi::class)
    private fun createSharedExoPlayer(): ExoPlayer {
        val trackSelector = DefaultTrackSelector(appContext)
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(C.USAGE_MEDIA)
            .build()
        return ExoPlayer.Builder(appContext)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
}
