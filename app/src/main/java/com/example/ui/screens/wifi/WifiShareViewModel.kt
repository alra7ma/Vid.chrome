package com.example.ui.screens.wifi

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.network.LocalWifiHttpServer
import com.example.data.network.QrCodeGenerator
import com.example.data.network.WifiPortalState
import com.example.service.WifiShareService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WifiShareUiState(
    val portalState: WifiPortalState = WifiPortalState(),
    val qrBitmap: Bitmap? = null,
    val downloadQueue: List<DownloadHistoryEntity> = emptyList()
)

class WifiShareViewModel(
    private val context: Context,
    private val server: LocalWifiHttpServer,
    private val downloadHistoryDao: DownloadHistoryDao
) : ViewModel() {

    val uiState: StateFlow<WifiShareUiState> = combine(
        server.state,
        downloadHistoryDao.observeAll()
    ) { portal, downloads ->
        val qr = if (portal.isRunning && portal.serverUrl.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(portal.serverUrl, 480)
        } else null
        WifiShareUiState(
            portalState = portal,
            qrBitmap = qr,
            downloadQueue = downloads
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WifiShareUiState()
    )

    fun toggleServer() {
        if (uiState.value.portalState.isRunning) {
            context.stopService(Intent(context, WifiShareService::class.java))
            server.stop()
        } else {
            val intent = Intent(context, WifiShareService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun enqueueManualRemoteUrl(url: String, title: String) {
        server.enqueueRemoteDownload(url, title)
    }

    fun deleteDownloadRecord(id: Long) {
        viewModelScope.launch { downloadHistoryDao.deleteById(id) }
    }

    class Factory(
        private val context: Context,
        private val server: LocalWifiHttpServer,
        private val downloadHistoryDao: DownloadHistoryDao
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WifiShareViewModel(context, server, downloadHistoryDao) as T
        }
    }
}
