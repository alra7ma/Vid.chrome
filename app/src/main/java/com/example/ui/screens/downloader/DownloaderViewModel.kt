package com.example.ui.screens.downloader

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.downloader.AudioTargetFormat
import com.example.data.downloader.DownloadMode
import com.example.data.downloader.DownloadRequestSpec
import com.example.data.downloader.InspectedMedia
import com.example.data.downloader.NetworkClientProvider
import com.example.data.downloader.VideoChapterItem
import com.example.data.downloader.YoutubeDlEngine
import com.example.data.local.db.ClipboardLinkDao
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PlaylistWatchDao
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.StudioRepository
import com.example.worker.DownloadWorkScheduler
import com.example.worker.EnqueueDownloadOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class DownloaderUiState(
    val urlInput: String = "",
    val selectedTab: Int = 0, // 0 = التحميل, 1 = الطابور والسجل, 2 = متابعة القوائم, 3 = الشبكة والتسمية
    val isInspecting: Boolean = false,
    val inspectedMedia: InspectedMedia? = null,
    val selectedMode: DownloadMode = DownloadMode.EDITOR_READY,
    val selectedFormatId: String = "",
    val selectedAudioFormat: AudioTargetFormat = AudioTargetFormat.M4A,
    val clipStartInput: String = "",
    val clipEndInput: String = "",
    val downloadAllSubtitles: Boolean = false,
    val selectedSubtitleLangs: Set<String> = emptySet(),
    val batchImportedUrls: List<String> = emptyList(),
    val downloads: List<DownloadHistoryEntity> = emptyList(),
    val clipboardLinks: List<ClipboardLinkEntity> = emptyList(),
    val playlistWatches: List<PlaylistWatchEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val duplicateExistingItem: DownloadHistoryEntity? = null,
    val duplicatePendingSpec: DownloadRequestSpec? = null,
    val statusMessage: String? = null
)

private data class DownloaderFormState(
    val urlInput: String = "",
    val selectedTab: Int = 0,
    val isInspecting: Boolean = false,
    val inspectedMedia: InspectedMedia? = null,
    val selectedMode: DownloadMode = DownloadMode.EDITOR_READY,
    val selectedFormatId: String = "",
    val selectedAudioFormat: AudioTargetFormat = AudioTargetFormat.M4A,
    val clipStartInput: String = "",
    val clipEndInput: String = "",
    val downloadAllSubtitles: Boolean = false,
    val selectedSubtitleLangs: Set<String> = emptySet(),
    val batchImportedUrls: List<String> = emptyList(),
    val duplicateExistingItem: DownloadHistoryEntity? = null,
    val duplicatePendingSpec: DownloadRequestSpec? = null,
    val statusMessage: String? = null
)

