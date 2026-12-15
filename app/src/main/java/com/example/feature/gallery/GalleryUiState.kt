package com.example.feature.gallery

import androidx.compose.runtime.Immutable
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.GalleryFilter
import com.example.data.model.MediaPermissionState
import com.example.data.model.SmartAlbum
import com.example.data.model.VideoItem

@Immutable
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
