package com.example.ui.screens.downloader

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.downloader.AudioTargetFormat
import com.example.data.downloader.DownloadMode
import com.example.data.downloader.InspectedMedia
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoMetricStyle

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
            viewModel.importBatchFromTxtUri(context, uri)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloaderMainTab(
    state: DownloaderUiState,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onImportTxt: () -> Unit,
    onOpenSniffer: () -> Unit,
    onInspect: () -> Unit,
    onPickHistory: (com.example.data.local.db.ClipboardLinkEntity) -> Unit,
    onClearHistory: () -> Unit,
    onEnqueueBatch: () -> Unit,
    onClearBatch: () -> Unit,
    onSelectMode: (DownloadMode) -> Unit,
    onSelectFormat: (String) -> Unit,
    onSelectAudioFormat: (AudioTargetFormat) -> Unit,
    onClipRangeChange: (String, String) -> Unit,
    onToggleAllSubs: (Boolean) -> Unit,
    onToggleSubLang: (String) -> Unit,
    onDownloadChapter: (com.example.data.downloader.VideoChapterItem) -> Unit,
    onSplitAllChapters: () -> Unit,
    onDownloadPlaylist: () -> Unit,
    onDownloadSubsBatch: () -> Unit,
    onDownloadNow: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloader_main_list")
    ) {
        // 1. URL Input + Quick Actions (Paste, Sniffer, Batch TXT)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = onUrlChange,
                        label = { Text("الصق رابط فيديو، قائمة، أو بث مباشر RTSP/HLS") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = onPaste, modifier = Modifier.testTag("downloader_paste_button")) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "لصق من الحافظة")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("downloader_url_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onInspect,
                            enabled = !state.isInspecting && state.urlInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_inspect_button")
                        ) {
                            if (state.isInspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isInspecting) "جاري الفحص..." else "فحص وجلب الجودات")
                        }

                        FilledTonalButton(
                            onClick = onDownloadNow,
                            enabled = state.urlInput.isNotBlank(),
                            modifier = Modifier.testTag("downloader_quick_download_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تحميل")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenSniffer,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_open_sniffer_btn")
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("متصفح الاقتناص")
                        }
                        OutlinedButton(
                            onClick = onImportTxt,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("downloader_import_txt_btn")
                        ) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("استيراد .txt")
                        }
                    }
                }
            }
        }

        // 2. Batch TXT Import Preview
        if (state.batchImportedUrls.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "تم استيراد ${state.batchImportedUrls.size} رابطاً دفعة واحدة",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onEnqueueBatch, modifier = Modifier.weight(1f)) {
                                Text("تحميل الكل بترقيم تلقائي")
                            }
                            OutlinedButton(onClick = onClearBatch) {
                                Text("مسح")
                            }
                        }
                    }
                }
            }
        }

        // 3. Copied Links History
        if (state.clipboardLinks.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "سجل الروابط المنسوخة والمستقبلة",
                    actionLabel = "مسح",
                    onActionClick = onClearHistory
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.clipboardLinks.take(12), key = { it.id }) { clip ->
                        AssistChip(
                            onClick = { onPickHistory(clip) },
                            leadingIcon = {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                LtrContent {
                                    Text(
                                        text = clip.titleHint.ifBlank { clip.url }.take(28),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // 4. Mode Selector (Always visible for both direct & inspected links)
        item {
            SectionHeader(
                title = "وضع التنزيل الذكي",
                subtitle = if (state.settings.dlEditorReadyMode) "مُفعّل افتراضياً: جاهز للمونتاج H.264 + AAC MP4" else "الجودة القصوى"
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DownloadMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.selectedMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.shortAr) },
                        modifier = Modifier.testTag("dl_mode_${mode.name}")
                    )
                }
            }
            if (state.selectedMode == DownloadMode.AUDIO_ONLY) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioTargetFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = state.selectedAudioFormat == fmt,
                            onClick = { onSelectAudioFormat(fmt) },
                            leadingIcon = { Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { LtrContent { Text(fmt.ext.uppercase()) } }
                        )
                    }
                }
            }
        }

        // 5. Inspected Metadata + Qualities + Description Links + Clip Range + Chapters + Subtitles + Playlist
        state.inspectedMedia?.let { media ->
            item {
                InspectedMediaCard(
                    media = media,
                    selectedFormatId = state.selectedFormatId,
                    onSelectFormat = onSelectFormat,
                    clipStart = state.clipStartInput,
                    clipEnd = state.clipEndInput,
                    onClipRangeChange = onClipRangeChange,
                    downloadAllSubtitles = state.downloadAllSubtitles,
                    selectedSubtitleLangs = state.selectedSubtitleLangs,
                    onToggleAllSubs = onToggleAllSubs,
                    onToggleSubLang = onToggleSubLang,
                    onClickDescriptionLink = onUrlChange,
                    onDownloadChapter = onDownloadChapter,
                    onSplitAllChapters = onSplitAllChapters,
                    onDownloadPlaylist = onDownloadPlaylist,
                    onDownloadSubsBatch = onDownloadSubsBatch,
                    onStartDownload = onDownloadNow
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectedMediaCard(
    media: InspectedMedia,
    selectedFormatId: String,
    onSelectFormat: (String) -> Unit,
    clipStart: String,
    clipEnd: String,
    onClipRangeChange: (String, String) -> Unit,
    downloadAllSubtitles: Boolean,
    selectedSubtitleLangs: Set<String>,
    onToggleAllSubs: (Boolean) -> Unit,
    onToggleSubLang: (String) -> Unit,
    onClickDescriptionLink: (String) -> Unit,
    onDownloadChapter: (com.example.data.downloader.VideoChapterItem) -> Unit,
    onSplitAllChapters: () -> Unit,
    onDownloadPlaylist: () -> Unit,
    onDownloadSubsBatch: () -> Unit,
    onStartDownload: () -> Unit
) {
    var showFullDesc by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (media.thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = media.thumbnailUrl,
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = media.title, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        LtrContent {
                            Text(
                                text = media.platform,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (media.durationMs > 0L) {
                        LtrContent {
                            Text(
                                text = FormatUtils.formatDuration(media.durationMs),
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (media.uploader.isNotBlank()) {
                        Text(
                            text = media.uploader,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Qualities picker
            if (media.qualities.isNotEmpty()) {
                Text("الجودات والصيغ المتاحة:", style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    media.qualities.forEach { q ->
                        val selected = selectedFormatId == q.formatId
                        Surface(
                            onClick = { onSelectFormat(q.formatId) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = if (q.isEditorReady) Icons.Rounded.AutoAwesome else Icons.Rounded.VideoFile,
                                        contentDescription = null,
                                        tint = if (q.isEditorReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    LtrContent {
                                        Text(
                                            text = q.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                                if (q.fileSizeBytes > 0L) {
                                    LtrContent {
                                        Text(
                                            text = FormatUtils.formatBytes(q.fileSizeBytes),
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Clip Range (start-end sec)
            Text("تحميل مقطع زمني محدد (اختياري بالثواني):", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = clipStart,
                    onValueChange = { onClipRangeChange(it.filter(Char::isDigit), clipEnd) },
                    label = { Text("البداية (ث)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = clipEnd,
                    onValueChange = { onClipRangeChange(clipStart, it.filter(Char::isDigit)) },
                    label = { Text("النهاية (ث)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onStartDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("downloader_start_inspected_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("بدء التنزيل بالإعدادات المختارة")
            }

            // Description + Description Link Extractor
            if (media.description.isNotBlank() || media.extractedLinks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الوصف والروابط المستخرجة", style = MaterialTheme.typography.titleSmall)
                        if (media.description.isNotBlank()) {
                            AssistChip(
                                onClick = { showFullDesc = !showFullDesc },
                                label = { Text(if (showFullDesc) "إخفاء الوصف" else "عرض الوصف") }
                            )
                        }
                    }
                    if (showFullDesc) {
                        Text(
                            text = media.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (media.extractedLinks.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            media.extractedLinks.take(8).forEach { link ->
                                AssistChip(
                                    onClick = { onClickDescriptionLink(link) },
                                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    label = {
                                        LtrContent {
                                            Text(link.removePrefix("https://").removePrefix("http://").take(26))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Chapters Extraction + Split
            if (media.chapters.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("فصول الفيديو (${media.chapters.size})", style = MaterialTheme.typography.titleSmall)
                        FilledTonalButton(onClick = onSplitAllChapters) {
                            Text("تقسيم كل الفصول")
                        }
                    }
                    media.chapters.take(12).forEach { ch ->
                        Surface(
                            onClick = { onDownloadChapter(ch) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${ch.index}. ${ch.title}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LtrContent {
                                    Text(
                                        text = "${ch.startSec.toInt()}s - ${ch.endSec.toInt()}s",
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Subtitles batch download + VTT->SRT
            if (media.subtitles.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الترجمات المتاحة (${media.subtitles.size})", style = MaterialTheme.typography.titleSmall)
                        OutlinedButton(onClick = onDownloadSubsBatch) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تنزيل كـ SRT")
                        }
                    }
                    FilterChip(
                        selected = downloadAllSubtitles,
                        onClick = { onToggleAllSubs(!downloadAllSubtitles) },
                        label = { Text("تحديد جميع لغات الترجمة دفعة واحدة") }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        media.subtitles.take(15).forEach { sub ->
                            FilterChip(
                                selected = downloadAllSubtitles || (sub.langCode in selectedSubtitleLangs),
                                onClick = { onToggleSubLang(sub.langCode) },
                                label = { LtrContent { Text(sub.langCode) } }
                            )
                        }
                    }
                }
            }

            // Playlist Entries + Auto Numbering
            if (media.playlistEntries.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "عناصر قائمة التشغيل (${media.playlistEntries.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Button(onClick = onDownloadPlaylist, modifier = Modifier.fillMaxWidth()) {
                        Text("تنزيل القائمة كاملة بالترقيم الذكي (01 - Title)")
                    }
                }
            }
        }
    }
}
