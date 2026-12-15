package com.example.feature.downloader

import androidx.compose.runtime.Immutable
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.InspectedMedia

@Immutable
data class DownloaderUiState(
    val urlInput: String = "",
    val selectedTab: Int = 0,
    val isInspecting: Boolean = false,
    val inspectedMedia: InspectedMedia? = null,
    val selectedMode: DownloadMode = DownloadMode.EDITOR_READY,
    val selectedFormatId: String = "",
    val selectedAudioFormat: AudioTargetFormat = AudioTargetFormat.M4A,
    val clipStartInput: String = "",
    val clipEndInput: String = "",
    val downloadAllSubtitles: Boolean = false,
    val selectedSubtitleLangs: Set<String> = emptySet(),
    val batchImportedUrls: List<String> = emptyList(),
    val downloads: List<DownloadHistoryEntity> = emptyList(),
    val clipboardLinks: List<ClipboardLinkEntity> = emptyList(),
    val playlistWatches: List<PlaylistWatchEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val duplicateExistingItem: DownloadHistoryEntity? = null,
    val duplicatePendingSpec: DownloadRequestSpec? = null,
    val statusMessage: String? = null
)

internal data class DownloaderFormState(
    val urlInput: String = "",
    val selectedTab: Int = 0,
    val isInspecting: Boolean = false,
    val inspectedMedia: InspectedMedia? = null,
    val selectedMode: DownloadMode = DownloadMode.EDITOR_READY,
    val selectedFormatId: String = "",
    val selectedAudioFormat: AudioTargetFormat = AudioTargetFormat.M4A,
    val clipStartInput: String = "",
    val clipEndInput: String = "",
    val downloadAllSubtitles: Boolean = false,
    val selectedSubtitleLangs: Set<String> = emptySet(),
    val batchImportedUrls: List<String> = emptyList(),
    val duplicateExistingItem: DownloadHistoryEntity? = null,
    val duplicatePendingSpec: DownloadRequestSpec? = null,
    val statusMessage: String? = null
)
