package com.example.feature.dlna

import androidx.compose.runtime.Immutable
import com.example.data.model.DlnaDevice
import com.example.data.model.VideoItem

@Immutable
data class DlnaCasterUiState(
    val isScanning: Boolean = false,
    val isCasting: Boolean = false,
    val devices: List<DlnaDevice> = emptyList(),
    val selectedDevice: DlnaDevice? = null,
    val videos: List<VideoItem> = emptyList(),
    val selectedVideoUri: String = "",
    val selectedVideoTitle: String = "",
    val statusMessage: String? = null
)
