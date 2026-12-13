package com.example

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.downloader.NetworkClientProvider
import com.example.data.local.prefs.UserSettings
import com.example.di.AppContainer
import com.example.domain.model.VideoItem
import com.example.ui.navigation.AppRoute
import com.example.ui.navigation.DeepLinkAndIntentParser
import com.example.ui.screens.audio.AudioStudioScreen
import com.example.ui.screens.audio.AudioStudioViewModel
import com.example.ui.screens.codecs.CodecInspectorScreen
import com.example.ui.screens.codecs.CodecInspectorViewModel
import com.example.ui.screens.dlna.DlnaCasterScreen
import com.example.ui.screens.dlna.DlnaCasterViewModel
import com.example.ui.screens.downloader.DownloaderScreen
import com.example.ui.screens.downloader.DownloaderViewModel
import com.example.ui.screens.duplicates.DuplicateFinderScreen
import com.example.ui.screens.duplicates.DuplicateFinderViewModel
import com.example.ui.screens.editor.EditorStudioScreen
import com.example.ui.screens.editor.EditorViewModel
import com.example.ui.screens.gallery.GalleryScreen
import com.example.ui.screens.gallery.GalleryViewModel
import com.example.ui.screens.player.VideoPlayerScreen
import com.example.ui.screens.player.VideoPlayerViewModel
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.SettingsViewModel
import com.example.ui.screens.sniffer.WebSnifferScreen
import com.example.ui.screens.sniffer.WebSnifferViewModel
import com.example.ui.screens.stage8.AutoCreationScreen
import com.example.ui.screens.stage8.AutoCreationViewModel
import com.example.ui.screens.stage8.SmartCompressorScreen
import com.example.ui.screens.stage8.SmartCompressorViewModel
import com.example.ui.screens.stage9.ThumbnailGifWallpaperScreen
import com.example.ui.screens.stage9.ThumbnailGifWallpaperViewModel
import com.example.ui.screens.stage9.VideoDoctorScreen
import com.example.ui.screens.stage9.VideoDoctorViewModel
import com.example.data.stage11.ThermalAndBatteryGuard
import com.example.service.FloatingToolboxService
import com.example.ui.screens.stage10.CaptureStudioScreen
import com.example.ui.screens.stage10.CaptureStudioViewModel
import com.example.ui.screens.stage10.GlobalScreenRecordFloatingHud
import com.example.ui.screens.stage10.TeleprompterCameraScreen
import com.example.ui.screens.stage10.TeleprompterViewModel
import com.example.ui.screens.stage11.PrivateVaultScreen
import com.example.ui.screens.stage11.PrivateVaultViewModel
import com.example.ui.screens.storage.LargeFilesScreen
import com.example.ui.screens.storage.StorageDashboardScreen
import com.example.ui.screens.storage.StorageViewModel
import com.example.ui.screens.studio.StudioScreen
import com.example.ui.screens.studio.StudioViewModel
import com.example.ui.screens.tasks.TaskCenterScreen
import com.example.ui.screens.tasks.TaskCenterViewModel
import com.example.ui.screens.tools.ToolsHubScreen
import com.example.ui.screens.upcoming.UpcomingStageScreen
import com.example.ui.screens.wifi.WifiShareScreen
import com.example.ui.screens.wifi.WifiShareViewModel
import com.example.ui.theme.VidyohatekTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val pendingShortcutRoute = mutableStateOf<AppRoute?>(null)
    private val isInPipMode = mutableStateOf(false)
    private val isPlayerRouteActive = mutableStateOf(false)
    private val isTeleprompterActive = mutableStateOf(false)
    private var teleprompterVolumeScrollHandler: ((Float) -> Unit)? = null

    private lateinit var appContainer: AppContainer

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_MEDIA_CONTROL) return
            val player = appContainer.sharedExoPlayer
            when (intent.getIntExtra(EXTRA_PIP_CONTROL_TYPE, -1)) {
                CONTROL_REWIND -> {
                    val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                    player.seekTo(target)
                }
                CONTROL_PLAY_PAUSE -> {
                    if (player.isPlaying) player.pause() else player.play()
                    updatePictureInPictureActions()
                }
                CONTROL_NEXT -> {
                    if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                }
            }
        }
    }

    private val pipPlayerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isInPipMode.value) {
                updatePictureInPictureActions()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShortcutIntent(intent)

        appContainer = (application as VidyohatekApp).container
        appContainer.sharedExoPlayer.addListener(pipPlayerListener)

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_MEDIA_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            val settings by appContainer.studioRepository.settings
                .collectAsStateWithLifecycle(initialValue = UserSettings())

            VidyohatekTheme(
                themeMode = settings.themeMode,
                useDynamicColor = settings.useDynamicColors
            ) {
                VidyohatekAppRoot(
                    container = appContainer,
                    shortcutRoute = pendingShortcutRoute.value,
                    isInPictureInPicture = isInPipMode.value,
                    onPlayerRouteChanged = { active -> isPlayerRouteActive.value = active },
                    onTeleprompterRouteChanged = { active -> isTeleprompterActive.value = active },
                    onRegisterVolumeScroll = { handler -> teleprompterVolumeScrollHandler = handler },
                    onEnterPip = { enterPlayerPictureInPicture() },
                    onShortcutConsumed = { pendingShortcutRoute.value = null }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (isTeleprompterActive.value) {
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    teleprompterVolumeScrollHandler?.invoke(160f)
                    return true
                }
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                    teleprompterVolumeScrollHandler?.invoke(-160f)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isPlayerRouteActive.value && appContainer.sharedExoPlayer.isPlaying) {
            enterPlayerPictureInPicture()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode.value = isInPictureInPictureMode
    }

    private fun enterPlayerPictureInPicture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                enterPictureInPictureMode(buildPipParams())
            }
        }
    }

    private fun updatePictureInPictureActions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                setPictureInPictureParams(buildPipParams())
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(): PictureInPictureParams {
        val isPlaying = appContainer.sharedExoPlayer.isPlaying
        val rewindAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_rew),
            "ترجيع 10ث",
            "ترجيع 10 ثوانٍ",
            pipPendingIntent(CONTROL_REWIND)
        )
        val playPauseAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) "إيقاف" else "تشغيل",
            if (isPlaying) "إيقاف مؤقت" else "تشغيل الفيديو",
            pipPendingIntent(CONTROL_PLAY_PAUSE)
        )
        val nextAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "التالي",
            "الفيديو التالي",
            pipPendingIntent(CONTROL_NEXT)
        )

        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(rewindAction, playPauseAction, nextAction))
            .build()
    }

    private fun pipPendingIntent(controlType: Int): PendingIntent {
        val intent = Intent(ACTION_PIP_MEDIA_CONTROL)
            .setPackage(packageName)
            .putExtra(EXTRA_PIP_CONTROL_TYPE, controlType)
        return PendingIntent.getBroadcast(
            this,
            controlType,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        appContainer.sharedExoPlayer.removeListener(pipPlayerListener)
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        pendingShortcutRoute.value = DeepLinkAndIntentParser.parseLaunchIntent(intent)
    }

    companion object {
        const val ACTION_SHORTCUT_GALLERY = "com.aistudio.vidyohatek.ACTION_GALLERY"
        const val ACTION_SHORTCUT_DUPLICATES = "com.aistudio.vidyohatek.ACTION_DUPLICATES"
        const val ACTION_SHORTCUT_STORAGE = "com.aistudio.vidyohatek.ACTION_STORAGE"
        const val ACTION_SHORTCUT_CODECS = "com.aistudio.vidyohatek.ACTION_CODECS"

        private const val ACTION_PIP_MEDIA_CONTROL = "com.aistudio.vidyohatek.PIP_MEDIA_CONTROL"
        private const val EXTRA_PIP_CONTROL_TYPE = "control_type"
        private const val CONTROL_REWIND = 1
        private const val CONTROL_PLAY_PAUSE = 2
        private const val CONTROL_NEXT = 3
    }
}

