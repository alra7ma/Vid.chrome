package com.example.ui.screens.studio

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.MediaPermissionState
import com.example.domain.model.SmartAlbum
import com.example.domain.model.StorageStats
import com.example.domain.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StudioUiState(
    val isRefreshing: Boolean = false,
    val permissionState: MediaPermissionState = MediaPermissionState.DENIED,
    val videosCount: Int = 0,
    val totalVideosSizeBytes: Long = 0L,
    val storageStats: StorageStats = StorageStats(),
    val smartAlbums: List<SmartAlbum> = emptyList(),
    val recentVideos: List<VideoItem> = emptyList(),
    val projects: List<ProjectDraftEntity> = emptyList(),
    val recentLogs: List<TaskLogEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
)

class StudioViewModel(
    private val studioRepository: StudioRepository,
    private val mediaRepository: MediaRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val isRefreshing = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<StudioUiState> = combine(
        mediaRepository.indexedVideos,
        mediaRepository.permissionState,
        studioRepository.settings,
        studioRepository.projects,
        studioRepository.recentTaskLogs,
        isRefreshing,
        statusMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val videos = values[0] as List<VideoItem>
        val permState = values[1] as MediaPermissionState
        val settings = values[2] as UserSettings
        @Suppress("UNCHECKED_CAST")
        val projects = values[3] as List<ProjectDraftEntity>
        @Suppress("UNCHECKED_CAST")
        val logs = values[4] as List<TaskLogEntity>
        val refreshing = values[5] as Boolean
        val message = values[6] as String?

        StudioUiState(
            isRefreshing = refreshing,
            permissionState = permState,
            videosCount = videos.size,
            totalVideosSizeBytes = videos.sumOf { it.sizeBytes },
            storageStats = mediaRepository.analyzeStorage(videos, settings.largeFileThresholdMb),
            smartAlbums = mediaRepository.buildSmartAlbums(videos, settings.largeFileThresholdMb),
            recentVideos = videos.take(6),
            projects = projects.take(4),
            recentLogs = logs.take(5),
            settings = settings,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StudioUiState()
    )

    init {
        refreshLibrary()
    }

    fun requiredPermissions(): Array<String> = mediaRepository.requiredPermissions()

    fun refreshLibrary() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            runCatching {
                val safUri = uiState.value.settings.saveFolderUri
                mediaRepository.refreshVideos(safUri)
            }.onFailure {
                statusMessage.value = "تعذر تحديث مكتبة الفيديو: ${it.localizedMessage ?: "خطأ غير متوقع"}"
            }
            isRefreshing.value = false
        }
    }

    fun onPickedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            mediaRepository.addPickedVideos(uris, uiState.value.settings.saveFolderUri)
            statusMessage.value = "تمت إضافة ${uris.size} مقطع إلى المعرض الذكي"
        }
    }

    fun onSafFolderSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val label = mediaRepository.persistSafFolder(uri)
            studioRepository.setSaveFolder(uri.toString(), label)
            mediaRepository.refreshVideos(uri.toString())
            statusMessage.value = "تم اعتماد مجلد الحفظ: $label"
        }
    }

    fun createQuickDraft(title: String, aspectRatio: String) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        viewModelScope.launch {
            val sampleUri = uiState.value.recentVideos.firstOrNull()?.uriString ?: ""
            studioRepository.createProjectDraft(cleanTitle, sampleUri, aspectRatio)
            statusMessage.value = "تم حفظ مسودة المشروع: $cleanTitle"
        }
    }

    fun deleteDraft(id: Long) {
        viewModelScope.launch {
            studioRepository.deleteProjectDraft(id)
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    suspend fun loadThumbnail(uriString: String) = mediaRepository.loadThumbnail(uriString)

    class Factory(
        private val studioRepository: StudioRepository,
        private val mediaRepository: MediaRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioViewModel(studioRepository, mediaRepository, SavedStateHandle()) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return StudioViewModel(studioRepository, mediaRepository, extras.createSavedStateHandle()) as T
        }
    }
}
