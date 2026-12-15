package com.example.feature.storage

import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface StorageEvent {
    data class LaunchDeleteConfirmation(val intentSender: IntentSender) : StorageEvent
}

class StorageViewModel(
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val _events = Channel<StorageEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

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

    fun requestDeleteLargeFile(uriString: String) {
        val uri = Uri.parse(uriString)
        val sender = mediaRepository.buildDeleteIntentSender(listOf(uri))
        if (sender != null) {
            viewModelScope.launch {
                _events.send(StorageEvent.LaunchDeleteConfirmation(sender))
            }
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
