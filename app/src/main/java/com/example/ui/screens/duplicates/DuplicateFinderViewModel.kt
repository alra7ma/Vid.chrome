package com.example.ui.screens.duplicates

import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.prefs.UserSettings
import com.example.data.media.DuplicateDetectorEngine
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

class DuplicateFinderViewModel(
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository
) : ViewModel() {

    private val isScanning = MutableStateFlow(false)
    private val progress = MutableStateFlow(DuplicateDetectorEngine.ScanProgress(0, 0, ""))
    private val hasScannedOnce = MutableStateFlow(false)
    private val groups = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DuplicateFinderUiState> = combine(
        mediaRepository.indexedVideos,
        studioRepository.settings,
        isScanning,
        progress,
        hasScannedOnce,
        groups,
        statusMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val videos = values[0] as List<VideoItem>
        val settings = values[1] as UserSettings
        val scanning = values[2] as Boolean
        val prog = values[3] as DuplicateDetectorEngine.ScanProgress
        val scanned = values[4] as Boolean
        @Suppress("UNCHECKED_CAST")
        val dupGroups = values[5] as List<DuplicateGroup>
        val msg = values[6] as String?

        DuplicateFinderUiState(
            isScanning = scanning,
            progressProcessed = prog.processed,
            progressTotal = prog.total,
            currentTitle = prog.currentVideoTitle,
            hasScannedOnce = scanned,
            groups = dupGroups,
            totalSavingsBytes = dupGroups.sumOf { it.potentialSavingsBytes },
            availableVideosCount = videos.size,
            settings = settings,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DuplicateFinderUiState()
    )

    fun startDuplicateScan() {
        if (isScanning.value) return
        viewModelScope.launch {
            isScanning.value = true
            val settings = studioRepository.settings.first()
            val refreshed = mediaRepository.refreshVideos(settings.saveFolderUri)
            if (refreshed.size < 2) {
                hasScannedOnce.value = true
                groups.value = emptyList()
                statusMessage.value = "يلزم وجود مقطعي فيديو على الأقل لإجراء مقارنة التكرار."
                isScanning.value = false
                return@launch
            }

            runCatching {
                val found = mediaRepository.scanDuplicates(
                    videos = refreshed,
                    maxHamming = settings.dHashSensitivity
                ) { prog ->
                    progress.value = prog
                }
                groups.value = found
                hasScannedOnce.value = true
                studioRepository.updateLastDuplicateScanAt(System.currentTimeMillis())
                statusMessage.value = if (found.isEmpty()) {
                    "ممتاز! لم يتم العثور على أي فيديوهات مكررة."
                } else {
                    "تم اكتشاف ${found.size} مجموعة مكررة عبر SHA-256 وdHash."
                }
            }.onFailure {
                statusMessage.value = "حدث خطأ أثناء الفحص: ${it.localizedMessage ?: "تعذر القراءة"}"
            }
            isScanning.value = false
        }
    }

    fun requestDeleteVideo(
        uriString: String,
        onNeedPlatformConfirmation: (IntentSender) -> Unit
    ) {
        val uri = Uri.parse(uriString)
        val sender = mediaRepository.buildDeleteIntentSender(listOf(uri))
        if (sender != null) {
            onNeedPlatformConfirmation(sender)
        } else {
            viewModelScope.launch {
                val deleted = mediaRepository.deleteDirectlyLegacy(listOf(uri))
                if (deleted > 0) {
                    statusMessage.value = "تم حذف النسخة المكررة وتوفير المساحة."
                    startDuplicateScan()
                } else {
                    statusMessage.value = "تعذر حذف الملف من التخزين مباشرة."
                }
            }
        }
    }

    fun onDeleteConfirmed() {
        statusMessage.value = "تم حذف النسخة المكررة بنجاح."
        startDuplicateScan()
    }

    fun clearMessage() {
        statusMessage.value = null
    }

    suspend fun loadThumbnail(uriString: String) = mediaRepository.loadThumbnail(uriString)

    class Factory(
        private val mediaRepository: MediaRepository,
        private val studioRepository: StudioRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DuplicateFinderViewModel(mediaRepository, studioRepository) as T
        }
    }
}
