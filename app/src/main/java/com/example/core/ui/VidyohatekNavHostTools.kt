package com.example.core.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.example.di.AppContainer
import com.example.feature.audio.AudioStudioScreen
import com.example.feature.audio.AudioStudioViewModel
import com.example.feature.autocreation.AutoCreationScreen
import com.example.feature.autocreation.AutoCreationViewModel
import com.example.feature.capturestudio.CaptureStudioScreen
import com.example.feature.capturestudio.CaptureStudioViewModel
import com.example.feature.compressor.SmartCompressorScreen
import com.example.feature.compressor.SmartCompressorViewModel
import com.example.feature.downloader.DownloaderScreen
import com.example.feature.downloader.DownloaderViewModel
import com.example.feature.editor.EditorStudioScreen
import com.example.feature.editor.EditorViewModel
import com.example.feature.sniffer.WebSnifferScreen
import com.example.feature.sniffer.WebSnifferViewModel
import com.example.feature.teleprompter.TeleprompterCameraScreen
import com.example.feature.teleprompter.TeleprompterViewModel
import com.example.feature.thumbnailstudio.ThumbnailGifWallpaperScreen
import com.example.feature.thumbnailstudio.ThumbnailGifWallpaperViewModel
import com.example.feature.vault.PrivateVaultScreen
import com.example.feature.vault.PrivateVaultViewModel
import com.example.feature.videodoctor.VideoDoctorScreen
import com.example.feature.videodoctor.VideoDoctorViewModel

