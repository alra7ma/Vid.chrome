package com.example.feature.storage

import androidx.compose.runtime.Immutable
import com.example.data.local.prefs.UserSettings
import com.example.data.model.StorageStats
import com.example.data.model.VideoItem

@Immutable
data class StorageUiState(
    val isRefreshing: Boolean = false,
    val stats: StorageStats = StorageStats(),
    val largeFiles: List<VideoItem> = emptyList(),
    val thresholdMb: Int = 100,
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
)
