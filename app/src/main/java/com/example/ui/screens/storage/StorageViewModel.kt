package com.example.ui.screens.storage

import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.StorageStats
import com.example.domain.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StorageUiState(
    val isRefreshing: Boolean = false,
    val stats: StorageStats = StorageStats(),
    val largeFiles: List<VideoItem> = emptyList(),
    val thresholdMb: Int = 100,
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
)

class StorageViewModel(
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<StorageUiState> = combine(
        mediaRepository.indexedVideos,
        studioRepository.settings,
        isRefreshing,
        statusMessage
    ) { videos, settings, refreshing, msg ->
        StorageUiState(
            isRefreshing = refreshing,
            stats = mediaRepository.analyzeStorage(videos, settings.largeFileThresholdMb),
            largeFiles = mediaRepository.getLargeFiles(videos, settings.largeFileThresholdMb),
            thresholdMb = settings.largeFileThresholdMb,
            settings = settings,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StorageUiState()
    )

    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            mediaRepository.refreshVideos(uiState.value.settings.saveFolderUri)
            isRefreshing.value = false
        }
    }

    fun updateThresholdMb(mb: Int) {
        viewModelScope.launch {
            studioRepository.setLargeFileThresholdMb(mb)
        }
    }

    fun requestDeleteLargeFile(
        uriString: String,
        onNeedPlatformConfirmation: (IntentSender) -> Unit
    ) {
        val uri = Uri.parse(uriString)
        val sender = mediaRepository.buildDeleteIntentSender(listOf(uri))
        if (sender != null) {
            onNeedPlatformConfirmation(sender)
        } else {
            viewModelScope.launch {
                val count = mediaRepository.deleteDirectlyLegacy(listOf(uri))
                if (count > 0) {
                    statusMessage.value = "تم حذف الملف الكبير بنجاح."
                    refresh()
                } else {
                    statusMessage.value = "تعذر حذف الملف؛ قد يتطلب صلاحية المجلد."
                }
            }
        }
    }

    fun onDeleteConfirmed() {
        statusMessage.value = "تم تحرير المساحة وحذف الملف بنجاح."
        refresh()
    }

    fun clearMessage() {
        statusMessage.value = null
    }

    suspend fun loadThumbnail(uriString: String) = mediaRepository.loadThumbnail(uriString)

    class Factory(
        private val mediaRepository: MediaRepository,
        private val studioRepository: StudioRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StorageViewModel(mediaRepository, studioRepository) as T
        }
    }
}
