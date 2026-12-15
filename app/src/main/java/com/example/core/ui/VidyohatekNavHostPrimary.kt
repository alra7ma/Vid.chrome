package com.example.core.ui

import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.example.data.model.VideoItem
import com.example.di.AppContainer
import com.example.feature.codecs.CodecInspectorScreen
import com.example.feature.codecs.CodecInspectorViewModel
import com.example.feature.dlna.DlnaCasterScreen
import com.example.feature.dlna.DlnaCasterViewModel
import com.example.feature.duplicates.DuplicateFinderScreen
import com.example.feature.duplicates.DuplicateFinderViewModel
import com.example.feature.gallery.GalleryScreen
import com.example.feature.gallery.GalleryViewModel
import com.example.feature.player.VideoPlayerScreen
import com.example.feature.player.VideoPlayerViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel
import com.example.feature.storage.LargeFilesScreen
import com.example.feature.storage.StorageDashboardScreen
import com.example.feature.storage.StorageViewModel
import com.example.feature.studio.StudioScreen
import com.example.feature.studio.StudioViewModel
import com.example.feature.tasks.TaskCenterScreen
import com.example.feature.tasks.TaskCenterViewModel
import com.example.feature.tools.ToolsHubScreen
import com.example.feature.wifi.WifiShareScreen
import com.example.feature.wifi.WifiShareViewModel

