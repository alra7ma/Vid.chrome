package com.example.feature.studio

import androidx.compose.runtime.Immutable
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.MediaPermissionState
import com.example.data.model.SmartAlbum
import com.example.data.model.StorageStats
import com.example.data.model.VideoItem

@Immutable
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
