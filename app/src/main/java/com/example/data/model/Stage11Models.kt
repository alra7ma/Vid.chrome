package com.example.data.model

import android.net.Uri
import com.example.core.theme.AppThemeMode
import kotlinx.serialization.Serializable
import java.io.File

enum class BiometricAvailability(val labelAr: String, val isAvailable: Boolean) {
    AVAILABLE("البصمة / المصادقة الحيوية مفعّلة وجاهزة", true),
    NONE_ENROLLED("لم يتم تسجيل بصمة أو قفل حيوي على الجهاز", false),
    UNAVAILABLE("المصادقة الحيوية غير متاحة على هذا الجهاز", false)
}

data class VaultPinHashResult(
    val saltBase64: String,
    val hashBase64: String
)

data class EncryptedZipOutput(
    val zipFile: File,
    val shareUri: Uri,
    val savedDownloadsUri: Uri? = null,
    val entryCount: Int,
    val zipSizeBytes: Long
)

enum class ExportGuardLevel {
    OK,
    WARNING,
    BLOCKED
}

data class DevicePowerThermalState(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempCelsius: Float = 28.0f,
    val thermalStatusCode: Int = 0,
    val thermalLabelAr: String = "طبيعية",
    val isHeavyThermalThrottle: Boolean = false,
    val isLowBattery: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ExportGuardDecision(
    val allowed: Boolean,
    val level: ExportGuardLevel,
    val messageAr: String
)

data class StorageCleanerBreakdown(
    val generalCacheBytes: Long = 0L,
    val proxyVideosBytes: Long = 0L,
    val stagingAndZipBytes: Long = 0L,
    val protectedVaultBytes: Long = 0L,
    val protectedDatabaseBytes: Long = 0L
) {
    val totalCleanableBytes: Long get() = generalCacheBytes + proxyVideosBytes + stagingAndZipBytes
}

data class DiagnosticReportResult(
    val file: File,
    val shareUri: Uri,
    val savedDownloadsUri: Uri? = null,
    val previewText: String
)

data class BackupExportResult(
    val zipFile: File,
    val shareUri: Uri,
    val itemsCount: Int,
    val zipSizeBytes: Long
)

data class BackupImportSummary(
    val projectsRestored: Int,
    val templatesRestored: Int,
    val recipesRestored: Int,
    val scriptsRestored: Int,
    val bookmarksAndTagsRestored: Int
)

@Serializable
data class BackupSettingsSnapshot(
    val themeMode: String = AppThemeMode.DARK.name,
    val useDynamicColors: Boolean = false,
    val appLanguageCode: String = "ar",
    val useLtrTechnicalNumbers: Boolean = true,
    val defaultExportCodec: String = "H264",
    val defaultExportResolution: String = "1080p",
    val defaultExportFps: Int = 30,
    val largeFileThresholdMb: Int = 100,
    val dHashSensitivity: Int = 10,
    val gridColumns: Int = 2,
    val dlWifiOnly: Boolean = false,
    val dlMaxConcurrent: Int = 2,
    val dlSpeedLimitKbps: Int = 0,
    val dlUseDoh: Boolean = false,
    val dlEditorReadyMode: Boolean = true,
    val dlNamingTemplate: String = "{title}_{quality}",
    val dlOrganizeBySourceFolder: Boolean = true,
    val thermalSafeGuardEnabled: Boolean = true,
    val heavyExportChargingOnly: Boolean = false,
    val vaultUseBiometric: Boolean = true
)

@Serializable
data class BackupProjectDraft(
    val title: String,
    val sourceUri: String,
    val aspectRatio: String,
    val durationMs: Long,
    val timelineJson: String,
    val status: String,
    val updatedAt: Long
)

@Serializable
data class BackupPersonalTemplate(
    val name: String,
    val category: String,
    val targetCodec: String,
    val targetResolution: String,
    val targetFps: Int,
    val configJson: String,
    val createdAt: Long
)

@Serializable
data class BackupAutomationRecipe(
    val name: String,
    val triggerType: String,
    val actionChainJson: String,
    val isEnabled: Boolean,
    val runCount: Int,
    val lastRunAt: Long? = null
)

@Serializable
data class BackupPrompterScene(
    val orderIndex: Int,
    val heading: String,
    val bodyText: String,
    val estimatedSeconds: Int
)

@Serializable
data class BackupPrompterScript(
    val title: String,
    val scrollSpeedWpm: Int,
    val fontSizeSp: Int,
    val mirrorMode: Boolean,
    val updatedAt: Long,
    val scenes: List<BackupPrompterScene> = emptyList()
)

@Serializable
data class BackupVideoBookmark(
    val videoUri: String,
    val videoTitle: String,
    val positionMs: Long,
    val label: String,
    val createdAt: Long
)

@Serializable
data class BackupVideoTag(
    val videoUri: String,
    val tagName: String,
    val isFavorite: Boolean,
    val createdAt: Long
)

@Serializable
data class VidyohatekBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val appVersion: String = "1.0",
    val settings: BackupSettingsSnapshot = BackupSettingsSnapshot(),
    val projectDrafts: List<BackupProjectDraft> = emptyList(),
    val personalTemplates: List<BackupPersonalTemplate> = emptyList(),
    val automationRecipes: List<BackupAutomationRecipe> = emptyList(),
    val prompterScripts: List<BackupPrompterScript> = emptyList(),
    val videoBookmarks: List<BackupVideoBookmark> = emptyList(),
    val videoTags: List<BackupVideoTag> = emptyList()
)
