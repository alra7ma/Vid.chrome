package com.example.feature.wifi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.remote.network.LocalWifiHttpServer
import com.example.data.remote.network.QrCodeGenerator
import com.example.data.repository.SystemServiceGateway
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WifiShareViewModel(
    private val systemServiceGateway: SystemServiceGateway,
    private val server: LocalWifiHttpServer,
    private val downloadHistoryDao: DownloadHistoryDao
) : ViewModel() {

    val uiState: StateFlow<WifiShareUiState> = combine(
        server.state,
        downloadHistoryDao.observeAll()
    ) { portal, downloads ->
        val qr = if (portal.isRunning && portal.serverUrl.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(portal.serverUrl, 480)
        } else {
            null
        }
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
            systemServiceGateway.stopWifiShareService()
            server.stop()
        } else {
            systemServiceGateway.startWifiShareService()
        }
    }

    fun enqueueManualRemoteUrl(url: String, title: String) {
        server.enqueueRemoteDownload(url, title)
    }

    fun deleteDownloadRecord(id: Long) {
        viewModelScope.launch { downloadHistoryDao.deleteById(id) }
    }

    class Factory(
        private val systemServiceGateway: SystemServiceGateway,
        private val server: LocalWifiHttpServer,
        private val downloadHistoryDao: DownloadHistoryDao
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WifiShareViewModel(systemServiceGateway, server, downloadHistoryDao) as T
        }
    }
}
