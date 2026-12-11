package com.example.ui.screens.dlna

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.network.DlnaDevice
import com.example.data.network.DlnaMediaCaster
import com.example.data.repository.MediaRepository
import com.example.domain.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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

class DlnaCasterViewModel(
    private val dlnaMediaCaster: DlnaMediaCaster,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DlnaCasterUiState())
    val uiState: StateFlow<DlnaCasterUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            mediaRepository.indexedVideos.collect { list ->
                _uiState.update { cur ->
                    val chosenUri = cur.selectedVideoUri.ifBlank { list.firstOrNull()?.uriString.orEmpty() }
                    val chosenTitle = cur.selectedVideoTitle.ifBlank {
                        list.firstOrNull { it.uriString == chosenUri }?.title.orEmpty()
                    }
                    cur.copy(
                        videos = list,
                        selectedVideoUri = chosenUri,
                        selectedVideoTitle = chosenTitle
                    )
                }
            }
        }
        scanForDevices()
    }

    fun setInitialVideo(uri: String, title: String) {
        if (uri.isNotBlank()) {
            _uiState.update { it.copy(selectedVideoUri = uri, selectedVideoTitle = title) }
        }
    }

    fun selectVideo(video: VideoItem) {
        _uiState.update { it.copy(selectedVideoUri = video.uriString, selectedVideoTitle = video.title) }
    }

    fun selectDevice(device: DlnaDevice) {
        _uiState.update { it.copy(selectedDevice = device) }
    }

    fun scanForDevices() {
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val found = dlnaMediaCaster.discoverDevices()
            _uiState.update { cur ->
                cur.copy(
                    isScanning = false,
                    devices = found,
                    selectedDevice = cur.selectedDevice ?: found.firstOrNull(),
                    statusMessage = if (found.isEmpty()) {
                        "لم يتم العثور على تلفاز DLNA على الشبكة الحالية"
                    } else {
                        "تم اكتشاف ${found.size} شاشة عرض"
                    }
                )
            }
        }
    }

    fun addManualDescriptorUrl(url: String) {
        val cleaned = url.trim()
        if (!cleaned.startsWith("http", ignoreCase = true)) {
            _uiState.update { it.copy(statusMessage = "أدخل رابط XML صحيح يبدأ بـ http://") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val device = dlnaMediaCaster.fetchDeviceDescriptor(cleaned)
            _uiState.update { cur ->
                if (device != null) {
                    val updated = (cur.devices.filterNot { it.avTransportControlUrl == device.avTransportControlUrl }) + device
                    cur.copy(
                        isScanning = false,
                        devices = updated,
                        selectedDevice = device,
                        statusMessage = "تمت إضافة الشاشة: ${device.friendlyName}"
                    )
                } else {
                    cur.copy(
                        isScanning = false,
                        statusMessage = "تعذر قراءة بيانات جهاز DLNA من هذا الرابط"
                    )
                }
            }
        }
    }

    fun castSelectedVideo() {
        val s = _uiState.value
        val device = s.selectedDevice ?: run {
            _uiState.update { it.copy(statusMessage = "اختر شاشة تلفاز أولاً") }
            return
        }
        if (s.selectedVideoUri.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر مقطع فيديو للبث") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCasting = true) }
            val result = dlnaMediaCaster.castVideo(device, s.selectedVideoUri, s.selectedVideoTitle)
            _uiState.update { it.copy(isCasting = false, statusMessage = result.message) }
        }
    }

    fun remotePlay() {
        val device = _uiState.value.selectedDevice ?: return
        viewModelScope.launch {
            val res = dlnaMediaCaster.play(device)
            _uiState.update { it.copy(statusMessage = res.message) }
        }
    }

    fun remotePause() {
        val device = _uiState.value.selectedDevice ?: return
        viewModelScope.launch {
            val res = dlnaMediaCaster.pause(device)
            _uiState.update { it.copy(statusMessage = res.message) }
        }
    }

    fun remoteStop() {
        val device = _uiState.value.selectedDevice ?: return
        viewModelScope.launch {
            val res = dlnaMediaCaster.stop(device)
            _uiState.update { it.copy(statusMessage = res.message) }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val dlnaMediaCaster: DlnaMediaCaster,
        private val mediaRepository: MediaRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DlnaCasterViewModel(dlnaMediaCaster, mediaRepository) as T
        }
    }
}
