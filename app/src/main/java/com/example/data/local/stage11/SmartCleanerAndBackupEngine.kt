package com.example.data.local.stage11

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.example.core.theme.AppThemeMode
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.suspendRunCatching
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.db.VideoTagEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.prefs.UserSettings
import com.example.data.model.BackupAutomationRecipe
import com.example.data.model.BackupExportResult
import com.example.data.model.BackupImportSummary
import com.example.data.model.BackupPersonalTemplate
import com.example.data.model.BackupProjectDraft
import com.example.data.model.BackupPrompterScene
import com.example.data.model.BackupPrompterScript
import com.example.data.model.BackupSettingsSnapshot
import com.example.data.model.BackupVideoBookmark
import com.example.data.model.BackupVideoTag
import com.example.data.model.DiagnosticReportResult
import com.example.data.model.StorageCleanerBreakdown
import com.example.data.model.VidyohatekBackupPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmartCleanerAndBackupEngine(
    context: Context,
    private val database: VidyohatekDatabase,
    private val settingsDataStore: SettingsDataStore,
    codecInspector: HardwareCodecInspector,
    thermalGuard: ThermalAndBatteryGuard,
    vaultEngine: PrivateVaultEngine
) {
    private val appContext = context.applicationContext
    private val diagnosticsHelper = StorageDiagnosticsHelper(
        appContext = appContext,
        database = database,
        settingsDataStore = settingsDataStore,
        codecInspector = codecInspector,
        thermalGuard = thermalGuard,
        vaultEngine = vaultEngine
    )
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun scanStorageBreakdown(): StorageCleanerBreakdown =
        diagnosticsHelper.scanStorageBreakdown()

    suspend fun cleanSelectedCaches(
        clearGeneralCache: Boolean,
        clearProxyCache: Boolean,
        clearStagingCache: Boolean
    ): Long = diagnosticsHelper.cleanSelectedCaches(clearGeneralCache, clearProxyCache, clearStagingCache)

    suspend fun generateDiagnosticReport(alsoSaveToDownloads: Boolean = true): Result<DiagnosticReportResult> =
        diagnosticsHelper.generateDiagnosticReport(alsoSaveToDownloads)

    suspend fun exportFullBackupZip(destinationUri: Uri? = null): Result<BackupExportResult> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val settings = settingsDataStore.settingsFlow.first()
                val drafts = database.projectDraftDao().getAllOnce()
                val templates = database.personalTemplateDao().getAllOnce()
                val recipes = database.automationRecipeDao().getAllOnce()
                val scripts = database.prompterDao().getScriptsOnce()
                val bookmarks = database.videoBookmarkDao().getAllOnce()
                val tags = database.videoTagDao().getAllOnce()

                val backupScripts = scripts.map { sc ->
                    val scenes = database.prompterDao().getScenesOnce(sc.id)
                    BackupPrompterScript(
                        title = sc.title,
                        scrollSpeedWpm = sc.scrollSpeedWpm,
                        fontSizeSp = sc.fontSizeSp,
                        mirrorMode = sc.mirrorMode,
                        updatedAt = sc.updatedAt,
                        scenes = scenes.map {
                            BackupPrompterScene(it.orderIndex, it.heading, it.bodyText, it.estimatedSeconds)
                        }
                    )
                }

                val pkgVersion = runCatching {
                    appContext.packageManager.getPackageInfo(appContext.packageName, 0)?.versionName
                }.getOrNull() ?: "1.0"

                val payload = VidyohatekBackupPayload(
                    schemaVersion = 1,
                    exportedAtMillis = System.currentTimeMillis(),
                    appVersion = pkgVersion,
                    settings = settings.toBackupSnapshot(),
                    projectDrafts = drafts.map {
                        BackupProjectDraft(it.title, it.sourceUri, it.aspectRatio, it.durationMs, it.timelineJson, it.status, it.updatedAt)
                    },
                    personalTemplates = templates.map {
                        BackupPersonalTemplate(it.name, it.category, it.targetCodec, it.targetResolution, it.targetFps, it.configJson, it.createdAt)
                    },
                    automationRecipes = recipes.map {
                        BackupAutomationRecipe(it.name, it.triggerType, it.actionChainJson, it.isEnabled, it.runCount, it.lastRunAt)
                    },
                    prompterScripts = backupScripts,
                    videoBookmarks = bookmarks.map {
                        BackupVideoBookmark(it.videoUri, it.videoTitle, it.positionMs, it.label, it.createdAt)
                    },
                    videoTags = tags.map {
                        BackupVideoTag(it.videoUri, it.tagName, it.isFavorite, it.createdAt)
                    }
                )

                val backupsDir = File(appContext.cacheDir, "backups").apply { mkdirs() }
                val jsonTemp = File(backupsDir, BACKUP_JSON_ENTRY)
                jsonTemp.writeText(json.encodeToString(payload), Charsets.UTF_8)

                val zipName = "Vidyohatek_Backup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.zip"
                val outZip = File(backupsDir, zipName)
                if (outZip.exists()) outZip.delete()

                val zipFile = ZipFile(outZip)
                val params = ZipParameters().apply {
                    compressionMethod = CompressionMethod.DEFLATE
                    fileNameInZip = BACKUP_JSON_ENTRY
                }
                zipFile.addFile(jsonTemp, params)
                jsonTemp.delete()

                if (destinationUri != null) {
                    appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        outZip.inputStream().use { it.copyTo(out) }
                    }
                }

                val shareUri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", outZip)

                val totalItems = drafts.size + templates.size + recipes.size + backupScripts.size + bookmarks.size + tags.size
                BackupExportResult(
                    zipFile = outZip,
                    shareUri = shareUri,
                    itemsCount = totalItems,
                    zipSizeBytes = outZip.length()
                )
            }
        }

    suspend fun importFullBackupZip(sourceUri: Uri): Result<BackupImportSummary> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val tempDir = File(appContext.cacheDir, "backup_import_${System.currentTimeMillis()}").apply { mkdirs() }
                val localZip = File(tempDir, "incoming_backup.zip")
                try {
                    appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        localZip.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("تعذر فتح ملف النسخة الاحتياطية")
                    importFullBackupZipFile(localZip)
                } finally {
                    tempDir.deleteRecursively()
                }
            }
        }

    suspend fun importFullBackupZipFile(zipSourceFile: File): BackupImportSummary =
        withContext(Dispatchers.IO) {
            val extractDir = File(appContext.cacheDir, "backup_extract_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val zf = ZipFile(zipSourceFile)
                val targetHeader = zf.fileHeaders.firstOrNull { header ->
                    val normalized = header.fileName.replace('\\', '/')
                    !header.isDirectory &&
                        !normalized.startsWith("/") &&
                        !normalized.contains("..") &&
                        File(normalized).name == BACKUP_JSON_ENTRY
                } ?: error("الملف لا يحتوي على بيانات فيديوهاتك ($BACKUP_JSON_ENTRY)")

                require(targetHeader.uncompressedSize <= MAX_BACKUP_JSON_BYTES) {
                    "حجم ملف النسخة الاحتياطية يتجاوز الحد الآمن"
                }

                val safeOut = File(extractDir, BACKUP_JSON_ENTRY).canonicalFile
                require(MediaCodecCompatUtils.isCanonicalChildOf(safeOut, extractDir)) {
                    "مسار غير صالح"
                }
                var totalRead = 0L
                val buffer = ByteArray(16 * 1024)
                zf.getInputStream(targetHeader).use { input ->
                    safeOut.outputStream().use { out ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalRead += read
                            require(totalRead <= MAX_BACKUP_JSON_BYTES) {
                                "حجم ملف النسخة الاحتياطية المفكوك يتجاوز الحد الآمن"
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }

                val payload = json.decodeFromString<VidyohatekBackupPayload>(safeOut.readText(Charsets.UTF_8))
                restorePayloadIntoApp(payload)
            } finally {
                extractDir.deleteRecursively()
            }
        }

    private suspend fun restorePayloadIntoApp(payload: VidyohatekBackupPayload): BackupImportSummary {
        val s = payload.settings
        runCatching { AppThemeMode.valueOf(s.themeMode) }.getOrNull()?.let { settingsDataStore.setThemeMode(it) }
        settingsDataStore.setDynamicColors(s.useDynamicColors)
        settingsDataStore.setLargeFileThresholdMb(s.largeFileThresholdMb)
        settingsDataStore.setDHashSensitivity(s.dHashSensitivity)
        settingsDataStore.setGridColumns(s.gridColumns)
        settingsDataStore.updateDownloaderNetworkSettings(
            wifiOnly = s.dlWifiOnly,
            maxConcurrent = s.dlMaxConcurrent,
            speedLimitKbps = s.dlSpeedLimitKbps,
            useDoh = s.dlUseDoh,
            editorReadyMode = s.dlEditorReadyMode,
            namingTemplate = s.dlNamingTemplate,
            organizeBySourceFolder = s.dlOrganizeBySourceFolder
        )
        settingsDataStore.updateStage11Preferences(
            appLanguageCode = s.appLanguageCode,
            useLtrTechnicalNumbers = s.useLtrTechnicalNumbers,
            defaultExportCodec = s.defaultExportCodec,
            defaultExportResolution = s.defaultExportResolution,
            defaultExportFps = s.defaultExportFps,
            thermalSafeGuardEnabled = s.thermalSafeGuardEnabled,
            heavyExportChargingOnly = s.heavyExportChargingOnly,
            vaultUseBiometric = s.vaultUseBiometric
        )

        var projectsCount = 0
        var templatesCount = 0
        var recipesCount = 0
        var scriptsCount = 0
        var metaCount = 0

        database.withTransaction {
            payload.projectDrafts.forEach { d ->
                database.projectDraftDao().insert(
                    ProjectDraftEntity(
                        title = d.title,
                        sourceUri = d.sourceUri,
                        aspectRatio = d.aspectRatio,
                        durationMs = d.durationMs,
                        timelineJson = d.timelineJson,
                        status = d.status,
                        updatedAt = d.updatedAt
                    )
                )
                projectsCount++
            }

            payload.personalTemplates.forEach { t ->
                database.personalTemplateDao().insert(
                    PersonalTemplateEntity(
                        name = t.name,
                        category = t.category,
                        targetCodec = t.targetCodec,
                        targetResolution = t.targetResolution,
                        targetFps = t.targetFps,
                        configJson = t.configJson,
                        createdAt = t.createdAt
                    )
                )
                templatesCount++
            }

            payload.automationRecipes.forEach { r ->
                database.automationRecipeDao().insert(
                    AutomationRecipeEntity(
                        name = r.name,
                        triggerType = r.triggerType,
                        actionChainJson = r.actionChainJson,
                        isEnabled = r.isEnabled,
                        runCount = r.runCount,
                        lastRunAt = r.lastRunAt
                    )
                )
                recipesCount++
            }

            payload.prompterScripts.forEach { sc ->
                val newScriptId = database.prompterDao().insertScript(
                    PrompterScriptEntity(
                        title = sc.title,
                        scrollSpeedWpm = sc.scrollSpeedWpm,
                        fontSizeSp = sc.fontSizeSp,
                        mirrorMode = sc.mirrorMode,
                        updatedAt = sc.updatedAt
                    )
                )
                sc.scenes.forEach { scene ->
                    database.prompterDao().insertScene(
                        PrompterSceneEntity(
                            scriptId = newScriptId,
                            orderIndex = scene.orderIndex,
                            heading = scene.heading,
                            bodyText = scene.bodyText,
                            estimatedSeconds = scene.estimatedSeconds
                        )
                    )
                }
                scriptsCount++
            }

            payload.videoBookmarks.forEach { b ->
                database.videoBookmarkDao().insert(
                    VideoBookmarkEntity(
                        videoUri = b.videoUri,
                        videoTitle = b.videoTitle,
                        positionMs = b.positionMs,
                        label = b.label,
                        createdAt = b.createdAt
                    )
                )
                metaCount++
            }
            payload.videoTags.forEach { tag ->
                database.videoTagDao().upsert(
                    VideoTagEntity(
                        videoUri = tag.videoUri,
                        tagName = tag.tagName,
                        isFavorite = tag.isFavorite,
                        createdAt = tag.createdAt
                    )
                )
                metaCount++
            }
        }

        return BackupImportSummary(
            projectsRestored = projectsCount,
            templatesRestored = templatesCount,
            recipesRestored = recipesCount,
            scriptsRestored = scriptsCount,
            bookmarksAndTagsRestored = metaCount
        )
    }

    private fun UserSettings.toBackupSnapshot() = BackupSettingsSnapshot(
        themeMode = themeMode.name,
        useDynamicColors = useDynamicColors,
        appLanguageCode = appLanguageCode,
        useLtrTechnicalNumbers = useLtrTechnicalNumbers,
        defaultExportCodec = defaultExportCodec,
        defaultExportResolution = defaultExportResolution,
        defaultExportFps = defaultExportFps,
        largeFileThresholdMb = largeFileThresholdMb,
        dHashSensitivity = dHashSensitivity,
        gridColumns = gridColumns,
        dlWifiOnly = dlWifiOnly,
        dlMaxConcurrent = dlMaxConcurrent,
        dlSpeedLimitKbps = dlSpeedLimitKbps,
        dlUseDoh = dlUseDoh,
        dlEditorReadyMode = dlEditorReadyMode,
        dlNamingTemplate = dlNamingTemplate,
        dlOrganizeBySourceFolder = dlOrganizeBySourceFolder,
        thermalSafeGuardEnabled = thermalSafeGuardEnabled,
        heavyExportChargingOnly = heavyExportChargingOnly,
        vaultUseBiometric = vaultUseBiometric
    )

    companion object {
        private const val BACKUP_JSON_ENTRY = "vidyohatek_backup.json"
        private const val MAX_BACKUP_JSON_BYTES = 25L * 1024L * 1024L
    }
}
