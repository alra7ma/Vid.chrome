package com.example.feature.sniffer

import androidx.compose.runtime.Immutable
import com.example.data.model.SniffedMediaCandidate

@Immutable
data class WebSnifferUiState(
    val currentUrl: String = "https://vimeo.com/watch",
    val pageTitle: String = "متصفح اقتناص الوسائط",
    val isLoading: Boolean = false,
    val loadProgress: Int = 0,
    val adBlockEnabled: Boolean = true,
    val blockedAdsCount: Int = 0,
    val blockedPopupsCount: Int = 0,
    val candidates: List<SniffedMediaCandidate> = emptyList(),
    val statusMessage: String? = null
)
