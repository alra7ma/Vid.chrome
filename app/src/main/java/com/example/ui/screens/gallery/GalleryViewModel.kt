package com.example.ui.screens.gallery

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.DurationFilter
import com.example.domain.model.GalleryFilter
import com.example.domain.model.MediaPermissionState
import com.example.domain.model.OrientationFilter
import com.example.domain.model.ResolutionFilter
import com.example.domain.model.SmartAlbum
import com.example.domain.model.SmartAlbumType
import com.example.domain.model.SortOption
import com.example.domain.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GalleryUiState(
    val isLoading: Boolean = false,
    val permissionState: MediaPermissionState = MediaPermissionState.DENIED,
    val filter: GalleryFilter = GalleryFilter(),
    val smartAlbums: List<SmartAlbum> = emptyList(),
    val filteredVideos: List<VideoItem> = emptyList(),
    val totalVideosCount: Int = 0,
    val availableFormats: List<String> = listOf("الكل"),
    val availableTags: List<String> = emptyList(),
    val selectedVideo: VideoItem? = null,
    val selectedVideoBookmarks: List<VideoBookmarkEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val feedbackMessage: String? = null
)

class GalleryViewModel(
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository
) : ViewModel() {

    private val filterFlow = MutableStateFlow(GalleryFilter())
    private val isLoading = MutableStateFlow(false)
    private val selectedVideoUri = MutableStateFlow<String?>(null)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<GalleryUiState> = combine(
        mediaRepository.indexedVideos,
        mediaRepository.permissionState,
        mediaRepository.allBookmarks,
        studioRepository.settings,
        filterFlow,
        isLoading,
        selectedVideoUri,
        feedbackMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val allVideos = values[0] as List<VideoItem>
        val permState = values[1] as MediaPermissionState
        @Suppress("UNCHECKED_CAST")
        val allBookmarks = values[2] as List<VideoBookmarkEntity>
        val settings = values[3] as UserSettings
        val filter = values[4] as GalleryFilter
        val loading = values[5] as Boolean
        val selectedUri = values[6] as String?
        val msg = values[7] as String?

        val albums = mediaRepository.buildSmartAlbums(allVideos, settings.largeFileThresholdMb)
        val filtered = mediaRepository.applyGalleryFilter(
            allVideos,
            filter,
            settings.largeFileThresholdMb
        )
        val formats = listOf("الكل") + allVideos.map { it.formatLabel }.distinct().sorted()
        val tags = allVideos.flatMap { it.tags }.distinct().sorted()
        val selected = allVideos.firstOrNull { it.uriString == selectedUri }
        val bookmarks = if (selectedUri != null) {
            allBookmarks.filter { it.videoUri == selectedUri }
        } else emptyList()

        GalleryUiState(
            isLoading = loading,
            permissionState = permState,
            filter = filter,
            smartAlbums = albums,
            filteredVideos = filtered,
            totalVideosCount = allVideos.size,
            availableFormats = formats,
            availableTags = tags,
            selectedVideo = selected,
            selectedVideoBookmarks = bookmarks,
            settings = settings,
            feedbackMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState()
    )

    init {
        refreshVideos()
    }

    fun requiredPermissions(): Array<String> = mediaRepository.requiredPermissions()

    fun refreshVideos() {
        if (isLoading.value) return
        viewModelScope.launch {
            isLoading.value = true
            val scanned = mediaRepository.refreshVideos(uiState.value.settings.saveFolderUri)
            isLoading.value = false
            // Enrich top items lazily so 60fps & bitrate smart albums populate without blocking UI
            scanned.take(40).forEach { video ->
                if (video.fps <= 0f) {
                    mediaRepository.enrichVideoMetadata(video)
                }
            }
        }
    }

    fun onPickedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            mediaRepository.addPickedVideos(uris, uiState.value.settings.saveFolderUri)
            feedbackMessage.value = "تمت إضافة ${uris.size} فيديو إلى المعرض"
        }
    }

    fun onSafFolderSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val label = mediaRepository.persistSafFolder(uri)
            studioRepository.setSaveFolder(uri.toString(), label)
            mediaRepository.refreshVideos(uri.toString())
            feedbackMessage.value = "تم ربط المجلد: $label"
        }
    }

    fun updateQuery(query: String) = filterFlow.update { it.copy(query = query) }
    fun selectAlbum(album: SmartAlbumType) = filterFlow.update { it.copy(selectedAlbum = album) }
    fun selectFormat(format: String) = filterFlow.update { it.copy(formatFilter = format) }
    fun selectResolution(res: ResolutionFilter) = filterFlow.update { it.copy(resolutionFilter = res) }
    fun selectOrientation(ori: OrientationFilter) = filterFlow.update { it.copy(orientationFilter = ori) }
    fun selectDuration(dur: DurationFilter) = filterFlow.update { it.copy(durationFilter = dur) }
    fun toggle60FpsOnly() = filterFlow.update { it.copy(only60Fps = !it.only60Fps) }
    fun selectMinSizeMb(mb: Int) = filterFlow.update { it.copy(minSizeMb = mb) }
    fun selectTag(tag: String) = filterFlow.update { it.copy(selectedTag = if (it.selectedTag == tag) "" else tag) }
    fun selectSort(sort: SortOption) = filterFlow.update { it.copy(sortOption = sort) }

    fun resetFilters() {
        filterFlow.value = GalleryFilter()
    }

    fun openVideoDetail(video: VideoItem) {
        selectedVideoUri.value = video.uriString
        viewModelScope.launch {
            mediaRepository.enrichVideoMetadata(video)
        }
    }

    fun closeVideoDetail() {
        selectedVideoUri.value = null
    }

    fun toggleFavorite(video: VideoItem) {
        viewModelScope.launch {
            mediaRepository.toggleFavorite(video.uriString)
        }
    }

    fun addTagToSelected(tag: String) {
        val uri = selectedVideoUri.value ?: return
        viewModelScope.launch {
            mediaRepository.addCustomTag(uri, tag)
            feedbackMessage.value = "تمت إضافة الوسم: $tag"
        }
    }

    fun removeTagFromSelected(tag: String) {
        val uri = selectedVideoUri.value ?: return
        viewModelScope.launch {
            mediaRepository.removeCustomTag(uri, tag)
        }
    }

    fun addBookmarkToSelected(label: String) {
        val video = uiState.value.selectedVideo ?: return
        viewModelScope.launch {
            mediaRepository.addBookmark(video.uriString, video.title, 0L, label)
            feedbackMessage.value = "تم حفظ الإشارة المرجعية"
        }
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }

    suspend fun loadThumbnail(uriString: String) = mediaRepository.loadThumbnail(uriString)

    class Factory(
        private val mediaRepository: MediaRepository,
        private val studioRepository: StudioRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GalleryViewModel(mediaRepository, studioRepository) as T
        }
    }
}
