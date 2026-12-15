package com.example.feature.capturestudio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureStudioScreen(
    viewModel: CaptureStudioViewModel,
    initialTab: Int = 0,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit,
    onOpenTeleprompter: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val screenSession by viewModel.screenSessionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        viewModel.startScreenRecordingFromProjection(res.resultCode, res.data)
    }

    val audioNotifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val tabs = listOf("مسجل الشاشة", "ردة الفعل", "الكلاكيت 1kHz", "عزل الخلفية")

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("capture_studio_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("استوديو التصوير والتسجيل (المرحلة 10)") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("capture_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) }
                    )
                }
            }

            when (selectedTab) {
                0 -> ScreenRecorderTab(
                    state = state,
                    session = screenSession,
                    viewModel = viewModel,
                    onLaunchMediaProjection = {
                        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            perms += Manifest.permission.POST_NOTIFICATIONS
                        }
                        val needsPrompt = perms.any {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (needsPrompt) {
                            audioNotifPermLauncher.launch(perms.toTypedArray())
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo,
                    onOpenTeleprompter = onOpenTeleprompter
                )
                1 -> ReactionRecorderTab(
                    state = state,
                    viewModel = viewModel,
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo
                )
                2 -> ClapperboardSlateTab(
                    state = state,
                    viewModel = viewModel
                )
                else -> SelfieSegmentationTab(
                    state = state,
                    viewModel = viewModel,
                    onOpenEditor = onOpenEditor,
                    onPlayVideo = onPlayVideo
                )
            }
        }
    }
}
