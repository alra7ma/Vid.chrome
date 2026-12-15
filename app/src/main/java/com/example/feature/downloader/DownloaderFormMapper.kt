package com.example.feature.downloader

import androidx.lifecycle.SavedStateHandle
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.VideoChapterItem

internal object DownloaderFormMapper {
    private const val KEY_URL = "dl_url"
    private const val KEY_TAB = "dl_tab"
    private const val KEY_MODE = "dl_mode"
    private const val KEY_AUDIO_FMT = "dl_audio_fmt"
    private const val KEY_CLIP_START = "dl_clip_start"
    private const val KEY_CLIP_END = "dl_clip_end"

    fun restore(handle: SavedStateHandle): DownloaderFormState {
        val mode = handle.get<String>(KEY_MODE)?.let { name ->
            DownloadMode.entries.firstOrNull { it.name == name }
        } ?: DownloadMode.EDITOR_READY
        val audioFmt = handle.get<String>(KEY_AUDIO_FMT)?.let { name ->
            AudioTargetFormat.entries.firstOrNull { it.name == name }
        } ?: AudioTargetFormat.M4A
        return DownloaderFormState(
            urlInput = handle[KEY_URL] ?: "",
            selectedTab = (handle[KEY_TAB] ?: 0).coerceIn(0, 3),
            selectedMode = mode,
            selectedAudioFormat = audioFmt,
            clipStartInput = handle[KEY_CLIP_START] ?: "",
            clipEndInput = handle[KEY_CLIP_END] ?: ""
        )
    }

    fun persist(handle: SavedStateHandle, state: DownloaderFormState) {
        handle[KEY_URL] = state.urlInput
        handle[KEY_TAB] = state.selectedTab
        handle[KEY_MODE] = state.selectedMode.name
        handle[KEY_AUDIO_FMT] = state.selectedAudioFormat.name
        handle[KEY_CLIP_START] = state.clipStartInput
        handle[KEY_CLIP_END] = state.clipEndInput
    }

    fun buildCurrentSpec(
        state: DownloaderUiState,
        rawUrl: String,
        allowDuplicate: Boolean
    ): DownloadRequestSpec {
        val media = state.inspectedMedia
        return DownloadRequestSpec(
            sourceUrl = rawUrl,
            resolvedUrl = media?.resolvedUrl.orEmpty(),
            title = media?.title.orEmpty(),
            uploader = media?.uploader.orEmpty(),
            platform = media?.platform.orEmpty(),
            thumbnailUrl = media?.thumbnailUrl.orEmpty(),
            durationMs = media?.durationMs ?: 0L,
            mode = state.selectedMode,
            selectedFormatId = state.selectedFormatId,
            audioFormat = state.selectedAudioFormat,
            clipStartSec = state.clipStartInput.trim().toIntOrNull(),
            clipEndSec = state.clipEndInput.trim().toIntOrNull(),
            splitByChapters = false,
            downloadAllSubtitles = state.downloadAllSubtitles,
            selectedSubtitleLangs = state.selectedSubtitleLangs.toList(),
            allowDuplicate = allowDuplicate
        )
    }

    fun buildChapterSpec(
        form: DownloaderFormState,
        chapter: VideoChapterItem
    ): DownloadRequestSpec? {
        val media = form.inspectedMedia ?: return null
        return DownloadRequestSpec(
            sourceUrl = media.originalUrl,
            resolvedUrl = media.resolvedUrl,
            title = "${media.title} - ${chapter.title}",
            uploader = media.uploader,
            platform = media.platform,
            thumbnailUrl = media.thumbnailUrl,
            durationMs = ((chapter.endSec - chapter.startSec) * 1000.0).toLong(),
            mode = form.selectedMode,
            selectedFormatId = form.selectedFormatId,
            audioFormat = form.selectedAudioFormat,
            clipStartSec = chapter.startSec.toInt(),
            clipEndSec = chapter.endSec.toInt(),
            allowDuplicate = true
        )
    }
}
