package com.example.feature.settings

import android.content.Intent
import androidx.compose.runtime.Immutable
import com.example.core.theme.AppThemeMode
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DevicePowerThermalState
import com.example.data.model.ExportGuardDecision
import com.example.data.model.MediaPermissionState
import com.example.data.model.StorageCleanerBreakdown

@Immutable
data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val permissionState: MediaPermissionState = MediaPermissionState.DENIED,
    val taskLogs: List<TaskLogEntity> = emptyList(),
    val thermalState: DevicePowerThermalState = DevicePowerThermalState(),
    val exportGuardDecision: ExportGuardDecision? = null,
    val cleanerBreakdown: StorageCleanerBreakdown = StorageCleanerBreakdown(),
    val hasOverlayPermission: Boolean = false,
    val isFloatingToolboxRunning: Boolean = false,
    val isBusy: Boolean = false,
    val diagnosticPreviewText: String? = null,
    val statusMessage: String? = null
)

sealed interface SettingsEvent {
    data class LaunchShareIntent(val intent: Intent) : SettingsEvent
    data object RequestOverlayPermission : SettingsEvent
}
