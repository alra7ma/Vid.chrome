package com.example.data.stage11

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.util.FormatUtils
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.db.VideoTagEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.local.prefs.UserSettings
import com.example.data.media.HardwareCodecInspector
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

class SmartCleanerAndBackupEngine(
    private val context: Context,
    private val database: VidyohatekDatabase,
    private val settingsDataStore: SettingsDataStore,
    private val codecInspector: HardwareCodecInspector,
    private val thermalGuard: ThermalAndBatteryGuard,
    private val vaultEngine: PrivateVaultEngine
) {
    private val appContext = context.applicationContext
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun scanStorageBreakdown(): StorageCleanerBreakdown = withContext(Dispatchers.IO) {
        val proxyDirs = listOf(
            File(appContext.cacheDir, "proxy_videos"),
            File(appContext.cacheDir, "proxies"),
            File(appContext.filesDir, "proxy_videos")
        )
        val stagingDirs = listOf(
            File(appContext.cacheDir, "vault_playback"),
            File(appContext.cacheDir, "encrypted_zips"),
            File(appContext.cacheDir, "staged_downloads"),
            File(appContext.cacheDir, "wifi_uploads"),
            File(appContext.cacheDir, "remote_downloads"),
            File(appContext.cacheDir, "editor_temp"),
            File(appContext.cacheDir, "image_manager_disk_cache"),
            File(appContext.cacheDir, "diagnostics"),
            File(appContext.cacheDir, "backups")
        )
        val excludedNames = setOf(
            "proxy_videos", "proxies", "vault_playback", "encrypted_zips",
            "staged_downloads", "wifi_uploads", "remote_downloads", "editor_temp",
            "image_manager_disk_cache", "diagnostics", "backups"
        )

        val proxyBytes = proxyDirs.sumOf { dirSize(it) }
        val stagingBytes = stagingDirs.sumOf { dirSize(it) } +
            (appContext.cacheDir.listFiles()?.filter { it.name.startsWith("zip_staging_") }?.sumOf { dirSize(it) } ?: 0L)

        val generalBytes = appContext.cacheDir.listFiles()
            ?.filter { it.name !in excludedNames && !it.name.startsWith("zip_staging_") }
            ?.sumOf { dirSize(it) }
            ?: 0L

        val dbBytes = appContext.getDatabasePath("vidyohatek_studio.db")
            ?.takeIf { it.exists() }?.length() ?: 0L

        StorageCleanerBreakdown(
            generalCacheBytes = generalBytes,
            proxyVideosBytes = proxyBytes,
            stagingAndZipBytes = stagingBytes,
            protectedVaultBytes = vaultEngine.totalVaultDiskBytes(),
            protectedDatabaseBytes = dbBytes
        )
    }

    suspend fun cleanSelectedCaches(
        clearGeneralCache: Boolean,
        clearProxyCache: Boolean,
        clearStagingCache: Boolean
    ): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        if (clearProxyCache) {
            listOf(
                File(appContext.cacheDir, "proxy_videos"),
                File(appContext.cacheDir, "proxies"),
                File(appContext.filesDir, "proxy_videos")
            ).forEach { dir ->
                freed += deleteDirContentsKeepingRoot(dir)
            }
        }
        if (clearStagingCache) {
            listOf(
                File(appContext.cacheDir, "vault_playback"),
                File(appContext.cacheDir, "encrypted_zips"),
                File(appContext.cacheDir, "staged_downloads"),
                File(appContext.cacheDir, "wifi_uploads"),
                File(appContext.cacheDir, "remote_downloads"),
                File(appContext.cacheDir, "editor_temp"),
                File(appContext.cacheDir, "image_manager_disk_cache"),
                File(appContext.cacheDir, "diagnostics"),
                File(appContext.cacheDir, "backups")
            ).forEach { dir ->
                freed += deleteDirContentsKeepingRoot(dir)
            }
            appContext.cacheDir.listFiles()?.filter { it.name.startsWith("zip_staging_") }?.forEach {
                val sz = dirSize(it)
                if (it.deleteRecursively()) freed += sz
            }
        }
        if (clearGeneralCache) {
            val excludedNames = setOf(
                "proxy_videos", "proxies", "vault_playback", "encrypted_zips",
                "staged_downloads", "wifi_uploads", "remote_downloads", "editor_temp",
                "image_manager_disk_cache", "diagnostics", "backups"
            )
            appContext.cacheDir.listFiles()
                ?.filter { it.name !in excludedNames && !it.name.startsWith("zip_staging_") }
                ?.forEach { item ->
                    val sz = dirSize(item)
                    if (item.deleteRecursively()) freed += sz
                }
        }
        freed
    }

    suspend fun generateDiagnosticReport(alsoSaveToDownloads: Boolean = true): Result<DiagnosticReportResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = settingsDataStore.settingsFlow.first()
                val breakdown = scanStorageBreakdown()
                val thermal = thermalGuard.refreshNow()
                val codecs = codecInspector.inspectDeviceVideoCodecs()
                val recentLogs = database.taskLogDao().getRecentOnce().take(25)
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val pkgInfo = runCatching {
                    appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                }.getOrNull()

                val report = buildString {
                    appendLine("=== Vidyohatek Diagnostic Report ===")
                    appendLine("Generated At: $ts")
                    appendLine("App Package: ${appContext.packageName}")
                    appendLine("App Version: ${pkgInfo?.versionName ?: "1.0"}")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT}, ABI ${Build.SUPPORTED_ABIS.joinToString()})")
                    appendLine()
                    appendLine("[Power & Thermal Guard]")
                    appendLine("Battery: ${thermal.batteryPercent}% (Charging=${thermal.isCharging}, Temp=${thermal.batteryTempCelsius}C)")
                    appendLine("Thermal Status: ${thermal.thermalStatusCode} (${thermal.thermalLabelAr})")
                    appendLine("Guard Enabled=${settings.thermalSafeGuardEnabled}, ChargingOnly=${settings.heavyExportChargingOnly}")
                    appendLine()
                    appendLine("[Security & Vault Status]")
                    appendLine("Vault .nomedia Active: ${vaultEngine.hasNoMediaProtection()}")
                    appendLine("Biometric Status: ${vaultEngine.checkBiometricAvailability().name}")
                    appendLine("Vault PIN Configured: ${settings.vaultPinHash.isNotBlank()}")
                    appendLine("Floating Mini-Toolbox Enabled: ${settings.floatingToolboxEnabled}")
                    appendLine()
                    appendLine("[Storage Summary]")
                    appendLine("General Cache: ${FormatUtils.formatBytes(breakdown.generalCacheBytes)}")
                    appendLine("720p Proxy Cache: ${FormatUtils.formatBytes(breakdown.proxyVideosBytes)}")
                    appendLine("Staging/ZIP Cache: ${FormatUtils.formatBytes(breakdown.stagingAndZipBytes)}")
                    appendLine("Protected Vault: ${FormatUtils.formatBytes(breakdown.protectedVaultBytes)}")
                    appendLine("Room DB Size: ${FormatUtils.formatBytes(breakdown.protectedDatabaseBytes)}")
                    appendLine()
                    appendLine("[Hardware Video Codecs (${codecs.size})]")
                    codecs.take(16).forEach { codec ->
                        appendLine("- ${codec.codecName} | ${codec.mimeType} | hw=${codec.isHardwareAccelerated} | max=${codec.maxWidth}x${codec.maxHeight} | 1080p=${codec.maxFpsAt1080p}fps")
                    }
                    appendLine()
                    appendLine("[Recent Room Task Logs (${recentLogs.size})]")
                    recentLogs.forEach { log ->
                        appendLine("- [${log.status}] ${log.taskType}: ${log.title} -> ${log.detail}")
                    }
                }

                val dir = File(appContext.cacheDir, "diagnostics").apply { mkdirs() }
                val fileName = "Vidyohatek_Diagnostics_${System.currentTimeMillis()}.txt"
                val outFile = File(dir, fileName)
                outFile.writeText(report, Charsets.UTF_8)

                val shareUri = runCatching {
                    FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", outFile)
                }.getOrElse { Uri.fromFile(outFile) }

                val downloadsUri = if (alsoSaveToDownloads) saveTextToDownloads(outFile, fileName) else null
                DiagnosticReportResult(
                    file = outFile,
                    shareUri = shareUri,
                    savedDownloadsUri = downloadsUri,
                    previewText = report
                )
            }
        }

    suspend fun exportFullBackupZip(destinationUri: Uri? = null): Result<BackupExportResult> =
        withContext(Dispatchers.IO) {
            runCatching {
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

                val shareUri = runCatching {
                    FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", outZip)
                }.getOrElse { Uri.fromFile(outZip) }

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
            runCatching {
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
                val targetHeader = zf.fileHeaders.firstOrNull {
                    File(it.fileName).name == BACKUP_JSON_ENTRY
                } ?: error("الملف لا يحتوي على بيانات فيديوهاتك ($BACKUP_JSON_ENTRY)")

                require(targetHeader.uncompressedSize <= MAX_BACKUP_JSON_BYTES) {
                    "حجم ملف النسخة الاحتياطية يتجاوز الحد الآمن"
                }

                val safeOut = File(extractDir, BACKUP_JSON_ENTRY).canonicalFile
                require(com.example.core.util.MediaCodecCompatUtils.isCanonicalChildOf(safeOut, extractDir)) {
                    "مسار غير صالح"
                }
                zf.extractFile(targetHeader, extractDir.absolutePath, BACKUP_JSON_ENTRY)

                val payload = json.decodeFromString<VidyohatekBackupPayload>(safeOut.readText(Charsets.UTF_8))
                restorePayloadIntoApp(payload)
            } finally {
                extractDir.deleteRecursively()
            }
        }

    private suspend fun restorePayloadIntoApp(payload: VidyohatekBackupPayload): BackupImportSummary {
        // Restore settings safely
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

        var templatesCount = 0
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

        var recipesCount = 0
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

        var scriptsCount = 0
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

        var metaCount = 0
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

        return BackupImportSummary(
            projectsRestored = projectsCount,
            templatesRestored = templatesCount,
            recipesRestored = recipesCount,
            scriptsRestored = scriptsCount,
            bookmarksAndTagsRestored = metaCount
        )
    }

    private fun saveTextToDownloads(sourceFile: File, fileName: String): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek/Diagnostics")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = appContext.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out -> sourceFile.inputStream().use { it.copyTo(out) } }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val dir = File(
                    appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
                    "Vidyohatek/Diagnostics"
                ).apply { mkdirs() }
                val dest = File(dir, File(fileName).name)
                sourceFile.copyTo(dest, overwrite = true)
                Uri.fromFile(dest)
            }
        }.getOrNull()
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

    private fun dirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }

    private fun deleteDirContentsKeepingRoot(dir: File): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.name == ".nomedia") return@forEach
            val sz = dirSize(child)
            if (child.deleteRecursively()) freed += sz
        }
        return freed
    }

    companion object {
        private const val BACKUP_JSON_ENTRY = "vidyohatek_backup.json"
        private const val MAX_BACKUP_JSON_BYTES = 25L * 1024L * 1024L
    }
}
