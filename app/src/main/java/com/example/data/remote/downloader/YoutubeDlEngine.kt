package com.example.data.remote.downloader

import android.content.Context
import com.example.core.util.rethrowIfCancellation
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.ExecutedDownloadOutput
import com.example.data.model.InspectedMedia
import com.example.data.model.PlaylistEntryItem
import com.example.data.model.VideoChapterItem
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

class YoutubeDlEngine(
    private val context: Context,
    private val networkClientProvider: NetworkClientProvider,
    hlsDashMuxerEngine: HlsDashMuxerEngine
) {
    private val parser = YoutubeDlInspectionParser(networkClientProvider)
    private val executor = YoutubeDlDownloadExecutor(context, networkClientProvider, hlsDashMuxerEngine, parser)

    @Volatile
    private var librariesReady = false

    fun ensureInitialized(): Boolean {
        if (librariesReady) return true
        return synchronized(this) {
            if (librariesReady) return@synchronized true
            val ok = runCatching {
                YoutubeDL.getInstance().init(context.applicationContext)
                FFmpeg.getInstance().init(context.applicationContext)
                true
            }.getOrDefault(false)
            librariesReady = ok
            ok
        }
    }

    suspend fun inspectUrl(
        rawUrl: String,
        settings: UserSettings,
        cookieHeader: String = "",
        extraReferer: String = ""
    ): Result<InspectedMedia> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanedInput = rawUrl.trim()
            require(cleanedInput.isNotBlank()) { "يرجى إدخال رابط صالح" }

            val resolved = networkClientProvider.resolveRedirects(cleanedInput, settings)
            val platform = NetworkClientProvider.detectPlatformName(resolved)
            val lower = resolved.lowercase(Locale.ROOT)

            val isRtsp = lower.startsWith("rtsp://") || lower.startsWith("rtmp://")
            val isM3u8 = lower.contains(".m3u8")
            val isMpd = lower.contains(".mpd")
            val isDirectExtension = YoutubeDlUrlAndNamingHelper.DIRECT_MEDIA_EXTENSIONS.any { ext ->
                lower.substringBefore('?').endsWith(".$ext")
            }

            if (isRtsp) return@runCatching YoutubeDlUrlAndNamingHelper.buildRtspLivePreview(cleanedInput, resolved, platform)

            if (isM3u8) {
                parser.inspectM3u8(cleanedInput, resolved, platform, settings, cookieHeader, extraReferer)
                    ?.let { return@runCatching it }
            }

            if (isDirectExtension && !isMpd) {
                return@runCatching YoutubeDlUrlAndNamingHelper.buildDirectFilePreview(
                    cleanedInput, resolved, platform, lower, parser, settings, cookieHeader, extraReferer
                )
            }

            if (!ensureInitialized()) throw IllegalStateException("تعذر تهيئة محرك yt-dlp المحلي على هذا الجهاز")

            val looksLikePlaylist = isPlaylistOrChannelUrl(resolved)
            var playlistEntries: List<PlaylistEntryItem> = emptyList()
            var playlistTitle = ""

            if (looksLikePlaylist) {
                val plReq = YoutubeDLRequest(resolved).apply {
                    addOption("--flat-playlist")
                    addOption("-J")
                    addOption("--no-warnings")
                    addOption("--playlist-end", "60")
                    parser.applyNetworkOptions(this, settings, cookieHeader, extraReferer)
                }
                val plResp = runCatching {
                    YoutubeDL.getInstance().execute(plReq, "pl_${System.currentTimeMillis()}", null)
                }.onFailure { it.rethrowIfCancellation() }.getOrNull()

                if (plResp != null && plResp.out.isNotBlank()) {
                    val plJson = runCatching { JSONObject(plResp.out) }.getOrNull()
                    if (plJson != null) {
                        playlistTitle = plJson.optString("title")
                        playlistEntries = parser.parsePlaylistEntries(plJson, resolved)
                    }
                }
            }

            val singleReq = YoutubeDLRequest(resolved).apply {
                addOption("--dump-single-json")
                addOption("--skip-download")
                addOption("--no-warnings")
                if (!looksLikePlaylist || "watch?" in lower) addOption("--no-playlist")
                else addOption("--playlist-items", "1")
                parser.applyNetworkOptions(this, settings, cookieHeader, extraReferer)
            }

            val singleResp = YoutubeDL.getInstance().execute(singleReq, "info_${System.currentTimeMillis()}", null)
            val json = JSONObject(singleResp.out.trim())
            val rootEntries = json.optJSONArray("entries")
            val primaryJson = if (rootEntries != null && rootEntries.length() > 0) {
                if (playlistEntries.isEmpty()) playlistEntries = parser.parsePlaylistEntries(json, resolved)
                rootEntries.optJSONObject(0) ?: json
            } else json

            val description = primaryJson.optString("description")
            InspectedMedia(
                originalUrl = cleanedInput,
                resolvedUrl = resolved,
                title = primaryJson.optString("title").ifBlank { playlistTitle }.ifBlank { "فيديو بدون عنوان" },
                uploader = primaryJson.optString("uploader").ifBlank { primaryJson.optString("channel").ifBlank { platform } },
                platform = platform,
                durationMs = (primaryJson.optDouble("duration", 0.0) * 1000.0).toLong().coerceAtLeast(0L),
                thumbnailUrl = primaryJson.optString("thumbnail"),
                description = description,
                extractedLinks = NetworkClientProvider.extractLinksFromText(description),
                qualities = parser.parseQualities(primaryJson),
                chapters = parseChaptersFromJson(primaryJson),
                subtitles = parser.parseSubtitles(primaryJson),
                playlistEntries = playlistEntries,
                isLiveStream = primaryJson.optBoolean("is_live", false),
                isDirectFile = false,
                isHlsOrDash = isMpd || isM3u8
            )
        }.onFailure { it.rethrowIfCancellation() }
    }

    suspend fun inspectPlaylistEntriesOnly(
        playlistUrl: String,
        settings: UserSettings
    ): Result<Pair<String, List<PlaylistEntryItem>>> = withContext(Dispatchers.IO) {
        runCatching {
            val resolved = networkClientProvider.resolveRedirects(playlistUrl.trim(), settings)
            if (!ensureInitialized()) throw IllegalStateException("محرك yt-dlp غير جاهز")
            val req = YoutubeDLRequest(resolved).apply {
                addOption("--flat-playlist")
                addOption("-J")
                addOption("--no-warnings")
                addOption("--playlist-end", "80")
                parser.applyNetworkOptions(this, settings, "", "")
            }
            val resp = YoutubeDL.getInstance().execute(req, "watch_${System.currentTimeMillis()}", null)
            val json = JSONObject(resp.out.trim())
            val title = json.optString("title").ifBlank { "قائمة متابعة" }
            title to parser.parsePlaylistEntries(json, resolved)
        }.onFailure { it.rethrowIfCancellation() }
    }

    suspend fun executeDownload(
        spec: DownloadRequestSpec,
        settings: UserSettings,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): Result<ExecutedDownloadOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedUrl = spec.resolvedUrl.ifBlank { networkClientProvider.resolveRedirects(spec.sourceUrl, settings) }
            val platform = spec.platform.ifBlank { NetworkClientProvider.detectPlatformName(resolvedUrl) }
            val workDir = File(context.cacheDir, "dl_work_${processId}_${System.currentTimeMillis()}").apply { mkdirs() }

            try {
                val baseTitle = sanitizeFileName(spec.title.ifBlank { "vidyohatek_${System.currentTimeMillis()}" })
                val qualityTag = spec.selectedFormatId.ifBlank { spec.mode.shortAr }
                val templatedBase = sanitizeFileName(
                    formatOutputName(settings.dlNamingTemplate, baseTitle, qualityTag, spec.uploader.ifBlank { platform }, spec.seriesIndex)
                )
                val lowerUrl = resolvedUrl.lowercase(Locale.ROOT)
                val targetFolderName = if (settings.dlOrganizeBySourceFolder) platform else ""

                if (spec.mode == DownloadMode.SUBTITLES_ONLY) {
                    val info = inspectUrl(resolvedUrl, settings, spec.cookieHeader, spec.customReferer).getOrThrow()
                    val filteredTracks = if (spec.downloadAllSubtitles || spec.selectedSubtitleLangs.isEmpty()) info.subtitles
                    else info.subtitles.filter { it.langCode in spec.selectedSubtitleLangs }
                    val srtFiles = SubtitleConverter.downloadAndConvertTracksToSrt(
                        filteredTracks, workDir, templatedBase, networkClientProvider, settings
                    )
                    if (srtFiles.isEmpty()) throw IllegalStateException("لم يتم العثور على ملفات ترجمة قابلة للتنزيل")
                    val savedSubUris = srtFiles.mapNotNull { file ->
                        executor.saveOutputFile(file, file.name, "application/x-subrip", false, targetFolderName, settings)
                    }
                    return@runCatching ExecutedDownloadOutput(
                        primaryLocalUri = savedSubUris.first(),
                        subtitleUris = savedSubUris,
                        totalBytes = srtFiles.sumOf { it.length() },
                        finalFileName = srtFiles.first().name
                    )
                }

                if (spec.mode == DownloadMode.LIVE_RECORD) {
                    return@runCatching executor.executeLiveRecord(
                        resolvedUrl, workDir, templatedBase, spec, settings, targetFolderName, isCancelled, onProgress
                    )
                }

                val isDirectFile = spec.selectedFormatId == "direct_http" ||
                    (YoutubeDlUrlAndNamingHelper.DIRECT_MEDIA_EXTENSIONS.any { lowerUrl.substringBefore('?').endsWith(".$it") } &&
                        spec.clipStartSec == null && !spec.splitByChapters && spec.mode != DownloadMode.AUDIO_ONLY)

                if (isDirectFile) {
                    return@runCatching executor.executeDirectByteRange(
                        resolvedUrl, templatedBase, spec, settings, targetFolderName, isCancelled, onProgress
                    )
                }

                if (spec.selectedFormatId.startsWith("dash_mux|")) {
                    executor.executeDashMux(workDir, templatedBase, spec, settings, targetFolderName, isCancelled, onProgress)
                        ?.let { return@runCatching it }
                }

                if (lowerUrl.contains(".m3u8") && spec.clipStartSec == null && !spec.splitByChapters && spec.mode != DownloadMode.AUDIO_ONLY) {
                    executor.executeHlsVod(resolvedUrl, workDir, templatedBase, spec, settings, targetFolderName, isCancelled, onProgress)
                        ?.let { return@runCatching it }
                }

                if (!ensureInitialized()) throw IllegalStateException("محرك التنزيل المتقدم غير مهيأ على الجهاز")
                executor.executeYtDlpAndSave(
                    resolvedUrl, workDir, templatedBase, spec, settings, targetFolderName, processId, isCancelled, onProgress
                )
            } finally {
                workDir.deleteRecursively()
            }
        }.onFailure { it.rethrowIfCancellation() }
    }

    fun cancelProcess(processId: String) { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }

    companion object {
        fun isPlaylistOrChannelUrl(url: String): Boolean = YoutubeDlUrlAndNamingHelper.isPlaylistOrChannelUrl(url)
        fun formatOutputName(template: String, title: String, quality: String, uploader: String, seriesIndex: Int?): String =
            YoutubeDlUrlAndNamingHelper.formatOutputName(template, title, quality, uploader, seriesIndex)
        fun sanitizeFileName(raw: String): String = YoutubeDlUrlAndNamingHelper.sanitizeFileName(raw)
        fun parseChaptersFromJson(json: JSONObject): List<VideoChapterItem> = YoutubeDlUrlAndNamingHelper.parseChaptersFromJson(json)
    }
}
