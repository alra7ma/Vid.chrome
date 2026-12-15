package com.example.feature.duplicates

import androidx.compose.runtime.Immutable
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DuplicateGroup

@Immutable
data class DuplicateFinderUiState(
    val isScanning: Boolean = false,
    val progressProcessed: Int = 0,
    val progressTotal: Int = 0,
    val currentTitle: String = "",
    val hasScannedOnce: Boolean = false,
    val groups: List<DuplicateGroup> = emptyList(),
    val totalSavingsBytes: Long = 0L,
    val availableVideosCount: Int = 0,
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
)
