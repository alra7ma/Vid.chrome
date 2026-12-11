package com.example.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.domain.model.MediaPermissionState
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val permissionState: MediaPermissionState = MediaPermissionState.DENIED,
    val taskLogs: List<TaskLogEntity> = emptyList(),
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val studioRepository: StudioRepository,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        studioRepository.settings,
        mediaRepository.permissionState,
        studioRepository.recentTaskLogs,
        statusMessage
    ) { settings, permState, logs, msg ->
        SettingsUiState(
            settings = settings,
            permissionState = permState,
            taskLogs = logs,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    fun requiredPermissions(): Array<String> = mediaRepository.requiredPermissions()

    fun refreshPermissions() = mediaRepository.refreshPermissionState()

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { studioRepository.setThemeMode(mode) }
    }

    fun setDynamicColors(enabled: Boolean) {
        viewModelScope.launch { studioRepository.setDynamicColors(enabled) }
    }

    fun setLargeFileThresholdMb(mb: Int) {
        viewModelScope.launch { studioRepository.setLargeFileThresholdMb(mb) }
    }

    fun setDHashSensitivity(maxHamming: Int) {
        viewModelScope.launch { studioRepository.setDHashSensitivity(maxHamming) }
    }

    fun onSafFolderSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val label = mediaRepository.persistSafFolder(uri)
            studioRepository.setSaveFolder(uri.toString(), label)
            statusMessage.value = "تم تحديث مجلد الحفظ إلى: $label"
        }
    }

    fun clearTaskLogs() {
        viewModelScope.launch {
            studioRepository.clearTaskLogs()
            statusMessage.value = "تم مسح سجل المهام"
        }
    }

    fun clearMessage() {
        statusMessage.value = null
    }

    class Factory(
        private val studioRepository: StudioRepository,
        private val mediaRepository: MediaRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(studioRepository, mediaRepository) as T
        }
    }
}