internal fun NavGraphBuilder.addPrimaryNavDestinations(
    navController: NavHostController,
    container: AppContainer,
    snackbarHostState: SnackbarHostState,
    isInPictureInPicture: Boolean,
    onEnterPip: () -> Unit,
    onNavigateTopLevel: (AppRoute) -> Unit,
    onOpenVideoInPlayer: (VideoItem) -> Unit,
    onOpenFirstAvailableVideoInPlayer: () -> Unit
) {
    composable<AppRoute.Studio> {
        val vm: StudioViewModel = viewModel(
            factory = StudioViewModel.Factory(
                container.studioRepository,
                container.mediaRepository
            )
        )
        StudioScreen(
            viewModel = vm,
            snackbarHostState = snackbarHostState,
            onOpenGallery = { onNavigateTopLevel(AppRoute.Gallery) },
            onPlayVideo = onOpenVideoInPlayer,
            onOpenLatestPlayer = { latest ->
                if (latest != null) onOpenVideoInPlayer(latest) else onOpenFirstAvailableVideoInPlayer()
            },
            onOpenWifiShare = { navController.navigate(AppRoute.WifiShare) },
            onOpenDlnaCast = { navController.navigate(AppRoute.DlnaCast()) },
            onOpenTaskCenter = { navController.navigate(AppRoute.TaskCenter) },
            onOpenDownloader = { navController.navigate(AppRoute.Downloader()) },
            onOpenWebSniffer = { navController.navigate(AppRoute.WebSniffer()) },
            onOpenDuplicates = { navController.navigate(AppRoute.DuplicateFinder) },
            onOpenStorageDashboard = { navController.navigate(AppRoute.StorageDashboard) },
            onOpenLargeFiles = { navController.navigate(AppRoute.LargeFiles) },
            onOpenCodecInspector = { navController.navigate(AppRoute.CodecInspector) },
            onOpenEditor = { draftId -> navController.navigate(AppRoute.EditorStudio(projectId = draftId)) },
            onOpenAudioStudio = { navController.navigate(AppRoute.AudioStudio()) },
            onOpenAutoCreation = { navController.navigate(AppRoute.AutoCreationStudio()) },
            onOpenCompressor = { navController.navigate(AppRoute.Compressor()) },
            onOpenVideoDoctor = { navController.navigate(AppRoute.VideoDoctor()) },
            onOpenThumbnailStudio = { navController.navigate(AppRoute.ThumbnailStudio()) },
            onOpenTeleprompter = { navController.navigate(AppRoute.Teleprompter) },
            onOpenCaptureStudio = { navController.navigate(AppRoute.CaptureStudio()) },
            onOpenVault = { navController.navigate(AppRoute.Vault) }
        )
    }

    composable<AppRoute.Gallery> {
        val vm: GalleryViewModel = viewModel(
            factory = GalleryViewModel.Factory(
                container.mediaRepository,
                container.studioRepository
            )
        )
        GalleryScreen(
            viewModel = vm,
            snackbarHostState = snackbarHostState,
            onPlayVideo = onOpenVideoInPlayer,
            onCastVideo = { video ->
                navController.navigate(AppRoute.DlnaCast(video.uriString, video.title))
            },
            onEditVideo = { video ->
                navController.navigate(AppRoute.EditorStudio(initialVideoUri = video.uriString))
            },
            onCompressVideo = { video ->
                navController.navigate(AppRoute.Compressor(initialVideoUri = video.uriString))
            },
            onInspectDoctor = { video ->
                navController.navigate(AppRoute.VideoDoctor(initialVideoUri = video.uriString))
            },
            onExtractAudio = { video ->
                navController.navigate(AppRoute.AudioStudio(initialMediaUri = video.uriString))
            },
            onCreateThumbnail = { video ->
                navController.navigate(AppRoute.ThumbnailStudio(initialVideoUri = video.uriString))
            }
        )
    }

    composable<AppRoute.ToolsHub> {
        ToolsHubScreen(
            onOpenEditor = { navController.navigate(AppRoute.EditorStudio()) },
            onOpenAudioStudio = { navController.navigate(AppRoute.AudioStudio()) },
            onOpenAutoCreation = { navController.navigate(AppRoute.AutoCreationStudio()) },
            onOpenCompressor = { navController.navigate(AppRoute.Compressor()) },
            onOpenVideoDoctor = { navController.navigate(AppRoute.VideoDoctor()) },
            onOpenThumbnailStudio = { navController.navigate(AppRoute.ThumbnailStudio()) },
            onOpenTeleprompter = { navController.navigate(AppRoute.Teleprompter) },
            onOpenCaptureStudio = { navController.navigate(AppRoute.CaptureStudio()) },
            onOpenVault = { navController.navigate(AppRoute.Vault) },
            onOpenPlayer = onOpenFirstAvailableVideoInPlayer,
            onOpenWifiShare = { navController.navigate(AppRoute.WifiShare) },
            onOpenDlnaCast = { navController.navigate(AppRoute.DlnaCast()) },
            onOpenTaskCenter = { navController.navigate(AppRoute.TaskCenter) },
            onOpenDownloader = { navController.navigate(AppRoute.Downloader()) },
            onOpenWebSniffer = { navController.navigate(AppRoute.WebSniffer()) },
            onOpenDuplicates = { navController.navigate(AppRoute.DuplicateFinder) },
            onOpenStorageDashboard = { navController.navigate(AppRoute.StorageDashboard) },
            onOpenLargeFiles = { navController.navigate(AppRoute.LargeFiles) },
            onOpenCodecInspector = { navController.navigate(AppRoute.CodecInspector) }
        )
    }

    composable<AppRoute.Settings> {
        val vm: SettingsViewModel = viewModel(
            factory = SettingsViewModel.Factory(
                systemServiceGateway = container.gateways.systemServiceGateway,
                studioRepository = container.studioRepository,
                mediaRepository = container.mediaRepository,
                thermalGuard = container.thermalAndBatteryGuard,
                cleanerAndBackupEngine = container.smartCleanerAndBackupEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        SettingsScreen(
            viewModel = vm,
            snackbarHostState = snackbarHostState,
            onOpenVault = { navController.navigate(AppRoute.Vault) }
        )
    }

    composable<AppRoute.VideoPlayer> { entry ->
        val args = entry.toRoute<AppRoute.VideoPlayer>()
        val vm: VideoPlayerViewModel = viewModel(
            factory = VideoPlayerViewModel.Factory(
                exoPlayer = container.sharedExoPlayer,
                mediaRepository = container.mediaRepository,
                playerMediaGateway = container.gateways.playerMediaGateway,
                playbackProgressDao = container.database.playbackProgressDao(),
                abLoopBookmarkDao = container.database.abLoopBookmarkDao(),
                videoBookmarkDao = container.database.videoBookmarkDao(),
                frameColorEngine = container.frameColorEngine,
                clipAndGifExporter = container.clipAndGifExporter,
                taskCenterManager = container.taskCenterManager
            )
        )
        VideoPlayerScreen(
            viewModel = vm,
            initialUri = args.videoUri,
            initialTitle = args.videoTitle,
            isInPictureInPicture = isInPictureInPicture,
            onEnterPip = onEnterPip,
            onOpenDlnaCast = { uri, title -> navController.navigate(AppRoute.DlnaCast(uri, title)) },
            onOpenEditor = { uri -> navController.navigate(AppRoute.EditorStudio(initialVideoUri = uri)) },
            onOpenVideoDoctor = { uri -> navController.navigate(AppRoute.VideoDoctor(initialVideoUri = uri)) },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.WifiShare> {
        val vm: WifiShareViewModel = viewModel(
            factory = WifiShareViewModel.Factory(
                systemServiceGateway = container.gateways.systemServiceGateway,
                server = container.localWifiServer,
                downloadHistoryDao = container.database.downloadHistoryDao()
            )
        )
        WifiShareScreen(viewModel = vm, onBack = { navController.popBackStack() })
    }

    composable<AppRoute.DlnaCast> { entry ->
        val args = entry.toRoute<AppRoute.DlnaCast>()
        val vm: DlnaCasterViewModel = viewModel(
            factory = DlnaCasterViewModel.Factory(
                dlnaMediaCaster = container.dlnaMediaCaster,
                mediaRepository = container.mediaRepository
            )
        )
        DlnaCasterScreen(
            viewModel = vm,
            initialVideoUri = args.videoUri,
            initialVideoTitle = args.videoTitle,
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.TaskCenter> {
        val vm: TaskCenterViewModel = viewModel(
            factory = TaskCenterViewModel.Factory(
                taskCenterManager = container.taskCenterManager,
                studioRepository = container.studioRepository,
                automationRecipeDao = container.database.automationRecipeDao(),
                pipelineRunner = container.automationPipelineRunner
            )
        )
        TaskCenterScreen(viewModel = vm, onBack = { navController.popBackStack() })
    }

    composable<AppRoute.DuplicateFinder> {
        val vm: DuplicateFinderViewModel = viewModel(
            factory = DuplicateFinderViewModel.Factory(
                container.mediaRepository,
                container.studioRepository
            )
        )
        DuplicateFinderScreen(viewModel = vm, onBack = { navController.popBackStack() })
    }

    composable<AppRoute.StorageDashboard> {
        val vm: StorageViewModel = viewModel(
            factory = StorageViewModel.Factory(
                container.mediaRepository,
                container.studioRepository
            )
        )
        StorageDashboardScreen(
            viewModel = vm,
            onOpenLargeFiles = { navController.navigate(AppRoute.LargeFiles) },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.LargeFiles> {
        val vm: StorageViewModel = viewModel(
            factory = StorageViewModel.Factory(
                container.mediaRepository,
                container.studioRepository
            )
        )
        LargeFilesScreen(viewModel = vm, onBack = { navController.popBackStack() })
    }

    composable<AppRoute.CodecInspector> {
        val vm: CodecInspectorViewModel = viewModel(
            factory = CodecInspectorViewModel.Factory(container.mediaRepository)
        )
        CodecInspectorScreen(viewModel = vm, onBack = { navController.popBackStack() })
    }
}
