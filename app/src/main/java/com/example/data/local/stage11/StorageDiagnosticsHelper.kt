package com.example.data.local.stage11

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.util.FormatUtils
import com.example.core.util.suspendRunCatching
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.model.DiagnosticReportResult
import com.example.data.model.StorageCleanerBreakdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class StorageDiagnosticsHelper(
    private val appContext: Context,
    private val database: VidyohatekDatabase,
    private val settingsDataStore: SettingsDataStore,
    private val codecInspector: HardwareCodecInspector,
    private val thermalGuard: ThermalAndBatteryGuard,
    private val vaultEngine: PrivateVaultEngine
) {
    private val excludedCacheNames = setOf(
        "proxy_videos", "proxies", "vault_playback", "encrypted_zips",
        "staged_downloads", "wifi_uploads", "remote_downloads", "editor_temp",
        "image_manager_disk_cache", "diagnostics", "backups"
    )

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

        val proxyBytes = proxyDirs.sumOf { dirSize(it) }
        val stagingBytes = stagingDirs.sumOf { dirSize(it) } +
            (appContext.cacheDir.listFiles()?.filter { it.name.startsWith("zip_staging_") }?.sumOf { dirSize(it) } ?: 0L)

        val generalBytes = appContext.cacheDir.listFiles()
            ?.filter { it.name !in excludedCacheNames && !it.name.startsWith("zip_staging_") }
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
            appContext.cacheDir.listFiles()
                ?.filter { it.name !in excludedCacheNames && !it.name.startsWith("zip_staging_") }
                ?.forEach { item ->
                    val sz = dirSize(item)
                    if (item.deleteRecursively()) freed += sz
                }
        }
        freed
    }

    suspend fun generateDiagnosticReport(alsoSaveToDownloads: Boolean = true): Result<DiagnosticReportResult> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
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

                val shareUri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", outFile)

                val downloadsUri = if (alsoSaveToDownloads) saveTextToDownloads(outFile, fileName) else null
                DiagnosticReportResult(
                    file = outFile,
                    shareUri = shareUri,
                    savedDownloadsUri = downloadsUri,
                    previewText = report
                )
            }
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
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    } ?: error("تعذر فتح مخرج التنزيلات")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    uri
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                val extDownloads = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                val dir = if (extDownloads != null) {
                    File(extDownloads, "Vidyohatek/Diagnostics")
                } else {
                    File(appContext.filesDir, "exports/Diagnostics")
                }.apply { mkdirs() }
                val dest = File(dir, File(fileName).name)
                sourceFile.copyTo(dest, overwrite = true)
                FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", dest)
            }
        }.getOrNull()
    }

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
}
