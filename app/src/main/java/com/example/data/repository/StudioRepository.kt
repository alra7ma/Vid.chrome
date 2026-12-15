package com.example.data.repository

import com.example.data.local.db.AutomationRecipeDao
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PersonalTemplateDao
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.PlaylistWatchDao
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.PrompterDao
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.db.TaskLogDao
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.db.VaultItemDao
import com.example.data.local.db.VaultItemEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.prefs.UserSettings
import com.example.core.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow

class StudioRepository(
    private val projectDraftDao: ProjectDraftDao,
    private val personalTemplateDao: PersonalTemplateDao,
    private val automationRecipeDao: AutomationRecipeDao,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val playlistWatchDao: PlaylistWatchDao,
    private val prompterDao: PrompterDao,
    private val vaultItemDao: VaultItemDao,
    private val taskLogDao: TaskLogDao,
    private val settingsDataStore: SettingsDataStore
) {
    val settings: Flow<UserSettings> = settingsDataStore.settingsFlow
    val projects: Flow<List<ProjectDraftEntity>> = projectDraftDao.observeAll()
    val templates: Flow<List<PersonalTemplateEntity>> = personalTemplateDao.observeAll()
    val recipes: Flow<List<AutomationRecipeEntity>> = automationRecipeDao.observeAll()
    val downloads: Flow<List<DownloadHistoryEntity>> = downloadHistoryDao.observeAll()
    val playlists: Flow<List<PlaylistWatchEntity>> = playlistWatchDao.observeAll()
    val scripts: Flow<List<PrompterScriptEntity>> = prompterDao.observeScripts()
    val vaultItems: Flow<List<VaultItemEntity>> = vaultItemDao.observeAll()
    val recentTaskLogs: Flow<List<TaskLogEntity>> = taskLogDao.observeRecent()

    suspend fun createProjectDraft(title: String, sourceUri: String, aspectRatio: String): Long {
        val id = projectDraftDao.insert(
            ProjectDraftEntity(
                title = title,
                sourceUri = sourceUri,
                aspectRatio = aspectRatio
            )
        )
        logTask("PROJECT_CREATE", "إنشاء مسودة مشروع", "تم إنشاء المشروع: $title")
        return id
    }

    suspend fun deleteProjectDraft(id: Long) = projectDraftDao.deleteById(id)

    suspend fun setThemeMode(mode: AppThemeMode) = settingsDataStore.setThemeMode(mode)

    suspend fun setDynamicColors(enabled: Boolean) = settingsDataStore.setDynamicColors(enabled)

    suspend fun setSaveFolder(uri: String, label: String) {
        settingsDataStore.setSaveFolder(uri, label)
        logTask("SAF_FOLDER", "تعيين مجلد الحفظ", "تم اختيار المجلد: $label")
    }

    suspend fun setLargeFileThresholdMb(mb: Int) = settingsDataStore.setLargeFileThresholdMb(mb)

    suspend fun setDHashSensitivity(maxHamming: Int) = settingsDataStore.setDHashSensitivity(maxHamming)

    suspend fun updateLastDuplicateScanAt(timestamp: Long) =
        settingsDataStore.updateLastDuplicateScanAt(timestamp)

    suspend fun updateDownloaderNetworkSettings(
        wifiOnly: Boolean? = null,
        maxConcurrent: Int? = null,
        speedLimitKbps: Int? = null,
        useDoh: Boolean? = null,
        proxyUrl: String? = null,
        customUserAgent: String? = null,
        customReferer: String? = null,
        editorReadyMode: Boolean? = null,
        namingTemplate: String? = null,
        organizeBySourceFolder: Boolean? = null,
        scheduleDelayMinutes: Int? = null
    ) = settingsDataStore.updateDownloaderNetworkSettings(
        wifiOnly = wifiOnly,
        maxConcurrent = maxConcurrent,
        speedLimitKbps = speedLimitKbps,
        useDoh = useDoh,
        proxyUrl = proxyUrl,
        customUserAgent = customUserAgent,
        customReferer = customReferer,
        editorReadyMode = editorReadyMode,
        namingTemplate = namingTemplate,
        organizeBySourceFolder = organizeBySourceFolder,
        scheduleDelayMinutes = scheduleDelayMinutes
    )

    suspend fun logTask(type: String, title: String, detail: String, status: String = "SUCCESS") {
        taskLogDao.insert(
            TaskLogEntity(
                taskType = type,
                title = title,
                detail = detail,
                status = status
            )
        )
    }

    suspend fun clearTaskLogs() = taskLogDao.clearAll()

    // Stage 10: Teleprompter Script & Scene Room CRUD
    fun observePrompterScenes(scriptId: Long): Flow<List<PrompterSceneEntity>> =
        prompterDao.observeScenes(scriptId)

    suspend fun getPrompterScenesOnce(scriptId: Long): List<PrompterSceneEntity> =
        prompterDao.getScenesOnce(scriptId)

    suspend fun savePrompterScript(script: PrompterScriptEntity): Long =
        if (script.id == 0L) {
            prompterDao.insertScript(script)
        } else {
            prompterDao.updateScript(script.copy(updatedAt = System.currentTimeMillis()))
            script.id
        }

    suspend fun deletePrompterScript(scriptId: Long) = prompterDao.deleteScriptById(scriptId)

    suspend fun savePrompterScene(scene: PrompterSceneEntity): Long =
        if (scene.id == 0L) {
            prompterDao.insertScene(scene)
        } else {
            prompterDao.updateScene(scene)
            scene.id
        }

    suspend fun deletePrompterScene(sceneId: Long) = prompterDao.deleteSceneById(sceneId)

    // Stage 11: Security, Guard, Overlay, Language & Export Defaults
    suspend fun updateStage11Preferences(
        appLanguageCode: String? = null,
        useLtrTechnicalNumbers: Boolean? = null,
        defaultExportCodec: String? = null,
        defaultExportResolution: String? = null,
        defaultExportFps: Int? = null,
        thermalSafeGuardEnabled: Boolean? = null,
        heavyExportChargingOnly: Boolean? = null,
        floatingToolboxEnabled: Boolean? = null,
        vaultUseBiometric: Boolean? = null
    ) = settingsDataStore.updateStage11Preferences(
        appLanguageCode = appLanguageCode,
        useLtrTechnicalNumbers = useLtrTechnicalNumbers,
        defaultExportCodec = defaultExportCodec,
        defaultExportResolution = defaultExportResolution,
        defaultExportFps = defaultExportFps,
        thermalSafeGuardEnabled = thermalSafeGuardEnabled,
        heavyExportChargingOnly = heavyExportChargingOnly,
        floatingToolboxEnabled = floatingToolboxEnabled,
        vaultUseBiometric = vaultUseBiometric
    )

    suspend fun setVaultPinCredential(salt: String, hash: String) =
        settingsDataStore.setVaultPinCredential(salt, hash)

    suspend fun clearVaultPinCredential() =
        settingsDataStore.clearVaultPinCredential()

    suspend fun setLiveWallpaperConfig(uriString: String, muted: Boolean) =
        settingsDataStore.setLiveWallpaperConfig(uriString, muted)
}
