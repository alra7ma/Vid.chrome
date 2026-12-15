package com.example.feature.downloader

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.db.ClipboardLinkDao
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PlaylistWatchDao
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.VideoChapterItem
import com.example.data.remote.downloader.NetworkClientProvider
import com.example.data.remote.downloader.YoutubeDlEngine
import com.example.data.repository.DownloaderGateway
import com.example.data.repository.StudioRepository
import com.example.worker.DownloadWorkScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DownloaderViewModel(
    private val youtubeDlEngine: YoutubeDlEngine,
    private val downloadWorkScheduler: DownloadWorkScheduler,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val clipboardLinkDao: ClipboardLinkDao,
    private val playlistWatchDao: PlaylistWatchDao,
    private val studioRepository: StudioRepository,
    private val downloaderGateway: DownloaderGateway,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val formState = MutableStateFlow(DownloaderFormMapper.restore(savedStateHandle))
    private val playlistBatchDelegate = DownloaderPlaylistAndBatchDelegate(
        youtubeDlEngine, downloadWorkScheduler, clipboardLinkDao, playlistWatchDao, downloaderGateway, formState
    )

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
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        formState.value.let { form ->
            DownloaderUiState(
                urlInput = form.urlInput,
                selectedTab = form.selectedTab,
                selectedMode = form.selectedMode,
                selectedAudioFormat = form.selectedAudioFormat,
                clipStartInput = form.clipStartInput,
                clipEndInput = form.clipEndInput
            )
        }
    )

    fun applyInitialUrl(url: String) {
        val cleaned = url.trim()
        if (cleaned.isBlank()) return
        updateFormAndSave { copy(urlInput = cleaned, selectedTab = 0) }
        viewModelScope.launch {
            runCatching { clipboardLinkDao.upsert(ClipboardLinkEntity(url = cleaned, sourceType = "SHARE_SHEET")) }
            inspectCurrentUrl()
        }
    }

    fun selectTab(tabIndex: Int) = updateFormAndSave { copy(selectedTab = tabIndex) }
    fun updateUrlInput(value: String) = updateFormAndSave { copy(urlInput = value) }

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
                runCatching { clipboardLinkDao.upsert(ClipboardLinkEntity(url = link, sourceType = "CLIPBOARD")) }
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
        if (!downloaderGateway.isNetworkAvailable()) {
            formState.update { it.copy(statusMessage = "لا يوجد اتصال بالإنترنت — تحقق من الشبكة وأعد المحاولة") }
            return
        }
        formState.update { it.copy(isInspecting = true, inspectedMedia = null) }
        viewModelScope.launch {
            val currentSettings = uiState.value.settings
            runCatching { clipboardLinkDao.upsert(ClipboardLinkEntity(url = raw, sourceType = "CLIPBOARD")) }
            youtubeDlEngine.inspectUrl(raw, currentSettings).onSuccess { media ->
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
                formState.update { it.copy(isInspecting = false, statusMessage = err.localizedMessage ?: "تعذر فحص الرابط") }
            }
        }
    }

    fun selectMode(mode: DownloadMode) = updateFormAndSave { copy(selectedMode = mode) }
    fun selectFormat(formatId: String) = formState.update { it.copy(selectedFormatId = formatId) }
    fun selectAudioFormat(audioTargetFormat: AudioTargetFormat) = updateFormAndSave { copy(selectedAudioFormat = audioTargetFormat) }
    fun updateClipRange(startSecStr: String, endSecStr: String) = updateFormAndSave {
        copy(clipStartInput = startSecStr, clipEndInput = endSecStr)
    }

    fun toggleAllSubtitles(enabled: Boolean) = formState.update { it.copy(downloadAllSubtitles = enabled) }

    fun toggleSubtitleLang(langCode: String) {
        formState.update { state ->
            val next = if (langCode in state.selectedSubtitleLangs) state.selectedSubtitleLangs - langCode
            else state.selectedSubtitleLangs + langCode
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
        viewModelScope.launch {
            playlistBatchDelegate.enqueueWithDuplicateCheck(DownloaderFormMapper.buildCurrentSpec(state, rawUrl, allowDuplicate))
        }
    }

    fun downloadChapter(chapter: VideoChapterItem) {
        val spec = DownloaderFormMapper.buildChapterSpec(formState.value, chapter) ?: return
        viewModelScope.launch { playlistBatchDelegate.enqueueWithDuplicateCheck(spec) }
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
        viewModelScope.launch { playlistBatchDelegate.enqueueWithDuplicateCheck(spec) }
    }

    fun downloadEntirePlaylist(autoNumbering: Boolean) =
        viewModelScope.launch { playlistBatchDelegate.downloadEntirePlaylist(autoNumbering) }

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
        viewModelScope.launch { playlistBatchDelegate.enqueueWithDuplicateCheck(spec) }
    }

    fun importBatchFromTxtUri(uri: Uri) =
        viewModelScope.launch { playlistBatchDelegate.importBatchFromTxtUri(uri) }

    fun enqueueBatchImportedUrls(autoNumbering: Boolean = true) =
        viewModelScope.launch { playlistBatchDelegate.enqueueBatchImportedUrls(autoNumbering) }

    fun clearBatchImported() = formState.update { it.copy(batchImportedUrls = emptyList()) }

    fun confirmDuplicateReDownload() {
        val pending = formState.value.duplicatePendingSpec ?: return
        formState.update { it.copy(duplicateExistingItem = null, duplicatePendingSpec = null) }
        viewModelScope.launch { playlistBatchDelegate.enqueueWithDuplicateCheck(pending.copy(allowDuplicate = true)) }
    }

    fun dismissDuplicatePrompt() = formState.update { it.copy(duplicateExistingItem = null, duplicatePendingSpec = null) }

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

    fun addPlaylistWatch(urlInput: String) =
        viewModelScope.launch { playlistBatchDelegate.addPlaylistWatch(urlInput, uiState.value.settings) }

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
                wifiOnly, maxConcurrent, speedLimitKbps, useDoh, proxyUrl,
                customUserAgent, customReferer, editorReadyMode, namingTemplate,
                organizeBySourceFolder, scheduleDelayMinutes
            )
        }
    }

    fun showFeedback(message: String) = formState.update { it.copy(statusMessage = message) }
    fun clearStatusMessage() = formState.update { it.copy(statusMessage = null) }

    private inline fun updateFormAndSave(transform: DownloaderFormState.() -> DownloaderFormState) {
        val next = formState.value.transform()
        formState.value = next
        DownloaderFormMapper.persist(savedStateHandle, next)
    }

    class Factory(
        private val youtubeDlEngine: YoutubeDlEngine,
        private val downloadWorkScheduler: DownloadWorkScheduler,
        private val downloadHistoryDao: DownloadHistoryDao,
        private val clipboardLinkDao: ClipboardLinkDao,
        private val playlistWatchDao: PlaylistWatchDao,
        private val studioRepository: StudioRepository,
        private val downloaderGateway: DownloaderGateway
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloaderViewModel(
                youtubeDlEngine, downloadWorkScheduler, downloadHistoryDao, clipboardLinkDao,
                playlistWatchDao, studioRepository, downloaderGateway, SavedStateHandle()
            ) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return DownloaderViewModel(
                youtubeDlEngine, downloadWorkScheduler, downloadHistoryDao, clipboardLinkDao,
                playlistWatchDao, studioRepository, downloaderGateway, extras.createSavedStateHandle()
            ) as T
        }
    }
}
