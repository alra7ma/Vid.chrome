package com.example.ui.screens.gallery

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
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
    private val studioRepository: StudioRepository,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val filterFlow = MutableStateFlow(restoreFilterFromSavedState(savedStateHandle))
    private val isLoading = MutableStateFlow(false)
    private val selectedVideoUri = MutableStateFlow<String?>(savedStateHandle[KEY_SELECTED_URI])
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
        initialValue = GalleryUiState(filter = filterFlow.value)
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

    fun updateQuery(query: String) = updateSavedFilter { copy(query = query) }
    fun selectAlbum(album: SmartAlbumType) = updateSavedFilter { copy(selectedAlbum = album) }
    fun selectFormat(format: String) = updateSavedFilter { copy(formatFilter = format) }
    fun selectResolution(res: ResolutionFilter) = updateSavedFilter { copy(resolutionFilter = res) }
    fun selectOrientation(ori: OrientationFilter) = updateSavedFilter { copy(orientationFilter = ori) }
    fun selectDuration(dur: DurationFilter) = updateSavedFilter { copy(durationFilter = dur) }
    fun toggle60FpsOnly() = updateSavedFilter { copy(only60Fps = !only60Fps) }
    fun selectMinSizeMb(mb: Int) = updateSavedFilter { copy(minSizeMb = mb) }
    fun selectTag(tag: String) = updateSavedFilter { copy(selectedTag = if (selectedTag == tag) "" else tag) }
    fun selectSort(sort: SortOption) = updateSavedFilter { copy(sortOption = sort) }

    fun resetFilters() {
        updateSavedFilter { GalleryFilter() }
    }

    private inline fun updateSavedFilter(transform: GalleryFilter.() -> GalleryFilter) {
        val next = filterFlow.value.transform()
        filterFlow.value = next
        persistFilterToSavedState(next)
    }

    private fun persistFilterToSavedState(filter: GalleryFilter) {
        savedStateHandle[KEY_QUERY] = filter.query
        savedStateHandle[KEY_ALBUM] = filter.selectedAlbum.name
        savedStateHandle[KEY_FORMAT] = filter.formatFilter
        savedStateHandle[KEY_RES] = filter.resolutionFilter.name
        savedStateHandle[KEY_ORI] = filter.orientationFilter.name
        savedStateHandle[KEY_DUR] = filter.durationFilter.name
        savedStateHandle[KEY_60FPS] = filter.only60Fps
        savedStateHandle[KEY_MIN_MB] = filter.minSizeMb
        savedStateHandle[KEY_TAG] = filter.selectedTag
        savedStateHandle[KEY_SORT] = filter.sortOption.name
    }

    fun openVideoDetail(video: VideoItem) {
        selectedVideoUri.value = video.uriString
        savedStateHandle[KEY_SELECTED_URI] = video.uriString
        viewModelScope.launch {
            mediaRepository.enrichVideoMetadata(video)
        }
    }

    fun closeVideoDetail() {
        selectedVideoUri.value = null
        savedStateHandle[KEY_SELECTED_URI] = null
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
            return GalleryViewModel(mediaRepository, studioRepository, SavedStateHandle()) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return GalleryViewModel(mediaRepository, studioRepository, extras.createSavedStateHandle()) as T
        }
    }

    companion object {
        private const val KEY_QUERY = "gallery_query"
        private const val KEY_ALBUM = "gallery_album"
        private const val KEY_FORMAT = "gallery_format"
        private const val KEY_RES = "gallery_res"
        private const val KEY_ORI = "gallery_ori"
        private const val KEY_DUR = "gallery_dur"
        private const val KEY_60FPS = "gallery_60fps"
        private const val KEY_MIN_MB = "gallery_min_mb"
        private const val KEY_TAG = "gallery_tag"
        private const val KEY_SORT = "gallery_sort"
        private const val KEY_SELECTED_URI = "gallery_selected_uri"

        private fun restoreFilterFromSavedState(handle: SavedStateHandle): GalleryFilter {
            val album = handle.get<String>(KEY_ALBUM)?.let { name ->
                SmartAlbumType.entries.firstOrNull { it.name == name }
            } ?: SmartAlbumType.ALL
            val res = handle.get<String>(KEY_RES)?.let { name ->
                ResolutionFilter.entries.firstOrNull { it.name == name }
            } ?: ResolutionFilter.ALL
            val ori = handle.get<String>(KEY_ORI)?.let { name ->
                OrientationFilter.entries.firstOrNull { it.name == name }
            } ?: OrientationFilter.ALL
            val dur = handle.get<String>(KEY_DUR)?.let { name ->
                DurationFilter.entries.firstOrNull { it.name == name }
            } ?: DurationFilter.ALL
            val sort = handle.get<String>(KEY_SORT)?.let { name ->
                SortOption.entries.firstOrNull { it.name == name }
            } ?: SortOption.DATE_DESC
            return GalleryFilter(
                query = handle[KEY_QUERY] ?: "",
                selectedAlbum = album,
                formatFilter = handle[KEY_FORMAT] ?: "الكل",
                resolutionFilter = res,
                orientationFilter = ori,
                durationFilter = dur,
                only60Fps = handle[KEY_60FPS] ?: false,
                minSizeMb = handle[KEY_MIN_MB] ?: 0,
                selectedTag = handle[KEY_TAG] ?: "",
                sortOption = sort
            )
        }
    }
}
