package com.example.feature.downloader

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Radar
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloaderScreen(
    viewModel: DownloaderViewModel,
    initialUrl: String,
    onOpenWebSniffer: (String) -> Unit,
    onPlayLocalVideo: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.startCurrentDownload()
    }

    val txtPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBatchFromTxtUri(uri)
        }
    }

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            viewModel.applyInitialUrl(initialUrl)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    fun triggerDownloadWithNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startCurrentDownload()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("منظومة التحميل الفائقة") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("downloader_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onOpenWebSniffer(state.urlInput) },
                        modifier = Modifier.testTag("downloader_open_sniffer_action")
                    ) {
                        Icon(Icons.Rounded.Radar, contentDescription = "متصفح اقتناص الوسائط")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val tabs = listOf(
                "التحميل",
                "الطابور (${state.downloads.count { it.status == "DOWNLOADING" || it.status == "QUEUED" }})",
                "القوائم (${state.playlistWatches.size})",
                "الشبكة"
            )
            TabRow(selectedTabIndex = state.selectedTab) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = state.selectedTab == idx,
                        onClick = { viewModel.selectTab(idx) },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("downloader_tab_$idx")
                    )
                }
            }

            when (state.selectedTab) {
                0 -> DownloaderMainTab(
                    state = state,
                    onUrlChange = viewModel::updateUrlInput,
                    onPaste = {
                        val text = clipboard.getText()?.text.orEmpty()
                        viewModel.handlePastedText(text)
                    },
                    onImportTxt = { txtPickerLauncher.launch(arrayOf("text/plain", "text/*")) },
                    onOpenSniffer = { onOpenWebSniffer(state.urlInput) },
                    onInspect = viewModel::inspectCurrentUrl,
                    onPickHistory = viewModel::pickHistoryLink,
                    onClearHistory = viewModel::clearClipboardHistory,
                    onEnqueueBatch = { viewModel.enqueueBatchImportedUrls(true) },
                    onClearBatch = viewModel::clearBatchImported,
                    onSelectMode = viewModel::selectMode,
                    onSelectFormat = viewModel::selectFormat,
                    onSelectAudioFormat = viewModel::selectAudioFormat,
                    onClipRangeChange = viewModel::updateClipRange,
                    onToggleAllSubs = viewModel::toggleAllSubtitles,
                    onToggleSubLang = viewModel::toggleSubtitleLang,
                    onDownloadChapter = viewModel::downloadChapter,
                    onSplitAllChapters = viewModel::splitAllChapters,
                    onDownloadPlaylist = { viewModel.downloadEntirePlaylist(true) },
                    onDownloadSubsBatch = viewModel::downloadSubtitlesBatch,
                    onDownloadNow = { triggerDownloadWithNotifPermission() }
                )
                1 -> QueueAndHistoryTab(
                    downloads = state.downloads,
                    onResume = viewModel::resumeDownload,
                    onCancel = viewModel::cancelDownload,
                    onDelete = viewModel::deleteDownloadRecord,
                    onPlayLocal = onPlayLocalVideo
                )
                2 -> PlaylistWatcherTab(
                    watches = state.playlistWatches,
                    isBusy = state.isInspecting,
                    onAddWatch = viewModel::addPlaylistWatch,
                    onToggleAuto = viewModel::toggleWatchAutoDownload,
                    onCheckNow = viewModel::checkAllPlaylistsNow,
                    onDeleteWatch = viewModel::deletePlaylistWatch
                )
                3 -> DownloaderNetworkSettingsTab(
                    settings = state.settings,
                    onSave = { w, c, s, d, p, u, r, e, t, o, del ->
                        viewModel.updateNetworkAndNamingSettings(w, c, s, d, p, u, r, e, t, o, del)
                    },
                    onSavedFeedback = {
                        viewModel.showFeedback("تم حفظ إعدادات الشبكة والتسمية بنجاح")
                    }
                )
            }
        }
    }

    val dupExisting = state.duplicateExistingItem
    if (dupExisting != null) {
        DuplicateDownloadDialog(
            existing = dupExisting,
            onDismiss = viewModel::dismissDuplicatePrompt,
            onConfirmRedownload = viewModel::confirmDuplicateReDownload
        )
    }
}