private data class TopLevelDestination(
    val route: AppRoute,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
private fun VidyohatekAppRoot(
    container: AppContainer,
    shortcutRoute: AppRoute?,
    isInPictureInPicture: Boolean,
    onPlayerRouteChanged: (Boolean) -> Unit,
    onTeleprompterRouteChanged: (Boolean) -> Unit,
    onRegisterVolumeScroll: (((Float) -> Unit)?) -> Unit,
    onEnterPip: () -> Unit,
    onShortcutConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val scope = rememberCoroutineScope()

    val isOnPlayer = currentDestination?.hasRoute<AppRoute.VideoPlayer>() == true
    val isOnTeleprompter = currentDestination?.hasRoute<AppRoute.Teleprompter>() == true
    LaunchedEffect(isOnPlayer) {
        onPlayerRouteChanged(isOnPlayer)
    }
    LaunchedEffect(isOnTeleprompter) {
        onTeleprompterRouteChanged(isOnTeleprompter)
        if (!isOnTeleprompter) onRegisterVolumeScroll(null)
    }

    LaunchedEffect(shortcutRoute) {
        if (shortcutRoute != null) {
            navController.navigate(shortcutRoute) {
                launchSingleTop = true
            }
            onShortcutConsumed()
        }
    }

    val topDestinations = listOf(
        TopLevelDestination(
            route = AppRoute.Studio,
            labelRes = R.string.nav_studio,
            selectedIcon = Icons.Rounded.Home,
            unselectedIcon = Icons.Outlined.Home,
            testTag = "nav_studio"
        ),
        TopLevelDestination(
            route = AppRoute.Gallery,
            labelRes = R.string.nav_gallery,
            selectedIcon = Icons.Rounded.VideoLibrary,
            unselectedIcon = Icons.Outlined.VideoLibrary,
            testTag = "nav_gallery"
        ),
        TopLevelDestination(
            route = AppRoute.ToolsHub,
            labelRes = R.string.nav_tools,
            selectedIcon = Icons.Rounded.Build,
            unselectedIcon = Icons.Outlined.Build,
            testTag = "nav_tools"
        ),
        TopLevelDestination(
            route = AppRoute.Settings,
            labelRes = R.string.nav_settings,
            selectedIcon = Icons.Rounded.Settings,
            unselectedIcon = Icons.Outlined.Settings,
            testTag = "nav_settings"
        )
    )

    val showTopLevelChrome = !isInPictureInPicture && topDestinations.any { dest ->
        currentDestination?.hasRoute(dest.route::class) == true
    }

    fun navigateTopLevel(route: AppRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openVideoInPlayer(video: VideoItem) {
        navController.navigate(AppRoute.VideoPlayer(video.uriString, video.title))
    }

    fun openFirstAvailableVideoInPlayer() {
        scope.launch {
            val videos = container.mediaRepository.indexedVideos.first()
            val first = videos.firstOrNull()
            if (first != null) {
                openVideoInPlayer(first)
            } else {
                snackbarHostState.showSnackbar("لا توجد فيديوهات مفهرسة حالياً — افتح المعرض لاختيار مقطع")
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showTopLevelChrome && !useNavRail) {
                    NavigationBar {
                        topDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelChrome && useNavRail) {
                    NavigationRail {
                        topDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoute.Studio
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
                                onOpenGallery = { navigateTopLevel(AppRoute.Gallery) },
                                onPlayVideo = { video -> openVideoInPlayer(video) },
                                onOpenLatestPlayer = { latest ->
                                    if (latest != null) openVideoInPlayer(latest) else openFirstAvailableVideoInPlayer()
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
                                onOpenEditor = { draftId ->
                                    navController.navigate(AppRoute.EditorStudio(projectId = draftId))
                                },
                                onOpenAudioStudio = {
                                    navController.navigate(AppRoute.AudioStudio())
                                },
                                onOpenAutoCreation = {
                                    navController.navigate(AppRoute.AutoCreationStudio())
                                },
                                onOpenCompressor = {
                                    navController.navigate(AppRoute.Compressor())
                                },
                                onOpenVideoDoctor = {
                                    navController.navigate(AppRoute.VideoDoctor())
                                },
                                onOpenThumbnailStudio = {
                                    navController.navigate(AppRoute.ThumbnailStudio())
                                },
                                onOpenTeleprompter = {
                                    navController.navigate(AppRoute.Teleprompter)
                                },
                                onOpenCaptureStudio = {
                                    navController.navigate(AppRoute.CaptureStudio())
                                },
                                onOpenVault = {
                                    navController.navigate(AppRoute.Vault)
                                },
                                onOpenRoadmapStage = { stage ->
                                    navController.navigate(
                                        AppRoute.UpcomingStage(stage.stageNumber, stage.title, stage.summary)
                                    )
                                }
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
                                onPlayVideo = { video -> openVideoInPlayer(video) },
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
                                onOpenPlayer = { openFirstAvailableVideoInPlayer() },
                                onOpenWifiShare = { navController.navigate(AppRoute.WifiShare) },
                                onOpenDlnaCast = { navController.navigate(AppRoute.DlnaCast()) },
                                onOpenTaskCenter = { navController.navigate(AppRoute.TaskCenter) },
                                onOpenDownloader = { navController.navigate(AppRoute.Downloader()) },
                                onOpenWebSniffer = { navController.navigate(AppRoute.WebSniffer()) },
                                onOpenDuplicates = { navController.navigate(AppRoute.DuplicateFinder) },
                                onOpenStorageDashboard = { navController.navigate(AppRoute.StorageDashboard) },
                                onOpenLargeFiles = { navController.navigate(AppRoute.LargeFiles) },
                                onOpenCodecInspector = { navController.navigate(AppRoute.CodecInspector) },
                                onOpenRoadmapStage = { stage ->
                                    navController.navigate(
                                        AppRoute.UpcomingStage(stage.stageNumber, stage.title, stage.summary)
                                    )
                                }
                            )
                        }

                        composable<AppRoute.Settings> {
                            val vm: SettingsViewModel = viewModel(
                                factory = SettingsViewModel.Factory(
                                    context = applicationContextSafe(container),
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
                                    context = applicationContextSafe(container),
                                    exoPlayer = container.sharedExoPlayer,
                                    mediaRepository = container.mediaRepository,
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
                                onOpenDlnaCast = { uri, title ->
                                    navController.navigate(AppRoute.DlnaCast(uri, title))
                                },
                                onOpenEditor = { uri ->
                                    navController.navigate(AppRoute.EditorStudio(initialVideoUri = uri))
                                },
                                onOpenVideoDoctor = { uri ->
                                    navController.navigate(AppRoute.VideoDoctor(initialVideoUri = uri))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AppRoute.WifiShare> {
                            val vm: WifiShareViewModel = viewModel(
                                factory = WifiShareViewModel.Factory(
                                    context = applicationContextSafe(container),
                                    server = container.localWifiServer,
                                    downloadHistoryDao = container.database.downloadHistoryDao()
                                )
                            )
                            WifiShareScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() }
                            )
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
                            TaskCenterScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AppRoute.DuplicateFinder> {
                            val vm: DuplicateFinderViewModel = viewModel(
                                factory = DuplicateFinderViewModel.Factory(
                                    container.mediaRepository,
                                    container.studioRepository
                                )
                            )
                            DuplicateFinderScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() }
                            )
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
                            LargeFilesScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<AppRoute.CodecInspector> {
                            val vm: CodecInspectorViewModel = viewModel(
                                factory = CodecInspectorViewModel.Factory(container.mediaRepository)
                            )
                            CodecInspectorScreen(
                                viewModel = vm,
                                onBack = { navController.popBackStack() }
                            )
                        }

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
                                    context = applicationContextSafe(container)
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
                                    context = applicationContextSafe(container),
                                    mediaRepository = container.mediaRepository,
                                    studioRepository = container.studioRepository,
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
                                    context = applicationContextSafe(container),
                                    studioRepository = container.studioRepository,
                                    codecEngine = container.audioCodecAndTagEngine,
                                    audiogramGenerator = container.audiogramVideoGenerator,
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
                                    context = applicationContextSafe(container),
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
                                    context = applicationContextSafe(container),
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
                                    context = applicationContextSafe(container),
                                    settingsDataStore = container.settingsDataStore,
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
                                    context = applicationContextSafe(container),
                                    studioRepository = container.studioRepository,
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
                                    context = applicationContextSafe(container),
                                    studioRepository = container.studioRepository,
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
                                onOpenTeleprompter = {
                                    navController.navigate(AppRoute.Teleprompter)
                                },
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

                        composable<AppRoute.UpcomingStage> { entry ->
                            val args = entry.toRoute<AppRoute.UpcomingStage>()
                            UpcomingStageScreen(
                                stageNumber = args.stageNumber,
                                title = args.title,
                                description = args.description,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
        GlobalScreenRecordFloatingHud()
    }
}

@Composable
private fun applicationContextSafe(container: AppContainer): Context {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember(container, ctx) { ctx.applicationContext }
}
