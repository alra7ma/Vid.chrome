package com.example.ui.screens.sniffer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.downloader.AdBlockFilter
import com.example.data.downloader.DownloadMode
import com.example.data.downloader.DownloadRequestSpec
import com.example.data.downloader.SniffedMediaCandidate
import com.example.data.local.db.ClipboardLinkDao
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.prefs.UserSettings
import com.example.worker.DownloadWorkScheduler
import com.example.worker.EnqueueDownloadOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WebSnifferUiState(
    val currentUrl: String = "https://vimeo.com/watch",
    val pageTitle: String = "متصفح اقتناص الوسائط",
    val isLoading: Boolean = false,
    val loadProgress: Int = 0,
    val adBlockEnabled: Boolean = true,
    val blockedAdsCount: Int = 0,
    val blockedPopupsCount: Int = 0,
    val candidates: List<SniffedMediaCandidate> = emptyList(),
    val statusMessage: String? = null
)

class WebSnifferViewModel(
    private val downloadWorkScheduler: DownloadWorkScheduler,
    private val clipboardLinkDao: ClipboardLinkDao,
    settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(WebSnifferUiState())
    val uiState: StateFlow<WebSnifferUiState> = _uiState.asStateFlow()

    val settings: StateFlow<UserSettings> = settingsDataStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    fun setInitialUrl(url: String) {
        if (url.isBlank()) return
        val normalized = normalizeUrlInput(url)
        _uiState.update { it.copy(currentUrl = normalized) }
    }

    fun updateNavigationProgress(url: String?, title: String?, isLoading: Boolean, progress: Int) {
        _uiState.update { state ->
            state.copy(
                currentUrl = url?.takeIf { it.isNotBlank() } ?: state.currentUrl,
                pageTitle = title?.takeIf { it.isNotBlank() } ?: state.pageTitle,
                isLoading = isLoading,
                loadProgress = progress
            )
        }
    }

    fun toggleAdBlock() {
        _uiState.update { it.copy(adBlockEnabled = !it.adBlockEnabled) }
    }

    fun recordBlockedAd() {
        _uiState.update { it.copy(blockedAdsCount = it.blockedAdsCount + 1) }
    }

    fun recordBlockedPopup() {
        _uiState.update { it.copy(blockedPopupsCount = it.blockedPopupsCount + 1) }
    }

    fun onInterceptedUrl(
        requestUrl: String,
        mimeHint: String,
        pageTitle: String,
        referer: String,
        cookies: String
    ) {
        val label = AdBlockFilter.detectMediaCandidateLabel(requestUrl, mimeHint) ?: return
        addCandidate(
            SniffedMediaCandidate(
                url = requestUrl,
                mimeOrExt = label,
                pageTitle = pageTitle.ifBlank { "وسائط مقتنصة" },
                referer = referer,
                cookies = cookies
            )
        )
    }

    fun onDomSniffResult(urls: List<String>, pageTitle: String, referer: String, cookies: String) {
        urls.forEach { raw ->
            val label = AdBlockFilter.detectMediaCandidateLabel(raw, "") ?: "STREAM"
            addCandidate(
                SniffedMediaCandidate(
                    url = raw,
                    mimeOrExt = label,
                    pageTitle = pageTitle.ifBlank { "فيديو صفحة ويب" },
                    referer = referer,
                    cookies = cookies
                )
            )
        }
    }

    private fun addCandidate(candidate: SniffedMediaCandidate) {
        _uiState.update { state ->
            if (state.candidates.any { it.url == candidate.url }) state
            else state.copy(candidates = listOf(candidate) + state.candidates.take(40))
        }
    }

    fun clearCandidates() {
        _uiState.update { it.copy(candidates = emptyList()) }
    }

    fun queueCandidateDownload(candidate: SniffedMediaCandidate, asLiveRecord: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                clipboardLinkDao.upsert(
                    ClipboardLinkEntity(
                        url = candidate.url,
                        titleHint = "${candidate.mimeOrExt}: ${candidate.pageTitle}",
                        sourceType = "SNIFFER"
                    )
                )
            }
            val mode = when {
                asLiveRecord -> DownloadMode.LIVE_RECORD
                candidate.mimeOrExt in listOf("M4A", "MP3", "OPUS", "AAC") -> DownloadMode.AUDIO_ONLY
                settings.value.dlEditorReadyMode -> DownloadMode.EDITOR_READY
                else -> DownloadMode.BEST_VIDEO
            }
            val outcome = downloadWorkScheduler.enqueueDownload(
                DownloadRequestSpec(
                    sourceUrl = candidate.url,
                    resolvedUrl = candidate.url,
                    title = candidate.pageTitle,
                    mode = mode,
                    cookieHeader = candidate.cookies,
                    customReferer = candidate.referer
                )
            )
            val msg = when (outcome) {
                is EnqueueDownloadOutcome.Enqueued -> "تمت إضافة (${candidate.mimeOrExt}) إلى طابور التنزيل مع ملفات الارتباط"
                is EnqueueDownloadOutcome.DuplicateDetected -> "هذا الرابط موجود مسبقاً في سجل التنزيلات"
                is EnqueueDownloadOutcome.Failed -> outcome.message
            }
            _uiState.update { it.copy(statusMessage = msg) }
        }
    }

    fun saveCandidateToHistory(candidate: SniffedMediaCandidate) {
        viewModelScope.launch {
            clipboardLinkDao.upsert(
                ClipboardLinkEntity(
                    url = candidate.url,
                    titleHint = candidate.pageTitle,
                    sourceType = "SNIFFER"
                )
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun normalizeUrlInput(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                return trimmed
            }
            return if (trimmed.contains('.') && !trimmed.contains(' ')) {
                "https://$trimmed"
            } else {
                "https://duckduckgo.com/?q=${java.net.URLEncoder.encode(trimmed, "UTF-8")}"
            }
        }
    }

    class Factory(
        private val downloadWorkScheduler: DownloadWorkScheduler,
        private val clipboardLinkDao: ClipboardLinkDao,
        private val settingsDataStore: SettingsDataStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WebSnifferViewModel(downloadWorkScheduler, clipboardLinkDao, settingsDataStore) as T
        }
    }
}
