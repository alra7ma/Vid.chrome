package com.example.feature.wifi

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.model.WifiPortalState

@Immutable
data class WifiShareUiState(
    val portalState: WifiPortalState = WifiPortalState(),
    val qrBitmap: Bitmap? = null,
    val downloadQueue: List<DownloadHistoryEntity> = emptyList()
)
