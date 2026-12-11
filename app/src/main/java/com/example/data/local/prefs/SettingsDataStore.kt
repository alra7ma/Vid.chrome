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
import com.example.ui.theme.AppThemeMode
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
    val dlScheduleDelayMinutes: Int = 0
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
            dlScheduleDelayMinutes = prefs[Keys.DL_SCHEDULE_DELAY_MIN] ?: 0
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
}
