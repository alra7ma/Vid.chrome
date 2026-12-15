package com.example.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "vidyohatek_settings")

data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val useDynamicColors: Boolean = false,
    val saveFolderUri: String = "",
    val saveFolderLabel: String = "مجلد التنزيلات الافتراضي",
    val largeFileThresholdMb: Int = 100,
    val dHashSensitivity: Int = 10, // Hamming distance out of 64 bits
    val gridColumns: Int = 2,
    val lastDuplicateScanAt: Long = 0L,
    // Stage 3: Super Downloader Network & Organization Settings
    val dlWifiOnly: Boolean = false,
    val dlMaxConcurrent: Int = 2,
    val dlSpeedLimitKbps: Int = 0, // 0 = Unlimited
    val dlUseDoh: Boolean = false,
    val dlProxyUrl: String = "",
    val dlCustomUserAgent: String = "",
    val dlCustomReferer: String = "",
    val dlEditorReadyMode: Boolean = true,
    val dlNamingTemplate: String = "{title}_{quality}",
    val dlOrganizeBySourceFolder: Boolean = true,
    val dlScheduleDelayMinutes: Int = 0,
    // Stage 9: Video Live Wallpaper Service Settings
    val liveWallpaperUri: String = "",
    val liveWallpaperMuted: Boolean = true,
    // Stage 11: Security, Guard, Overlay & Preferences
    val appLanguageCode: String = "ar",
    val useLtrTechnicalNumbers: Boolean = true,
    val defaultExportCodec: String = "H264", // H264, HEVC
    val defaultExportResolution: String = "1080p", // 720p, 1080p, 4K
    val defaultExportFps: Int = 30,
    val thermalSafeGuardEnabled: Boolean = true,
    val heavyExportChargingOnly: Boolean = false,
    val floatingToolboxEnabled: Boolean = false,
    val vaultUseBiometric: Boolean = true,
    val vaultPinSalt: String = "",
    val vaultPinHash: String = ""
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SAVE_FOLDER_URI = stringPreferencesKey("save_folder_uri")
        val SAVE_FOLDER_LABEL = stringPreferencesKey("save_folder_label")
        val LARGE_FILE_THRESHOLD_MB = intPreferencesKey("large_file_threshold_mb")
        val DHASH_SENSITIVITY = intPreferencesKey("dhash_sensitivity")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val LAST_DUPLICATE_SCAN_AT = longPreferencesKey("last_duplicate_scan_at")

        val DL_WIFI_ONLY = booleanPreferencesKey("dl_wifi_only")
        val DL_MAX_CONCURRENT = intPreferencesKey("dl_max_concurrent")
        val DL_SPEED_LIMIT_KBPS = intPreferencesKey("dl_speed_limit_kbps")
        val DL_USE_DOH = booleanPreferencesKey("dl_use_doh")
        val DL_PROXY_URL = stringPreferencesKey("dl_proxy_url")
        val DL_USER_AGENT = stringPreferencesKey("dl_user_agent")
        val DL_REFERER = stringPreferencesKey("dl_referer")
        val DL_EDITOR_READY = booleanPreferencesKey("dl_editor_ready")
        val DL_NAMING_TEMPLATE = stringPreferencesKey("dl_naming_template")
        val DL_ORGANIZE_FOLDERS = booleanPreferencesKey("dl_organize_folders")
        val DL_SCHEDULE_DELAY_MIN = intPreferencesKey("dl_schedule_delay_min")
        val LIVE_WALLPAPER_URI = stringPreferencesKey("live_wallpaper_uri")
        val LIVE_WALLPAPER_MUTED = booleanPreferencesKey("live_wallpaper_muted")

        val APP_LANGUAGE_CODE = stringPreferencesKey("app_language_code")
        val USE_LTR_NUMBERS = booleanPreferencesKey("use_ltr_numbers")
        val DEFAULT_EXPORT_CODEC = stringPreferencesKey("default_export_codec")
        val DEFAULT_EXPORT_RES = stringPreferencesKey("default_export_res")
        val DEFAULT_EXPORT_FPS = intPreferencesKey("default_export_fps")
        val THERMAL_SAFE_GUARD = booleanPreferencesKey("thermal_safe_guard")
        val CHARGING_ONLY_HEAVY = booleanPreferencesKey("charging_only_heavy")
        val FLOATING_TOOLBOX_ENABLED = booleanPreferencesKey("floating_toolbox_enabled")
        val VAULT_USE_BIOMETRIC = booleanPreferencesKey("vault_use_biometric")
        val VAULT_PIN_SALT = stringPreferencesKey("vault_pin_salt")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.DARK)
        UserSettings(
            themeMode = theme,
            useDynamicColors = prefs[Keys.DYNAMIC_COLOR] ?: false,
            saveFolderUri = prefs[Keys.SAVE_FOLDER_URI] ?: "",
            saveFolderLabel = prefs[Keys.SAVE_FOLDER_LABEL] ?: "مجلد التنزيلات الافتراضي",
            largeFileThresholdMb = prefs[Keys.LARGE_FILE_THRESHOLD_MB] ?: 100,
            dHashSensitivity = prefs[Keys.DHASH_SENSITIVITY] ?: 10,
            gridColumns = prefs[Keys.GRID_COLUMNS] ?: 2,
            lastDuplicateScanAt = prefs[Keys.LAST_DUPLICATE_SCAN_AT] ?: 0L,
            dlWifiOnly = prefs[Keys.DL_WIFI_ONLY] ?: false,
            dlMaxConcurrent = prefs[Keys.DL_MAX_CONCURRENT] ?: 2,
            dlSpeedLimitKbps = prefs[Keys.DL_SPEED_LIMIT_KBPS] ?: 0,
            dlUseDoh = prefs[Keys.DL_USE_DOH] ?: false,
            dlProxyUrl = prefs[Keys.DL_PROXY_URL] ?: "",
            dlCustomUserAgent = prefs[Keys.DL_USER_AGENT] ?: "",
            dlCustomReferer = prefs[Keys.DL_REFERER] ?: "",
            dlEditorReadyMode = prefs[Keys.DL_EDITOR_READY] ?: true,
            dlNamingTemplate = prefs[Keys.DL_NAMING_TEMPLATE] ?: "{title}_{quality}",
            dlOrganizeBySourceFolder = prefs[Keys.DL_ORGANIZE_FOLDERS] ?: true,
            dlScheduleDelayMinutes = prefs[Keys.DL_SCHEDULE_DELAY_MIN] ?: 0,
            liveWallpaperUri = prefs[Keys.LIVE_WALLPAPER_URI] ?: "",
            liveWallpaperMuted = prefs[Keys.LIVE_WALLPAPER_MUTED] ?: true,
            appLanguageCode = prefs[Keys.APP_LANGUAGE_CODE] ?: "ar",
            useLtrTechnicalNumbers = prefs[Keys.USE_LTR_NUMBERS] ?: true,
            defaultExportCodec = prefs[Keys.DEFAULT_EXPORT_CODEC] ?: "H264",
            defaultExportResolution = prefs[Keys.DEFAULT_EXPORT_RES] ?: "1080p",
            defaultExportFps = prefs[Keys.DEFAULT_EXPORT_FPS] ?: 30,
            thermalSafeGuardEnabled = prefs[Keys.THERMAL_SAFE_GUARD] ?: true,
            heavyExportChargingOnly = prefs[Keys.CHARGING_ONLY_HEAVY] ?: false,
            floatingToolboxEnabled = prefs[Keys.FLOATING_TOOLBOX_ENABLED] ?: false,
            vaultUseBiometric = prefs[Keys.VAULT_USE_BIOMETRIC] ?: true,
            vaultPinSalt = prefs[Keys.VAULT_PIN_SALT] ?: "",
            vaultPinHash = prefs[Keys.VAULT_PIN_HASH] ?: ""
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColors(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setSaveFolder(uri: String, label: String) {
        context.dataStore.edit {
            it[Keys.SAVE_FOLDER_URI] = uri
            it[Keys.SAVE_FOLDER_LABEL] = label
        }
    }

    suspend fun setLargeFileThresholdMb(mb: Int) {
        context.dataStore.edit { it[Keys.LARGE_FILE_THRESHOLD_MB] = mb.coerceIn(25, 2000) }
    }

    suspend fun setDHashSensitivity(maxHamming: Int) {
        context.dataStore.edit { it[Keys.DHASH_SENSITIVITY] = maxHamming.coerceIn(2, 18) }
    }

    suspend fun setGridColumns(columns: Int) {
        context.dataStore.edit { it[Keys.GRID_COLUMNS] = columns.coerceIn(1, 3) }
    }

    suspend fun updateLastDuplicateScanAt(timestamp: Long) {
        context.dataStore.edit { it[Keys.LAST_DUPLICATE_SCAN_AT] = timestamp }
    }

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
    ) {
        context.dataStore.edit { prefs ->
            wifiOnly?.let { prefs[Keys.DL_WIFI_ONLY] = it }
            maxConcurrent?.let { prefs[Keys.DL_MAX_CONCURRENT] = it.coerceIn(1, 4) }
            speedLimitKbps?.let { prefs[Keys.DL_SPEED_LIMIT_KBPS] = it.coerceAtLeast(0) }
            useDoh?.let { prefs[Keys.DL_USE_DOH] = it }
            proxyUrl?.let { prefs[Keys.DL_PROXY_URL] = it.trim() }
            customUserAgent?.let { prefs[Keys.DL_USER_AGENT] = it.trim() }
            customReferer?.let { prefs[Keys.DL_REFERER] = it.trim() }
            editorReadyMode?.let { prefs[Keys.DL_EDITOR_READY] = it }
            namingTemplate?.let { prefs[Keys.DL_NAMING_TEMPLATE] = it.ifBlank { "{title}_{quality}" } }
            organizeBySourceFolder?.let { prefs[Keys.DL_ORGANIZE_FOLDERS] = it }
            scheduleDelayMinutes?.let { prefs[Keys.DL_SCHEDULE_DELAY_MIN] = it.coerceAtLeast(0) }
        }
    }

    suspend fun setLiveWallpaperConfig(uriString: String, muted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LIVE_WALLPAPER_URI] = uriString
            prefs[Keys.LIVE_WALLPAPER_MUTED] = muted
        }
    }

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
    ) {
        context.dataStore.edit { prefs ->
            appLanguageCode?.let { prefs[Keys.APP_LANGUAGE_CODE] = it }
            useLtrTechnicalNumbers?.let { prefs[Keys.USE_LTR_NUMBERS] = it }
            defaultExportCodec?.let { prefs[Keys.DEFAULT_EXPORT_CODEC] = it }
            defaultExportResolution?.let { prefs[Keys.DEFAULT_EXPORT_RES] = it }
            defaultExportFps?.let { prefs[Keys.DEFAULT_EXPORT_FPS] = it.coerceIn(24, 60) }
            thermalSafeGuardEnabled?.let { prefs[Keys.THERMAL_SAFE_GUARD] = it }
            heavyExportChargingOnly?.let { prefs[Keys.CHARGING_ONLY_HEAVY] = it }
            floatingToolboxEnabled?.let { prefs[Keys.FLOATING_TOOLBOX_ENABLED] = it }
            vaultUseBiometric?.let { prefs[Keys.VAULT_USE_BIOMETRIC] = it }
        }
    }

    suspend fun setVaultPinCredential(salt: String, hash: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.VAULT_PIN_SALT] = salt
            prefs[Keys.VAULT_PIN_HASH] = hash
        }
    }

    suspend fun clearVaultPinCredential() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.VAULT_PIN_SALT)
            prefs.remove(Keys.VAULT_PIN_HASH)
        }
    }
}
