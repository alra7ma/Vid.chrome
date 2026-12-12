package com.example.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.util.FormatUtils
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.data.stage11.DevicePowerThermalState
import com.example.data.stage11.ExportGuardDecision
import com.example.data.stage11.SmartCleanerAndBackupEngine
import com.example.data.stage11.StorageCleanerBreakdown
import com.example.data.stage11.ThermalAndBatteryGuard
import com.example.data.tasks.TaskCenterManager
import com.example.domain.model.MediaPermissionState
import com.example.service.FloatingToolboxService
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
    val pendingShareIntent: Intent? = null,
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val mediaRepository: MediaRepository,
    private val thermalGuard: ThermalAndBatteryGuard? = null,
    private val cleanerAndBackupEngine: SmartCleanerAndBackupEngine? = null,
    private val taskCenterManager: TaskCenterManager? = null
) : ViewModel() {

    private val appContext = context.applicationContext
    private val statusMessage = MutableStateFlow<String?>(null)
    private val cleanerBreakdown = MutableStateFlow(StorageCleanerBreakdown())
    private val thermalState = MutableStateFlow(thermalGuard?.refreshNow() ?: DevicePowerThermalState())
    private val overlayGranted = MutableStateFlow(canDrawOverlaysSafe())
    private val isBusy = MutableStateFlow(false)
    private val diagnosticPreview = MutableStateFlow<String?>(null)
    private val pendingShareIntent = MutableStateFlow<Intent?>(null)

    private val baseFlow = combine(
        studioRepository.settings,
        mediaRepository.permissionState,
        studioRepository.recentTaskLogs,
        thermalState,
        cleanerBreakdown
    ) { settings, permState, logs, thermal, cleaner ->
        SettingsUiState(
            settings = settings,
            permissionState = permState,
            taskLogs = logs,
            thermalState = thermal,
            exportGuardDecision = thermalGuard?.evaluateExportSafety(
                thermalSafeGuardEnabled = settings.thermalSafeGuardEnabled,
                chargingOnlyMode = settings.heavyExportChargingOnly,
                isHeavyTask = true,
                snapshot = thermal
            ),
            cleanerBreakdown = cleaner
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseFlow,
        overlayGranted,
        FloatingToolboxService.isRunning,
        isBusy,
        statusMessage
    ) { base, canOverlay, toolboxRunning, busy, msg ->
        base.copy(
            hasOverlayPermission = canOverlay,
            isFloatingToolboxRunning = toolboxRunning,
            isBusy = busy,
            statusMessage = msg
        )
    }.combine(diagnosticPreview) { st, diag ->
        st.copy(diagnosticPreviewText = diag)
    }.combine(pendingShareIntent) { st, share ->
        st.copy(pendingShareIntent = share)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    init {
        refreshStorageAndThermal()
    }

    fun refreshStorageAndThermal() {
        overlayGranted.value = canDrawOverlaysSafe()
        thermalGuard?.let { thermalState.value = it.refreshNow() }
        cleanerAndBackupEngine?.let { engine ->
            viewModelScope.launch {
                cleanerBreakdown.value = engine.scanStorageBreakdown()
            }
        }
    }

    fun requiredPermissions(): Array<String> = mediaRepository.requiredPermissions()

    fun refreshPermissions() = mediaRepository.refreshPermissionState()

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { studioRepository.setThemeMode(mode) }
    }

    fun setDynamicColors(enabled: Boolean) {
        viewModelScope.launch { studioRepository.setDynamicColors(enabled) }
    }

    fun setLanguageAndNumbers(languageCode: String? = null, useLtrNumbers: Boolean? = null) {
        viewModelScope.launch {
            studioRepository.updateStage11Preferences(
                appLanguageCode = languageCode,
                useLtrTechnicalNumbers = useLtrNumbers
            )
        }
    }

    fun setDefaultExportPreset(codec: String? = null, resolution: String? = null, fps: Int? = null) {
        viewModelScope.launch {
            studioRepository.updateStage11Preferences(
                defaultExportCodec = codec,
                defaultExportResolution = resolution,
                defaultExportFps = fps
            )
            statusMessage.value = "تم تحديث إعدادات التصدير الافتراضية"
        }
    }

    fun setThermalSafeGuardEnabled(enabled: Boolean) {
        viewModelScope.launch {
            studioRepository.updateStage11Preferences(thermalSafeGuardEnabled = enabled)
            refreshStorageAndThermal()
        }
    }

    fun setHeavyExportChargingOnly(enabled: Boolean) {
        viewModelScope.launch {
            studioRepository.updateStage11Preferences(heavyExportChargingOnly = enabled)
            refreshStorageAndThermal()
        }
    }

    fun setLargeFileThresholdMb(mb: Int) {
        viewModelScope.launch { studioRepository.setLargeFileThresholdMb(mb) }
    }

    fun setDHashSensitivity(maxHamming: Int) {
        viewModelScope.launch { studioRepository.setDHashSensitivity(maxHamming) }
    }

    fun updateDownloaderNetworkSettings(
        wifiOnly: Boolean? = null,
        maxConcurrent: Int? = null,
        speedLimitKbps: Int? = null,
        useDoh: Boolean? = null,
        proxyUrl: String? = null,
        customUserAgent: String? = null,
        customReferer: String? = null
    ) {
        viewModelScope.launch {
            studioRepository.updateDownloaderNetworkSettings(
                wifiOnly = wifiOnly,
                maxConcurrent = maxConcurrent,
                speedLimitKbps = speedLimitKbps,
                useDoh = useDoh,
                proxyUrl = proxyUrl,
                customUserAgent = customUserAgent,
                customReferer = customReferer
            )
        }
    }

    fun toggleFloatingToolbox(enable: Boolean, onRequestOverlayPermission: () -> Unit) {
        viewModelScope.launch {
            if (!enable) {
                FloatingToolboxService.stop(appContext)
                studioRepository.updateStage11Preferences(floatingToolboxEnabled = false)
                statusMessage.value = "تم إيقاف الأدوات العائمة السريعة"
                return@launch
            }
            val granted = canDrawOverlaysSafe()
            overlayGranted.value = granted
            if (!granted) {
                onRequestOverlayPermission()
                statusMessage.value = "اسمح بالعرض فوق التطبيقات ثم فعّل الخيار لتشغيل الشريط العائم"
            } else {
                FloatingToolboxService.start(appContext)
                studioRepository.updateStage11Preferences(floatingToolboxEnabled = true)
                statusMessage.value = "تم تفعيل الأدوات العائمة السريعة"
            }
        }
    }

    fun onOverlayPermissionReturned() {
        val granted = canDrawOverlaysSafe()
        overlayGranted.value = granted
        if (granted) {
            viewModelScope.launch {
                FloatingToolboxService.start(appContext)
                studioRepository.updateStage11Preferences(floatingToolboxEnabled = true)
                statusMessage.value = "تم منح الإذن وتشغيل الأدوات العائمة"
            }
        }
    }

    fun cleanCaches(clearGeneral: Boolean, clearProxies: Boolean, clearStaging: Boolean) {
        val engine = cleanerAndBackupEngine ?: return
        if (!clearGeneral && !clearProxies && !clearStaging) {
            statusMessage.value = "اختر فئة واحدة على الأقل للتنظيف"
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            val freed = engine.cleanSelectedCaches(clearGeneral, clearProxies, clearStaging)
            cleanerBreakdown.value = engine.scanStorageBreakdown()
            isBusy.value = false
            studioRepository.logTask("SMART_CLEANER", "تنظيف الكاش الذكي", "تم تحرير ${FormatUtils.formatBytes(freed)}")
            statusMessage.value = "تم تنظيف ${FormatUtils.formatBytes(freed)} بأمان دون المساس بالمشاريع أو الخزنة"
        }
    }

    fun exportDiagnosticReport() {
        val engine = cleanerAndBackupEngine ?: return
        viewModelScope.launch {
            isBusy.value = true
            val res = engine.generateDiagnosticReport(alsoSaveToDownloads = true)
            isBusy.value = false
            res.fold(
                onSuccess = { out ->
                    diagnosticPreview.value = out.previewText
                    pendingShareIntent.value = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, out.shareUri)
                        putExtra(Intent.EXTRA_SUBJECT, "Vidyohatek Diagnostic Report")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    studioRepository.logTask("DIAGNOSTIC_LOG", "تصدير سجل التشخيص", out.file.name)
                    statusMessage.value = "تم تصدير سجل التشخيص وحفظه في Downloads/Vidyohatek/Diagnostics"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "تعذر إنشاء سجل التشخيص"
                }
            )
        }
    }

    fun exportFullBackup(destinationUri: Uri?) {
        val engine = cleanerAndBackupEngine ?: return
        viewModelScope.launch {
            isBusy.value = true
            val res = engine.exportFullBackupZip(destinationUri)
            isBusy.value = false
            res.fold(
                onSuccess = { out ->
                    if (destinationUri == null) {
                        pendingShareIntent.value = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, out.shareUri)
                            putExtra(Intent.EXTRA_SUBJECT, "Vidyohatek Full Backup ZIP")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    studioRepository.logTask("BACKUP_EXPORT", "نسخ احتياطي شامل ZIP", "${out.itemsCount} سجل (${FormatUtils.formatBytes(out.zipSizeBytes)})")
                    statusMessage.value = "تم تصدير النسخة الاحتياطية (${out.itemsCount} سجل)"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "فشل تصدير النسخة الاحتياطية"
                }
            )
        }
    }

    fun importFullBackup(sourceUri: Uri?) {
        if (sourceUri == null) return
        val engine = cleanerAndBackupEngine ?: return
        viewModelScope.launch {
            isBusy.value = true
            val res = engine.importFullBackupZip(sourceUri)
            cleanerBreakdown.value = engine.scanStorageBreakdown()
            isBusy.value = false
            res.fold(
                onSuccess = { sum ->
                    val detail = "مشاريع: ${sum.projectsRestored} • قوالب: ${sum.templatesRestored} • سكريبتات: ${sum.scriptsRestored}"
                    studioRepository.logTask("BACKUP_IMPORT", "استيراد نسخة احتياطية ZIP", detail)
                    statusMessage.value = "تمت الاستعادة بنجاح ($detail)"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "تعذر استيراد ملف النسخة الاحتياطية"
                }
            )
        }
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

    fun dismissDiagnosticPreview() {
        diagnosticPreview.value = null
    }

    fun consumePendingShareIntent() {
        pendingShareIntent.value = null
    }

    fun clearMessage() {
        statusMessage.value = null
    }

    private fun canDrawOverlaysSafe(): Boolean {
        return runCatching { Settings.canDrawOverlays(appContext) }.getOrDefault(false)
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val mediaRepository: MediaRepository,
        private val thermalGuard: ThermalAndBatteryGuard? = null,
        private val cleanerAndBackupEngine: SmartCleanerAndBackupEngine? = null,
        private val taskCenterManager: TaskCenterManager? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                context = context,
                studioRepository = studioRepository,
                mediaRepository = mediaRepository,
                thermalGuard = thermalGuard,
                cleanerAndBackupEngine = cleanerAndBackupEngine,
                taskCenterManager = taskCenterManager
            ) as T
        }
    }
}
