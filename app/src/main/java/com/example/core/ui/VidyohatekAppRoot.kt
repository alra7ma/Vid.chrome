package com.example.core.ui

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.model.VideoItem
import com.example.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class TopLevelDestination(
    val route: AppRoute,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun VidyohatekAppRoot(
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
    LaunchedEffect(isOnPlayer) { onPlayerRouteChanged(isOnPlayer) }
    LaunchedEffect(isOnTeleprompter) {
        onTeleprompterRouteChanged(isOnTeleprompter)
        if (!isOnTeleprompter) onRegisterVolumeScroll(null)
    }

    LaunchedEffect(shortcutRoute) {
        if (shortcutRoute != null) {
            navController.navigate(shortcutRoute) { launchSingleTop = true }
            onShortcutConsumed()
        }
    }

    val topDestinations = remember {
        listOf(
            TopLevelDestination(AppRoute.Studio, R.string.nav_studio, Icons.Rounded.Home, Icons.Outlined.Home, "nav_studio"),
            TopLevelDestination(AppRoute.Gallery, R.string.nav_gallery, Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_gallery"),
            TopLevelDestination(AppRoute.ToolsHub, R.string.nav_tools, Icons.Rounded.Build, Icons.Outlined.Build, "nav_tools"),
            TopLevelDestination(AppRoute.Settings, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val showTopLevelChrome = !isInPictureInPicture && topDestinations.any { dest ->
        currentDestination?.hasRoute(dest.route::class) == true
    }

    fun navigateTopLevel(route: AppRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openVideoInPlayer(video: VideoItem) {
        navController.navigate(AppRoute.VideoPlayer(video.uriString, video.title))
    }

    fun openFirstAvailableVideoInPlayer() {
        scope.launch {
            val first = container.mediaRepository.indexedVideos.first().firstOrNull()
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
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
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
                    NavHost(navController = navController, startDestination = AppRoute.Studio) {
                        addPrimaryNavDestinations(
                            navController = navController,
                            container = container,
                            snackbarHostState = snackbarHostState,
                            isInPictureInPicture = isInPictureInPicture,
                            onEnterPip = onEnterPip,
                            onNavigateTopLevel = ::navigateTopLevel,
                            onOpenVideoInPlayer = ::openVideoInPlayer,
                            onOpenFirstAvailableVideoInPlayer = ::openFirstAvailableVideoInPlayer
                        )
                        addToolNavDestinations(
                            navController = navController,
                            container = container,
                            onRegisterVolumeScroll = onRegisterVolumeScroll
                        )
                    }
                }
            }
        }
        GlobalScreenRecordFloatingHud()
    }
}