internal fun NavGraphBuilder.addToolNavDestinations(
    navController: NavHostController,
    container: AppContainer,
    onRegisterVolumeScroll: (((Float) -> Unit)?) -> Unit
) {
    composable<AppRoute.Downloader> { entry ->
        val args = entry.toRoute<AppRoute.Downloader>()
        val vm: DownloaderViewModel = viewModel(
            factory = DownloaderViewModel.Factory(
                youtubeDlEngine = container.youtubeDlEngine,
                downloadWorkScheduler = container.downloadWorkScheduler,
                downloadHistoryDao = container.database.downloadHistoryDao(),
                clipboardLinkDao = container.database.clipboardLinkDao(),
                playlistWatchDao = container.database.playlistWatchDao(),
                studioRepository = container.studioRepository,
                downloaderGateway = container.gateways.downloaderGateway
            )
        )
        DownloaderScreen(
            viewModel = vm,
            initialUrl = args.initialUrl,
            onOpenWebSniffer = { rawUrl ->
                val target = if (rawUrl.startsWith("http", true)) rawUrl else "https://vimeo.com/watch"
                navController.navigate(AppRoute.WebSniffer(target))
            },
            onPlayLocalVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.WebSniffer> { entry ->
        val args = entry.toRoute<AppRoute.WebSniffer>()
        val vm: WebSnifferViewModel = viewModel(
            factory = WebSnifferViewModel.Factory(
                downloadWorkScheduler = container.downloadWorkScheduler,
                clipboardLinkDao = container.database.clipboardLinkDao(),
                settingsDataStore = container.settingsDataStore
            )
        )
        WebSnifferScreen(
            viewModel = vm,
            initialUrl = args.initialUrl,
            onSendToDownloader = { detectedUrl ->
                navController.navigate(AppRoute.Downloader(detectedUrl)) {
                    launchSingleTop = true
                }
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.EditorStudio> { entry ->
        val args = entry.toRoute<AppRoute.EditorStudio>()
        val vm: EditorViewModel = viewModel(
            factory = EditorViewModel.Factory(
                mediaRepository = container.mediaRepository,
                studioRepository = container.studioRepository,
                editorGateway = container.gateways.editorMediaGateway,
                projectDraftDao = container.database.projectDraftDao(),
                personalTemplateDao = container.database.personalTemplateDao(),
                analyzerEngine = container.videoAnalyzerEngine,
                editorEngine = container.media3VideoEditorEngine,
                taskCenterManager = container.taskCenterManager,
                thermalGuard = container.thermalAndBatteryGuard
            )
        )
        EditorStudioScreen(
            viewModel = vm,
            initialProjectId = args.projectId,
            initialVideoUri = args.initialVideoUri,
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.AudioStudio> { entry ->
        val args = entry.toRoute<AppRoute.AudioStudio>()
        val vm: AudioStudioViewModel = viewModel(
            factory = AudioStudioViewModel.Factory(
                studioRepository = container.studioRepository,
                audioGateway = container.gateways.audioStudioGateway,
                createPlaybackGateway = { container.gateways.createAudioStudioPlaybackGateway() },
                codecEngine = container.audioCodecAndTagEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        AudioStudioScreen(
            viewModel = vm,
            initialMediaUri = args.initialMediaUri,
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.AutoCreationStudio> { entry ->
        val args = entry.toRoute<AppRoute.AutoCreationStudio>()
        val vm: AutoCreationViewModel = viewModel(
            factory = AutoCreationViewModel.Factory(
                gateway = container.gateways.autoCreationGateway,
                studioRepository = container.studioRepository,
                audioEngine = container.audioCodecAndTagEngine,
                canvasEngine = container.canvasVideoCreationEngine,
                highlightPlanner = container.autoFolderHighlightPlanner,
                taskCenterManager = container.taskCenterManager
            )
        )
        AutoCreationScreen(
            viewModel = vm,
            initialTab = args.initialTab,
            onPlayGeneratedVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.Compressor> { entry ->
        val args = entry.toRoute<AppRoute.Compressor>()
        val vm: SmartCompressorViewModel = viewModel(
            factory = SmartCompressorViewModel.Factory(
                studioRepository = container.studioRepository,
                compressorEngine = container.smartCompressorEngine,
                losslessTools = container.losslessVideoToolsEngine,
                batchScheduler = container.stage8BatchScheduler,
                taskCenterManager = container.taskCenterManager,
                thermalGuard = container.thermalAndBatteryGuard
            )
        )
        SmartCompressorScreen(
            viewModel = vm,
            initialVideoUri = args.initialVideoUri,
            onPlayOutputVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onSendToDoctor = { uriStr ->
                navController.navigate(AppRoute.VideoDoctor(initialVideoUri = uriStr))
            },
            onSendToEditor = { uriStr ->
                navController.navigate(AppRoute.EditorStudio(initialVideoUri = uriStr))
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.VideoDoctor> { entry ->
        val args = entry.toRoute<AppRoute.VideoDoctor>()
        val vm: VideoDoctorViewModel = viewModel(
            factory = VideoDoctorViewModel.Factory(
                studioRepository = container.studioRepository,
                doctorEngine = container.videoDoctorAndComplianceEngine,
                diffOcrEngine = container.visualDiffAndOcrEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        VideoDoctorScreen(
            viewModel = vm,
            initialVideoUri = args.initialVideoUri,
            onPlayOutputVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onSendToEditor = { uriStr ->
                navController.navigate(AppRoute.EditorStudio(initialVideoUri = uriStr))
            },
            onSendToCompressor = { uriStr ->
                navController.navigate(AppRoute.Compressor(initialVideoUri = uriStr))
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.ThumbnailStudio> { entry ->
        val args = entry.toRoute<AppRoute.ThumbnailStudio>()
        val vm: ThumbnailGifWallpaperViewModel = viewModel(
            factory = ThumbnailGifWallpaperViewModel.Factory(
                studioRepository = container.studioRepository,
                editorMediaGateway = container.gateways.editorMediaGateway,
                frameColorEngine = container.frameColorEngine,
                diffOcrEngine = container.visualDiffAndOcrEngine,
                gifWebpThumbEngine = container.gifWebpAndThumbnailEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        ThumbnailGifWallpaperScreen(
            viewModel = vm,
            initialVideoUri = args.initialVideoUri,
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.Teleprompter> {
        val vm: TeleprompterViewModel = viewModel(
            factory = TeleprompterViewModel.Factory(
                studioRepository = container.studioRepository,
                captureGateway = container.gateways.createCaptureAndTeleprompterGateway(),
                reactionMultiTakeEngine = container.reactionAndMultiTakeEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        LaunchedEffect(vm) {
            onRegisterVolumeScroll { delta -> vm.onVolumeKeyScroll(delta) }
        }
        TeleprompterCameraScreen(
            viewModel = vm,
            onOpenEditor = { uriStr ->
                navController.navigate(AppRoute.EditorStudio(initialVideoUri = uriStr))
            },
            onPlayVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.CaptureStudio> { entry ->
        val args = entry.toRoute<AppRoute.CaptureStudio>()
        val vm: CaptureStudioViewModel = viewModel(
            factory = CaptureStudioViewModel.Factory(
                studioRepository = container.studioRepository,
                captureGateway = container.gateways.createCaptureAndTeleprompterGateway(),
                selfieSegmentationEngine = container.selfieSegmentationEngine,
                reactionMultiTakeEngine = container.reactionAndMultiTakeEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        CaptureStudioScreen(
            viewModel = vm,
            initialTab = args.initialTab,
            onOpenEditor = { uriStr ->
                navController.navigate(AppRoute.EditorStudio(initialVideoUri = uriStr))
            },
            onPlayVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onOpenTeleprompter = { navController.navigate(AppRoute.Teleprompter) },
            onBack = { navController.popBackStack() }
        )
    }

    composable<AppRoute.Vault> {
        val vm: PrivateVaultViewModel = viewModel(
            factory = PrivateVaultViewModel.Factory(
                studioRepository = container.studioRepository,
                vaultEngine = container.privateVaultEngine,
                aesZipEngine = container.aesZipShareEngine,
                taskCenterManager = container.taskCenterManager
            )
        )
        PrivateVaultScreen(
            viewModel = vm,
            onPlayDecryptedVideo = { uriStr, titleStr ->
                navController.navigate(AppRoute.VideoPlayer(uriStr, titleStr))
            },
            onBack = { navController.popBackStack() }
        )
    }
}