class DownloaderViewModel(
    private val youtubeDlEngine: YoutubeDlEngine,
    private val downloadWorkScheduler: DownloadWorkScheduler,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val clipboardLinkDao: ClipboardLinkDao,
    private val playlistWatchDao: PlaylistWatchDao,
    private val studioRepository: StudioRepository
) : ViewModel() {

    private val formState = MutableStateFlow(DownloaderFormState())

    val uiState: StateFlow<DownloaderUiState> = combine(
        formState,
        downloadHistoryDao.observeAll(),
        clipboardLinkDao.observeRecent(),
        playlistWatchDao.observeAll(),
        studioRepository.settings
    ) { form, downloads, clips, watches, settings ->
        DownloaderUiState(
            urlInput = form.urlInput,
            selectedTab = form.selectedTab,
            isInspecting = form.isInspecting,
            inspectedMedia = form.inspectedMedia,
            selectedMode = form.selectedMode,
            selectedFormatId = form.selectedFormatId,
            selectedAudioFormat = form.selectedAudioFormat,
            clipStartInput = form.clipStartInput,
            clipEndInput = form.clipEndInput,
            downloadAllSubtitles = form.downloadAllSubtitles,
            selectedSubtitleLangs = form.selectedSubtitleLangs,
            batchImportedUrls = form.batchImportedUrls,
            downloads = downloads,
            clipboardLinks = clips,
            playlistWatches = watches,
            settings = settings,
            duplicateExistingItem = form.duplicateExistingItem,
            duplicatePendingSpec = form.duplicatePendingSpec,
            statusMessage = form.statusMessage
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DownloaderUiState())

    fun applyInitialUrl(url: String) {
        val cleaned = url.trim()
        if (cleaned.isBlank()) return
        formState.update { it.copy(urlInput = cleaned, selectedTab = 0) }
        viewModelScope.launch {
            runCatching {
                clipboardLinkDao.upsert(
                    ClipboardLinkEntity(url = cleaned, sourceType = "SHARE_SHEET")
                )
            }
            inspectCurrentUrl()
        }
    }

    fun selectTab(tabIndex: Int) {
        formState.update { it.copy(selectedTab = tabIndex) }
    }

    fun updateUrlInput(value: String) {
        formState.update { it.copy(urlInput = value) }
    }

    fun handlePastedText(clipboardText: String) {
        val links = NetworkClientProvider.extractLinksFromText(clipboardText)
        val firstUrl = links.firstOrNull() ?: clipboardText.trim()
        if (firstUrl.isBlank()) {
            formState.update { it.copy(statusMessage = "الحافظة فارغة") }
            return
        }
        formState.update { it.copy(urlInput = firstUrl) }
        viewModelScope.launch {
            links.take(10).forEach { link ->
                runCatching {
                    clipboardLinkDao.upsert(
                        ClipboardLinkEntity(url = link, sourceType = "CLIPBOARD")
                    )
                }
            }
        }
    }

    fun pickHistoryLink(link: ClipboardLinkEntity) {
        formState.update { it.copy(urlInput = link.url, selectedTab = 0) }
        inspectCurrentUrl()
    }

    fun clearClipboardHistory() {
        viewModelScope.launch { clipboardLinkDao.clearAll() }
    }

    fun inspectCurrentUrl() {
        val raw = formState.value.urlInput.trim()
        if (raw.isBlank()) {
            formState.update { it.copy(statusMessage = "أدخل رابط الفيديو أو القائمة أولاً") }
            return
        }
        formState.update { it.copy(isInspecting = true, inspectedMedia = null) }
        viewModelScope.launch {
            val currentSettings = uiState.value.settings
            runCatching {
                clipboardLinkDao.upsert(ClipboardLinkEntity(url = raw, sourceType = "CLIPBOARD"))
            }
            val result = youtubeDlEngine.inspectUrl(raw, currentSettings)
            result.onSuccess { media ->
                val defaultMode = when {
                    media.isLiveStream -> DownloadMode.LIVE_RECORD
                    currentSettings.dlEditorReadyMode -> DownloadMode.EDITOR_READY
                    else -> DownloadMode.BEST_VIDEO
                }
                val defaultFormat = media.qualities.firstOrNull { it.isEditorReady }?.formatId
                    ?: media.qualities.firstOrNull()?.formatId.orEmpty()

                formState.update {
                    it.copy(
                        isInspecting = false,
                        inspectedMedia = media,
                        selectedMode = defaultMode,
                        selectedFormatId = defaultFormat,
                        selectedSubtitleLangs = emptySet(),
                        downloadAllSubtitles = false
                    )
                }
            }.onFailure { err ->
                formState.update {
                    it.copy(
                        isInspecting = false,
                        statusMessage = err.localizedMessage ?: "تعذر فحص الرابط"
                    )
                }
            }
        }
    }

    fun selectMode(mode: DownloadMode) {
        formState.update { it.copy(selectedMode = mode) }
    }

    fun selectFormat(formatId: String) {
        formState.update { it.copy(selectedFormatId = formatId) }
    }

    fun selectAudioFormat(audioTargetFormat: AudioTargetFormat) {
        formState.update { it.copy(selectedAudioFormat = audioTargetFormat) }
    }

    fun updateClipRange(startSecStr: String, endSecStr: String) {
        formState.update { it.copy(clipStartInput = startSecStr, clipEndInput = endSecStr) }
    }

    fun toggleAllSubtitles(enabled: Boolean) {
        formState.update { it.copy(downloadAllSubtitles = enabled) }
    }

    fun toggleSubtitleLang(langCode: String) {
        formState.update { state ->
            val next = if (langCode in state.selectedSubtitleLangs) {
                state.selectedSubtitleLangs - langCode
            } else {
                state.selectedSubtitleLangs + langCode
            }
            state.copy(selectedSubtitleLangs = next)
        }
    }

    fun startCurrentDownload(allowDuplicate: Boolean = false) {
        val state = uiState.value
        val rawUrl = state.urlInput.trim()
        if (rawUrl.isBlank()) {
            formState.update { it.copy(statusMessage = "أدخل رابطاً صالحاً أولاً") }
            return
        }
        val media = state.inspectedMedia
        val startSec = state.clipStartInput.trim().toIntOrNull()
        val endSec = state.clipEndInput.trim().toIntOrNull()

        val spec = DownloadRequestSpec(
            sourceUrl = rawUrl,
            resolvedUrl = media?.resolvedUrl.orEmpty(),
            title = media?.title.orEmpty(),
            uploader = media?.uploader.orEmpty(),
            platform = media?.platform.orEmpty(),
            thumbnailUrl = media?.thumbnailUrl.orEmpty(),
            durationMs = media?.durationMs ?: 0L,
            mode = state.selectedMode,
            selectedFormatId = state.selectedFormatId,
            audioFormat = state.selectedAudioFormat,
            clipStartSec = startSec,
            clipEndSec = endSec,
            splitByChapters = false,
            downloadAllSubtitles = state.downloadAllSubtitles,
            selectedSubtitleLangs = state.selectedSubtitleLangs.toList(),
            allowDuplicate = allowDuplicate
        )

        enqueueWithDuplicateCheck(spec)
    }

    fun downloadChapter(chapter: VideoChapterItem) {
        val media = formState.value.inspectedMedia ?: return
        val spec = DownloadRequestSpec(
            sourceUrl = media.originalUrl,
            resolvedUrl = media.resolvedUrl,
            title = "${media.title} - ${chapter.title}",
            uploader = media.uploader,
            platform = media.platform,
            thumbnailUrl = media.thumbnailUrl,
            durationMs = ((chapter.endSec - chapter.startSec) * 1000.0).toLong(),
            mode = formState.value.selectedMode,
            selectedFormatId = formState.value.selectedFormatId,
            audioFormat = formState.value.selectedAudioFormat,
            clipStartSec = chapter.startSec.toInt(),
            clipEndSec = chapter.endSec.toInt(),
            allowDuplicate = true
        )
        enqueueWithDuplicateCheck(spec)
    }

    fun splitAllChapters() {
        val media = formState.value.inspectedMedia ?: return
        val spec = DownloadRequestSpec(
            sourceUrl = media.originalUrl,
            resolvedUrl = media.resolvedUrl,
            title = "${media.title} (تقسيم الفصول)",
            uploader = media.uploader,
            platform = media.platform,
            thumbnailUrl = media.thumbnailUrl,
            durationMs = media.durationMs,
            mode = formState.value.selectedMode,
            selectedFormatId = formState.value.selectedFormatId,
            splitByChapters = true,
            allowDuplicate = true
        )
        enqueueWithDuplicateCheck(spec)
    }

    fun downloadEntirePlaylist(autoNumbering: Boolean) {
        val entries = formState.value.inspectedMedia?.playlistEntries.orEmpty()
        if (entries.isEmpty()) return
        val mode = formState.value.selectedMode
        viewModelScope.launch {
            var count = 0
            entries.forEach { entry ->
                val out = downloadWorkScheduler.enqueueDownload(
                    DownloadRequestSpec(
                        sourceUrl = entry.url,
                        title = entry.title,
                        mode = mode,
                        seriesIndex = if (autoNumbering) entry.index else null
                    )
                )
                if (out is EnqueueDownloadOutcome.Enqueued) count++
            }
            formState.update {
                it.copy(
                    selectedTab = 1,
                    statusMessage = "تمت إضافة $count فيديو من القائمة بالترقيم التلقائي"
                )
            }
        }
    }

    fun downloadSubtitlesBatch() {
        val state = uiState.value
        val media = state.inspectedMedia ?: return
        val spec = DownloadRequestSpec(
            sourceUrl = media.originalUrl,
            resolvedUrl = media.resolvedUrl,
            title = "${media.title}_Subtitles",
            platform = media.platform,
            mode = DownloadMode.SUBTITLES_ONLY,
            downloadAllSubtitles = state.downloadAllSubtitles || state.selectedSubtitleLangs.isEmpty(),
            selectedSubtitleLangs = state.selectedSubtitleLangs.toList(),
            allowDuplicate = true
        )
        enqueueWithDuplicateCheck(spec)
    }

    fun importBatchFromTxtUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val urls = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    NetworkClientProvider.extractLinksFromText(text)
                }.getOrDefault(emptyList())
            }
            if (urls.isEmpty()) {
                formState.update { it.copy(statusMessage = "لم يُعثر على روابط صالحة داخل الملف النصي") }
                return@launch
            }
            urls.take(40).forEach { url ->
                runCatching {
                    clipboardLinkDao.upsert(ClipboardLinkEntity(url = url, sourceType = "BATCH_TXT"))
                }
            }
            formState.update {
                it.copy(
                    batchImportedUrls = urls,
                    statusMessage = "تم استيراد ${urls.size} رابطاً من ملف .txt"
                )
            }
        }
    }

    fun enqueueBatchImportedUrls(autoNumbering: Boolean = true) {
        val urls = formState.value.batchImportedUrls
        if (urls.isEmpty()) return
        val mode = formState.value.selectedMode
        viewModelScope.launch {
            var queued = 0
            urls.forEachIndexed { idx, url ->
                val out = downloadWorkScheduler.enqueueDownload(
                    DownloadRequestSpec(
                        sourceUrl = url,
                        mode = mode,
                        seriesIndex = if (autoNumbering) idx + 1 else null
                    )
                )
                if (out is EnqueueDownloadOutcome.Enqueued) queued++
            }
            formState.update {
                it.copy(
                    batchImportedUrls = emptyList(),
                    selectedTab = 1,
                    statusMessage = "تمت جدولة $queued رابطاً من الدفعة للتحميل في الخلفية"
                )
            }
        }
    }

    fun clearBatchImported() {
        formState.update { it.copy(batchImportedUrls = emptyList()) }
    }

    fun confirmDuplicateReDownload() {
        val pending = formState.value.duplicatePendingSpec ?: return
        formState.update { it.copy(duplicateExistingItem = null, duplicatePendingSpec = null) }
        enqueueWithDuplicateCheck(pending.copy(allowDuplicate = true))
    }

    fun dismissDuplicatePrompt() {
        formState.update { it.copy(duplicateExistingItem = null, duplicatePendingSpec = null) }
    }

    private fun enqueueWithDuplicateCheck(spec: DownloadRequestSpec) {
        viewModelScope.launch {
            when (val outcome = downloadWorkScheduler.enqueueDownload(spec)) {
                is EnqueueDownloadOutcome.Enqueued -> {
                    formState.update {
                        it.copy(
                            selectedTab = 1,
                            statusMessage = "بدأت جدولة التنزيل في الخلفية"
                        )
                    }
                }
                is EnqueueDownloadOutcome.DuplicateDetected -> {
                    formState.update {
                        it.copy(
                            duplicateExistingItem = outcome.existing,
                            duplicatePendingSpec = spec
                        )
                    }
                }
                is EnqueueDownloadOutcome.Failed -> {
                    formState.update { it.copy(statusMessage = outcome.message) }
                }
            }
        }
    }

    fun resumeDownload(item: DownloadHistoryEntity) {
        viewModelScope.launch {
            downloadWorkScheduler.resumeOrRetryDownload(item)
            formState.update { it.copy(statusMessage = "جاري استئناف التنزيل من نقطة التوقف...") }
        }
    }

    fun cancelDownload(item: DownloadHistoryEntity) {
        viewModelScope.launch {
            downloadWorkScheduler.cancelDownload(item)
            formState.update { it.copy(statusMessage = "تم إيقاف التنزيل") }
        }
    }

    fun deleteDownloadRecord(id: Long) {
        viewModelScope.launch { downloadHistoryDao.deleteById(id) }
    }

    // Playlist & Channel Watcher
    fun addPlaylistWatch(urlInput: String) {
        val cleaned = urlInput.trim()
        if (cleaned.isBlank()) return
        formState.update { it.copy(isInspecting = true) }
        viewModelScope.launch {
            val inspected = youtubeDlEngine.inspectPlaylistEntriesOnly(cleaned, uiState.value.settings)
            inspected.onSuccess { (title, entries) ->
                val idsJson = JSONArray(entries.map { it.id }).toString()
                playlistWatchDao.insert(
                    PlaylistWatchEntity(
                        title = title,
                        playlistUrl = cleaned,
                        itemCount = entries.size,
                        autoDownloadNew = true,
                        wifiOnly = true,
                        knownEntryIdsJson = idsJson,
                        lastStatus = "مفهرسة (${entries.size} فيديو) • مراقبة على Wi-Fi"
                    )
                )
                downloadWorkScheduler.schedulePlaylistMonitor(intervalHours = 6L, wifiOnly = true)
                formState.update {
                    it.copy(
                        isInspecting = false,
                        statusMessage = "تمت إضافة \"$title\" لقائمة المتابعة التلقائية"
                    )
                }
            }.onFailure { err ->
                // Still save watch entry so user can retry on network recovery
                playlistWatchDao.insert(
                    PlaylistWatchEntity(
                        title = NetworkClientProvider.detectPlatformName(cleaned),
                        playlistUrl = cleaned,
                        itemCount = 0,
                        autoDownloadNew = true,
                        wifiOnly = true,
                        lastStatus = "بانتظار فحص الشبكة"
                    )
                )
                downloadWorkScheduler.schedulePlaylistMonitor(intervalHours = 6L, wifiOnly = true)
                formState.update {
                    it.copy(
                        isInspecting = false,
                        statusMessage = "تم الحفظ للمتابعة (${err.localizedMessage ?: "سيُفحص عند الاتصال"})"
                    )
                }
            }
        }
    }

    fun toggleWatchAutoDownload(id: Long, enabled: Boolean) {
        viewModelScope.launch { playlistWatchDao.setAutoDownload(id, enabled) }
    }

    fun checkAllPlaylistsNow() {
        downloadWorkScheduler.triggerImmediatePlaylistCheck()
        formState.update { it.copy(statusMessage = "بدأ فحص جميع القوائم والقنوات المتابَعة...") }
    }

    fun deletePlaylistWatch(id: Long) {
        viewModelScope.launch { playlistWatchDao.deleteById(id) }
    }

    // Network, Proxy, DoH & Naming Template Settings
    fun updateNetworkAndNamingSettings(
        wifiOnly: Boolean? = null,
        maxConcurrent: Int? = null,
        speedLimitKbps: Int? = null,
        useDoh: Boolean? = null,
        proxyUrl: String? = null,
        customUserAgent: String? = null,
        customReferer: String? = null,
        editorReadyMode: Boolean? = null,
        namingTemplate: String? = null,
        organizeBySourceFolder: Boolean? = null,
        scheduleDelayMinutes: Int? = null
    ) {
        viewModelScope.launch {
            studioRepository.updateDownloaderNetworkSettings(
                wifiOnly = wifiOnly,
                maxConcurrent = maxConcurrent,
                speedLimitKbps = speedLimitKbps,
                useDoh = useDoh,
                proxyUrl = proxyUrl,
                customUserAgent = customUserAgent,
                customReferer = customReferer,
                editorReadyMode = editorReadyMode,
                namingTemplate = namingTemplate,
                organizeBySourceFolder = organizeBySourceFolder,
                scheduleDelayMinutes = scheduleDelayMinutes
            )
        }
    }

    fun showFeedback(message: String) {
        formState.update { it.copy(statusMessage = message) }
    }

    fun clearStatusMessage() {
        formState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val youtubeDlEngine: YoutubeDlEngine,
        private val downloadWorkScheduler: DownloadWorkScheduler,
        private val downloadHistoryDao: DownloadHistoryDao,
        private val clipboardLinkDao: ClipboardLinkDao,
        private val playlistWatchDao: PlaylistWatchDao,
        private val studioRepository: StudioRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloaderViewModel(
                youtubeDlEngine,
                downloadWorkScheduler,
                downloadHistoryDao,
                clipboardLinkDao,
                playlistWatchDao,
                studioRepository
            ) as T
        }
    }
}
