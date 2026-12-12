package com.example.data.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.prefs.UserSettings
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Locale

data class ExecutedDownloadOutput(
    val primaryLocalUri: String,
    val subtitleUris: List<String> = emptyList(),
    val extraPartUris: List<String> = emptyList(),
    val totalBytes: Long = 0L,
    val finalFileName: String = ""
)

class YoutubeDlEngine(
    private val context: Context,
    private val networkClientProvider: NetworkClientProvider,
    private val hlsDashMuxerEngine: HlsDashMuxerEngine
) {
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
            val isDirectExtension = DIRECT_MEDIA_EXTENSIONS.any { ext ->
                lower.substringBefore('?').endsWith(".$ext")
            }

            if (isRtsp) {
                return@runCatching InspectedMedia(
                    originalUrl = cleanedInput,
                    resolvedUrl = resolved,
                    title = "بث مباشر ($platform)",
                    uploader = platform,
                    platform = platform,
                    durationMs = 0L,
                    thumbnailUrl = "",
                    description = "بث شبكة مباشر RTSP/RTMP جاهز للتسجيل",
                    extractedLinks = emptyList(),
                    qualities = listOf(
                        DownloadQualityOption(
                            formatId = "live_record",
                            label = "تسجيل البث المباشر إلى MP4",
                            ext = "mp4",
                            vcodec = "h264",
                            acodec = "aac",
                            width = 1280,
                            height = 720,
                            fps = 30f,
                            fileSizeBytes = 0L,
                            isEditorReady = true,
                            isAudioOnly = false,
                            directUrl = resolved
                        )
                    ),
                    chapters = emptyList(),
                    subtitles = emptyList(),
                    playlistEntries = emptyList(),
                    isLiveStream = true,
                    isDirectFile = false,
                    isHlsOrDash = false
                )
            }

            if (isM3u8) {
                val hlsPreview = inspectM3u8(cleanedInput, resolved, platform, settings, cookieHeader, extraReferer)
                if (hlsPreview != null) return@runCatching hlsPreview
            }

            if (isDirectExtension && !isMpd) {
                val directSize = probeDirectContentLength(resolved, settings, cookieHeader, extraReferer)
                val guessedName = Uri.parse(resolved).lastPathSegment
                    ?.substringBefore('?')
                    ?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() }
                    ?: "فيديو_مباشر_${System.currentTimeMillis()}"
                val ext = lower.substringBefore('?').substringAfterLast('.', "mp4")
                val audioOnly = ext in listOf("mp3", "m4a", "opus", "aac", "ogg", "wav", "flac")
                return@runCatching InspectedMedia(
                    originalUrl = cleanedInput,
                    resolvedUrl = resolved,
                    title = guessedName,
                    uploader = platform,
                    platform = platform,
                    durationMs = 0L,
                    thumbnailUrl = "",
                    description = "رابط وسائط مباشر يدعم الاستئناف عبر Byte-Range",
                    extractedLinks = emptyList(),
                    qualities = listOf(
                        DownloadQualityOption(
                            formatId = "direct_http",
                            label = "تحميل مباشر (${ext.uppercase(Locale.ROOT)})",
                            ext = ext,
                            vcodec = if (audioOnly) "none" else "h264",
                            acodec = "aac",
                            width = if (audioOnly) 0 else 1920,
                            height = if (audioOnly) 0 else 1080,
                            fps = 30f,
                            fileSizeBytes = directSize,
                            isEditorReady = ext == "mp4",
                            isAudioOnly = audioOnly,
                            directUrl = resolved
                        )
                    ),
                    chapters = emptyList(),
                    subtitles = emptyList(),
                    playlistEntries = emptyList(),
                    isLiveStream = false,
                    isDirectFile = true,
                    isHlsOrDash = false
                )
            }

            if (!ensureInitialized()) {
                throw IllegalStateException("تعذر تهيئة محرك yt-dlp المحلي على هذا الجهاز")
            }

            val looksLikePlaylist = isPlaylistOrChannelUrl(resolved)
            var playlistEntries: List<PlaylistEntryItem> = emptyList()
            var playlistTitle = ""

            if (looksLikePlaylist) {
                val plReq = YoutubeDLRequest(resolved).apply {
                    addOption("--flat-playlist")
                    addOption("-J")
                    addOption("--no-warnings")
                    addOption("--playlist-end", "60")
                    applyNetworkOptions(this, settings, cookieHeader, extraReferer)
                }
                val plResp = runCatching {
                    YoutubeDL.getInstance().execute(plReq, "pl_${System.currentTimeMillis()}", null)
                }.getOrNull()

                if (plResp != null && plResp.out.isNotBlank()) {
                    val plJson = runCatching { JSONObject(plResp.out) }.getOrNull()
                    if (plJson != null) {
                        playlistTitle = plJson.optString("title")
                        playlistEntries = parsePlaylistEntries(plJson, resolved)
                    }
                }
            }

            val singleReq = YoutubeDLRequest(resolved).apply {
                addOption("--dump-single-json")
                addOption("--skip-download")
                addOption("--no-warnings")
                if (!looksLikePlaylist || "watch?" in lower) {
                    addOption("--no-playlist")
                } else {
                    addOption("--playlist-items", "1")
                }
                applyNetworkOptions(this, settings, cookieHeader, extraReferer)
            }

            val singleResp = YoutubeDL.getInstance().execute(singleReq, "info_${System.currentTimeMillis()}", null)
            val json = JSONObject(singleResp.out.trim())

            // If a single JSON turned out to be a playlist wrapper (e.g. a playlist URL without list= query)
            val rootEntries = json.optJSONArray("entries")
            val primaryJson = if (rootEntries != null && rootEntries.length() > 0) {
                if (playlistEntries.isEmpty()) {
                    playlistEntries = parsePlaylistEntries(json, resolved)
                }
                rootEntries.optJSONObject(0) ?: json
            } else json

            val title = primaryJson.optString("title").ifBlank { playlistTitle }.ifBlank { "فيديو بدون عنوان" }
            val uploader = primaryJson.optString("uploader").ifBlank {
                primaryJson.optString("channel").ifBlank { platform }
            }
            val durationSec = primaryJson.optDouble("duration", 0.0)
            val thumbnailUrl = primaryJson.optString("thumbnail")
            val description = primaryJson.optString("description")
            val isLive = primaryJson.optBoolean("is_live", false)
            val extractedLinks = NetworkClientProvider.extractLinksFromText(description)

            val qualities = parseQualities(primaryJson)
            val chapters = parseChapters(primaryJson)
            val subtitles = parseSubtitles(primaryJson)

            InspectedMedia(
                originalUrl = cleanedInput,
                resolvedUrl = resolved,
                title = title,
                uploader = uploader,
                platform = platform,
                durationMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L),
                thumbnailUrl = thumbnailUrl,
                description = description,
                extractedLinks = extractedLinks,
                qualities = qualities,
                chapters = chapters,
                subtitles = subtitles,
                playlistEntries = playlistEntries,
                isLiveStream = isLive,
                isDirectFile = false,
                isHlsOrDash = isMpd || isM3u8
            )
        }
    }

    suspend fun inspectPlaylistEntriesOnly(
        playlistUrl: String,
        settings: UserSettings
    ): Result<Pair<String, List<PlaylistEntryItem>>> = withContext(Dispatchers.IO) {
        runCatching {
            val resolved = networkClientProvider.resolveRedirects(playlistUrl.trim(), settings)
            if (!ensureInitialized()) {
                throw IllegalStateException("محرك yt-dlp غير جاهز")
            }
            val req = YoutubeDLRequest(resolved).apply {
                addOption("--flat-playlist")
                addOption("-J")
                addOption("--no-warnings")
                addOption("--playlist-end", "80")
                applyNetworkOptions(this, settings, "", "")
            }
            val resp = YoutubeDL.getInstance().execute(req, "watch_${System.currentTimeMillis()}", null)
            val json = JSONObject(resp.out.trim())
            val title = json.optString("title").ifBlank { "قائمة متابعة" }
            val entries = parsePlaylistEntries(json, resolved)
            title to entries
        }
    }

    suspend fun executeDownload(
        spec: DownloadRequestSpec,
        settings: UserSettings,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): Result<ExecutedDownloadOutput> = withContext(Dispatchers.IO) {
        runCatching {
            val resolvedUrl = spec.resolvedUrl.ifBlank {
                networkClientProvider.resolveRedirects(spec.sourceUrl, settings)
            }
            val platform = spec.platform.ifBlank { NetworkClientProvider.detectPlatformName(resolvedUrl) }
            val workDir = File(context.cacheDir, "dl_work_${processId}_${System.currentTimeMillis()}").apply {
                mkdirs()
            }

            try {
                val baseTitle = sanitizeFileName(spec.title.ifBlank { "vidyohatek_${System.currentTimeMillis()}" })
                val qualityTag = spec.selectedFormatId.ifBlank { spec.mode.shortAr }
                val templatedBase = sanitizeFileName(
                    formatOutputName(
                        template = settings.dlNamingTemplate,
                        title = baseTitle,
                        quality = qualityTag,
                        uploader = spec.uploader.ifBlank { platform },
                        seriesIndex = spec.seriesIndex
                    )
                )

                val lowerUrl = resolvedUrl.lowercase(Locale.ROOT)
                val targetFolderName = if (settings.dlOrganizeBySourceFolder) platform else ""

                // Mode 1: Subtitles only batch download + clean VTT->SRT
                if (spec.mode == DownloadMode.SUBTITLES_ONLY) {
                    val info = inspectUrl(resolvedUrl, settings, spec.cookieHeader, spec.customReferer).getOrThrow()
                    val filteredTracks = if (spec.downloadAllSubtitles || spec.selectedSubtitleLangs.isEmpty()) {
                        info.subtitles
                    } else {
                        info.subtitles.filter { it.langCode in spec.selectedSubtitleLangs }
                    }
                    val srtFiles = SubtitleConverter.downloadAndConvertTracksToSrt(
                        tracks = filteredTracks,
                        outputDir = workDir,
                        baseName = templatedBase,
                        networkClientProvider = networkClientProvider,
                        settings = settings
                    )
                    if (srtFiles.isEmpty()) {
                        throw IllegalStateException("لم يتم العثور على ملفات ترجمة قابلة للتنزيل")
                    }
                    val savedSubUris = srtFiles.mapNotNull { file ->
                        saveOutputFile(file, file.name, "application/x-subrip", false, targetFolderName, settings)
                    }
                    return@runCatching ExecutedDownloadOutput(
                        primaryLocalUri = savedSubUris.first(),
                        subtitleUris = savedSubUris,
                        totalBytes = srtFiles.sumOf { it.length() },
                        finalFileName = srtFiles.first().name
                    )
                }

                // Mode 2: Live Stream Recorder (Live HLS / RTSP)
                if (spec.mode == DownloadMode.LIVE_RECORD) {
                    val outMp4 = File(workDir, "$templatedBase.mp4")
                    val recResult = hlsDashMuxerEngine.recordLiveStreamToMp4(
                        streamUrl = resolvedUrl,
                        outputMp4 = outMp4,
                        maxDurationSec = spec.liveDurationLimitSec,
                        settings = settings,
                        extraReferer = spec.customReferer,
                        cookieHeader = spec.cookieHeader,
                        isStopped = isCancelled,
                        onTick = { elapsedSec, capturedBytes ->
                            val pct = ((elapsedSec * 100) / spec.liveDurationLimitSec.coerceAtLeast(1)).coerceIn(1, 99)
                            val mb = String.format(Locale.US, "%.2f MB", capturedBytes / 1_048_576.0)
                            onProgress(pct, capturedBytes, 0L, mb, "${elapsedSec}s")
                        }
                    ).getOrThrow()
                    val uri = saveOutputFile(recResult, outMp4.name, "video/mp4", false, targetFolderName, settings)
                        ?: throw IllegalStateException("فشل حفظ تسجيل البث المباشر")
                    return@runCatching ExecutedDownloadOutput(
                        primaryLocalUri = uri,
                        totalBytes = recResult.length(),
                        finalFileName = outMp4.name
                    )
                }

                // Mode 3: Direct HTTP file with Byte-Range resume + size verification
                val isDirectFile = spec.selectedFormatId == "direct_http" ||
                    (DIRECT_MEDIA_EXTENSIONS.any { lowerUrl.substringBefore('?').endsWith(".$it") } &&
                        spec.clipStartSec == null && !spec.splitByChapters &&
                        spec.mode != DownloadMode.AUDIO_ONLY)

                if (isDirectFile) {
                    val ext = lowerUrl.substringBefore('?').substringAfterLast('.', "mp4")
                    val resumeDir = File(context.filesDir, "dl_resume").apply { mkdirs() }
                    val cacheTarget = File(resumeDir, "$templatedBase.$ext")
                    val res = networkClientProvider.downloadWithByteRangeResume(
                        url = resolvedUrl,
                        targetFile = cacheTarget,
                        settings = settings,
                        extraReferer = spec.customReferer,
                        cookieHeader = spec.cookieHeader,
                        isCancelled = isCancelled,
                        onProgress = { dl, total, bps ->
                            val pct = if (total > 0L) ((dl * 100) / total).toInt().coerceIn(0, 99) else 0
                            val speed = "${bps / 1024} KB/s"
                            val eta = if (bps > 0L && total > dl) "${(total - dl) / bps}s" else ""
                            onProgress(pct, dl, total, speed, eta)
                        }
                    )
                    if (!res.success) {
                        throw IllegalStateException(res.errorMessage ?: "فشل التحميل المباشر")
                    }
                    val isAudio = ext in listOf("mp3", "m4a", "opus", "aac", "ogg", "wav")
                    val mime = if (isAudio) "audio/$ext" else "video/$ext"
                    val uri = saveOutputFile(res.file, res.file.name, mime, isAudio, targetFolderName, settings)
                        ?: throw IllegalStateException("فشل حفظ الملف في المعرض")
                    res.file.delete()
                    return@runCatching ExecutedDownloadOutput(
                        primaryLocalUri = uri,
                        totalBytes = res.totalBytes,
                        finalFileName = res.file.name
                    )
                }

                // Mode 4: DASH separate streams merged locally via MediaMuxer without re-encoding
                if (spec.selectedFormatId.startsWith("dash_mux|")) {
                    val parts = spec.selectedFormatId.split("|")
                    val vUrl = parts.getOrNull(1).orEmpty()
                    val aUrl = parts.getOrNull(2).orEmpty()
                    if (vUrl.isNotBlank() && aUrl.isNotBlank()) {
                        val vTmp = File(workDir, "dash_v.mp4")
                        val aTmp = File(workDir, "dash_a.m4a")
                        val outMp4 = File(workDir, "$templatedBase.mp4")
                        val vRes = networkClientProvider.downloadWithByteRangeResume(
                            url = vUrl,
                            targetFile = vTmp,
                            settings = settings,
                            extraReferer = spec.customReferer,
                            cookieHeader = spec.cookieHeader,
                            isCancelled = isCancelled,
                            onProgress = { dl, total, bps ->
                                val pct = if (total > 0) ((dl * 60) / total).toInt() else 30
                                onProgress(pct.coerceIn(1, 60), dl, total, "${bps / 1024} KB/s", "")
                            }
                        )
                        if (!vRes.success) throw IllegalStateException(vRes.errorMessage ?: "فشل تنزيل مسار الفيديو")
                        val aRes = networkClientProvider.downloadWithByteRangeResume(
                            url = aUrl,
                            targetFile = aTmp,
                            settings = settings,
                            extraReferer = spec.customReferer,
                            cookieHeader = spec.cookieHeader,
                            isCancelled = isCancelled,
                            onProgress = { dl, total, bps ->
                                val pct = 60 + if (total > 0) ((dl * 30) / total).toInt() else 15
                                onProgress(pct.coerceIn(60, 90), vRes.totalBytes + dl, vRes.totalBytes + total, "${bps / 1024} KB/s", "")
                            }
                        )
                        if (!aRes.success) throw IllegalStateException(aRes.errorMessage ?: "فشل تنزيل مسار الصوت")
                        onProgress(95, vRes.totalBytes + aRes.totalBytes, vRes.totalBytes + aRes.totalBytes, "MediaMuxer", "دمج")
                        val muxOk = hlsDashMuxerEngine.muxDashTracksToMp4(vTmp, aTmp, outMp4)
                        if (muxOk && outMp4.exists() && outMp4.length() > 0L) {
                            val uri = saveOutputFile(outMp4, outMp4.name, "video/mp4", false, targetFolderName, settings)
                                ?: throw IllegalStateException("تعذر حفظ ملف MP4 المدمج")
                            return@runCatching ExecutedDownloadOutput(
                                primaryLocalUri = uri,
                                totalBytes = outMp4.length(),
                                finalFileName = outMp4.name
                            )
                        }
                    }
                }

                // Mode 5: Pure HLS (.m3u8) without clip/split/audio conversion -> internal HLS+AES-128+MediaMuxer
                if (lowerUrl.contains(".m3u8") && spec.clipStartSec == null && !spec.splitByChapters &&
                    spec.mode != DownloadMode.AUDIO_ONLY
                ) {
                    val outMp4 = File(workDir, "$templatedBase.mp4")
                    val hlsRes = hlsDashMuxerEngine.downloadHlsToMp4(
                        m3u8Url = resolvedUrl,
                        outputMp4 = outMp4,
                        settings = settings,
                        extraReferer = spec.customReferer,
                        cookieHeader = spec.cookieHeader,
                        isCancelled = isCancelled,
                        onProgress = { pct, bytes ->
                            onProgress(pct, bytes, 0L, "HLS", "")
                        }
                    )
                    if (hlsRes.isSuccess) {
                        val file = hlsRes.getOrThrow()
                        val uri = saveOutputFile(file, file.name, "video/mp4", false, targetFolderName, settings)
                            ?: throw IllegalStateException("فشل حفظ ملف HLS")
                        return@runCatching ExecutedDownloadOutput(
                            primaryLocalUri = uri,
                            totalBytes = file.length(),
                            finalFileName = file.name
                        )
                    }
                }

                // Mode 6: yt-dlp + FFmpeg powerhouse (Editor-Ready MP4, Audio-Only M4A/MP3/Opus, Clip Range, Split Chapters, Multi-Subs)
                if (!ensureInitialized()) {
                    throw IllegalStateException("محرك التنزيل المتقدم غير مهيأ على الجهاز")
                }

                val outPattern = if (spec.splitByChapters) {
                    File(workDir, "${templatedBase}_ch%(section_number)02d_%(section_title).40s.%(ext)s").absolutePath
                } else {
                    File(workDir, "$templatedBase.%(ext)s").absolutePath
                }

                val req = YoutubeDLRequest(resolvedUrl).apply {
                    addOption("-o", outPattern)
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    applyNetworkOptions(this, settings, spec.cookieHeader, spec.customReferer)

                    if (settings.dlSpeedLimitKbps > 0) {
                        addOption("-r", "${settings.dlSpeedLimitKbps}K")
                    }

                    when (spec.mode) {
                        DownloadMode.AUDIO_ONLY -> {
                            addOption("-x")
                            addOption("--audio-format", spec.audioFormat.ext)
                            addOption("--audio-quality", "0")
                        }
                        DownloadMode.EDITOR_READY -> {
                            if (spec.selectedFormatId.isNotBlank() && spec.selectedFormatId != "editor_ready_auto") {
                                addOption("-f", "${spec.selectedFormatId}+bestaudio[acodec^=mp4a]/best[ext=mp4]/best")
                            } else {
                                addOption("-f", "bestvideo[vcodec^=avc1][ext=mp4]+bestaudio[acodec^=mp4a][ext=m4a]/best[vcodec^=avc1][ext=mp4]/best[ext=mp4]/best")
                                addOption("-S", "vcodec:h264,acodec:aac,ext:mp4")
                            }
                            addOption("--merge-output-format", "mp4")
                        }
                        DownloadMode.BEST_VIDEO -> {
                            if (spec.selectedFormatId.isNotBlank() && spec.selectedFormatId != "best_auto") {
                                addOption("-f", "${spec.selectedFormatId}+bestaudio/best")
                            } else {
                                addOption("-f", "bestvideo+bestaudio/best")
                            }
                            addOption("--merge-output-format", "mp4")
                        }
                        else -> Unit
                    }

                    // Clip Range or Single Chapter
                    if (spec.clipStartSec != null && spec.clipEndSec != null && spec.clipEndSec > spec.clipStartSec) {
                        addOption("--download-sections", "*${spec.clipStartSec}-${spec.clipEndSec}")
                        addOption("--force-keyframes-at-cuts")
                    }

                    // Split by all chapters
                    if (spec.splitByChapters) {
                        addOption("--split-chapters")
                    }

                    // Batch Subtitles
                    if (spec.downloadAllSubtitles) {
                        addOption("--write-subs")
                        addOption("--write-auto-subs")
                        addOption("--sub-langs", "all")
                        addOption("--sub-format", "vtt/srt/best")
                    } else if (spec.selectedSubtitleLangs.isNotEmpty()) {
                        addOption("--write-subs")
                        addOption("--write-auto-subs")
                        addOption("--sub-langs", spec.selectedSubtitleLangs.joinToString(","))
                        addOption("--sub-format", "vtt/srt/best")
                    }
                }

                YoutubeDL.getInstance().execute(req, processId) { progress, etaInSeconds, line ->
                    if (isCancelled()) {
                        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
                    } else {
                        val pct = progress.toInt().coerceIn(0, 99)
                        val etaText = if (etaInSeconds > 0L) "${etaInSeconds}s" else ""
                        val speedGuess = Regex("""at\s+([0-9.]+\s*[KMG]i?B/s)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        onProgress(pct, 0L, 0L, speedGuess, etaText)
                    }
                }

                if (isCancelled()) {
                    throw IllegalStateException("تم إلغاء التحميل")
                }

                val generatedFiles = workDir.listFiles()?.filter { it.isFile && it.length() > 0L } ?: emptyList()
                val subtitleUris = mutableListOf<String>()
                val mediaUris = mutableListOf<String>()
                var totalBytes = 0L
                var primaryName = templatedBase

                // Convert any .vtt subtitles to clean .srt
                generatedFiles.filter { it.extension.equals("vtt", true) || it.extension.equals("srt", true) }
                    .forEach { subFile ->
                        val finalSrtFile = if (subFile.extension.equals("vtt", true)) {
                            val cleanSrt = SubtitleConverter.convertVttToSrt(subFile.readText(Charsets.UTF_8))
                            val srtDest = File(workDir, "${subFile.nameWithoutExtension}.srt")
                            srtDest.writeText(cleanSrt, Charsets.UTF_8)
                            srtDest
                        } else subFile
                        if (finalSrtFile.length() > 0L) {
                            saveOutputFile(
                                finalSrtFile,
                                finalSrtFile.name,
                                "application/x-subrip",
                                false,
                                targetFolderName,
                                settings
                            )?.let { subtitleUris += it }
                        }
                    }

                val mediaFiles = generatedFiles.filter {
                    val ext = it.extension.lowercase(Locale.ROOT)
                    ext in listOf("mp4", "mkv", "webm", "mov", "m4a", "mp3", "opus", "aac", "ogg")
                }.sortedBy { it.name }

                if (mediaFiles.isEmpty()) {
                    throw IllegalStateException("لم يُنتج المحرك ملف وسائط صالحاً")
                }

                mediaFiles.forEachIndexed { index, file ->
                    val ext = file.extension.lowercase(Locale.ROOT)
                    val isAudio = ext in listOf("m4a", "mp3", "opus", "aac", "ogg")
                    val mime = when (ext) {
                        "mp3" -> "audio/mpeg"
                        "m4a", "aac" -> "audio/mp4"
                        "opus", "ogg" -> "audio/ogg"
                        "webm" -> "video/webm"
                        "mkv" -> "video/x-matroska"
                        else -> "video/mp4"
                    }
                    totalBytes += file.length()
                    if (index == 0) primaryName = file.name
                    saveOutputFile(file, file.name, mime, isAudio, targetFolderName, settings)?.let { uriStr ->
                        mediaUris += uriStr
                    }
                }

                if (mediaUris.isEmpty()) {
                    throw IllegalStateException("تعذر حفظ الملفات الناتجة في وحدة التخزين")
                }

                onProgress(100, totalBytes, totalBytes, "", "")
                ExecutedDownloadOutput(
                    primaryLocalUri = mediaUris.first(),
                    subtitleUris = subtitleUris,
                    extraPartUris = mediaUris.drop(1),
                    totalBytes = totalBytes,
                    finalFileName = primaryName
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }

    fun cancelProcess(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    private fun inspectM3u8(
        originalUrl: String,
        resolvedUrl: String,
        platform: String,
        settings: UserSettings,
        cookieHeader: String,
        extraReferer: String
    ): InspectedMedia? {
        val client = networkClientProvider.buildClient(settings, extraReferer, cookieHeader)
        val req = Request.Builder().url(resolvedUrl).get().build()
        val body = runCatching {
            client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
        }.getOrDefault("")
        if (body.isBlank()) return null

        val parsed = HlsDashMuxerEngine.parseM3u8(body, resolvedUrl)
        val options = if (parsed.isMaster && parsed.variants.isNotEmpty()) {
            parsed.variants.sortedByDescending { it.bandwidth }.mapIndexed { i, v ->
                val h = v.resolution.substringAfter('x', "").toIntOrNull() ?: 720
                val w = v.resolution.substringBefore('x', "").toIntOrNull() ?: 1280
                DownloadQualityOption(
                    formatId = "hls_v_$i",
                    label = "HLS ${v.resolution.ifBlank { "${v.bandwidth / 1000}kbps" }}",
                    ext = "mp4",
                    vcodec = v.codecs.ifBlank { "h264" },
                    acodec = "aac",
                    width = w,
                    height = h,
                    fps = 30f,
                    fileSizeBytes = 0L,
                    isEditorReady = true,
                    isAudioOnly = false,
                    directUrl = v.uri
                )
            }
        } else {
            listOf(
                DownloadQualityOption(
                    formatId = "hls_default",
                    label = if (parsed.isLiveStream) "بث HLS مباشر" else "HLS VOD MP4",
                    ext = "mp4",
                    vcodec = "h264",
                    acodec = "aac",
                    width = 1280,
                    height = 720,
                    fps = 30f,
                    fileSizeBytes = 0L,
                    isEditorReady = true,
                    isAudioOnly = false,
                    directUrl = resolvedUrl
                )
            )
        }

        val guessedTitle = Uri.parse(resolvedUrl).lastPathSegment
            ?.substringBefore('?')
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
            ?: "بث_${platform}_${System.currentTimeMillis()}"

        return InspectedMedia(
            originalUrl = originalUrl,
            resolvedUrl = resolvedUrl,
            title = guessedTitle,
            uploader = platform,
            platform = platform,
            durationMs = if (parsed.isLiveStream) 0L else (parsed.segments.sumOf { it.durationSec } * 1000.0).toLong(),
            thumbnailUrl = "",
            description = if (parsed.isLiveStream) "بث حي M3U8 (يدعم أداة تسجيل البث المباشر)" else "بث M3U8 مسجل يدعم فك AES-128 والدمج السريع إلى MP4",
            extractedLinks = emptyList(),
            qualities = options,
            chapters = emptyList(),
            subtitles = emptyList(),
            playlistEntries = emptyList(),
            isLiveStream = parsed.isLiveStream,
            isDirectFile = false,
            isHlsOrDash = true
        )
    }

    private fun probeDirectContentLength(
        url: String,
        settings: UserSettings,
        cookieHeader: String,
        extraReferer: String
    ): Long {
        val client = networkClientProvider.buildClient(settings, extraReferer, cookieHeader)
        return runCatching {
            val req = Request.Builder().url(url).head().build()
            client.newCall(req).execute().use { resp ->
                resp.header("Content-Length")?.toLongOrNull() ?: 0L
            }
        }.getOrDefault(0L)
    }

    private fun applyNetworkOptions(
        req: YoutubeDLRequest,
        settings: UserSettings,
        cookieHeader: String,
        extraReferer: String
    ) {
        if (settings.dlProxyUrl.isNotBlank()) {
            req.addOption("--proxy", settings.dlProxyUrl.trim())
        }
        val ua = settings.dlCustomUserAgent.ifBlank { NetworkClientProvider.DEFAULT_USER_AGENT }
        req.addOption("--user-agent", ua)
        val ref = extraReferer.ifBlank { settings.dlCustomReferer }
        if (ref.isNotBlank()) {
            req.addOption("--referer", ref)
        }
        if (cookieHeader.isNotBlank()) {
            req.addOption("--add-header", "Cookie:$cookieHeader")
        }
    }

    private fun parseQualities(json: JSONObject): List<DownloadQualityOption> {
        val rawArr = json.optJSONArray("formats") ?: return listOf(defaultEditorReadyOption())
        val parsed = mutableListOf<DownloadQualityOption>()
        var bestH264VideoUrl = ""
        var bestAacAudioUrl = ""

        for (i in 0 until rawArr.length()) {
            val f = rawArr.optJSONObject(i) ?: continue
            val fmtId = f.optString("format_id")
            val ext = f.optString("ext", "mp4")
            val vcodec = f.optString("vcodec", "none")
            val acodec = f.optString("acodec", "none")
            val width = f.optInt("width", 0)
            val height = f.optInt("height", 0)
            val fps = f.optDouble("fps", 0.0).toFloat()
            val size = f.optLong("filesize", f.optLong("filesize_approx", 0L))
            val url = f.optString("url")

            val hasVideo = vcodec != "none" && vcodec.isNotBlank()
            val hasAudio = acodec != "none" && acodec.isNotBlank()
            val isH264 = vcodec.startsWith("avc", true) || vcodec.contains("h264", true)
            val isAac = acodec.startsWith("mp4a", true) || acodec.contains("aac", true)

            if (hasVideo && isH264 && ext == "mp4" && url.isNotBlank()) {
                bestH264VideoUrl = url
            }
            if (!hasVideo && hasAudio && (isAac || ext == "m4a") && url.isNotBlank()) {
                bestAacAudioUrl = url
            }

            if (height >= 144 || (!hasVideo && hasAudio)) {
                val resText = if (hasVideo && height > 0) "${height}p" else "صوت"
                val codecTag = when {
                    isH264 -> "H.264"
                    vcodec.startsWith("vp9", true) -> "VP9"
                    vcodec.startsWith("av01", true) -> "AV1"
                    vcodec.startsWith("hev", true) || vcodec.startsWith("hvc", true) -> "HEVC"
                    else -> ext.uppercase(Locale.ROOT)
                }
                parsed += DownloadQualityOption(
                    formatId = fmtId,
                    label = "$resText • $codecTag • ${ext.uppercase(Locale.ROOT)}",
                    ext = ext,
                    vcodec = vcodec,
                    acodec = acodec,
                    width = width,
                    height = height,
                    fps = fps,
                    fileSizeBytes = size,
                    isEditorReady = hasVideo && isH264 && ext == "mp4",
                    isAudioOnly = !hasVideo && hasAudio,
                    directUrl = url
                )
            }
        }

        val result = mutableListOf<DownloadQualityOption>()
        result += defaultEditorReadyOption()
        if (bestH264VideoUrl.isNotBlank() && bestAacAudioUrl.isNotBlank()) {
            result += DownloadQualityOption(
                formatId = "dash_mux|$bestH264VideoUrl|$bestAacAudioUrl",
                label = "دمج DASH محلي سريع بدون إعادة ترميز (MediaMuxer)",
                ext = "mp4",
                vcodec = "avc1",
                acodec = "mp4a",
                width = 1920,
                height = 1080,
                fps = 30f,
                fileSizeBytes = 0L,
                isEditorReady = true,
                isAudioOnly = false
            )
        }
        result += parsed
            .filter { !it.isAudioOnly }
            .distinctBy { "${it.height}_${it.ext}_${it.vcodec.take(4)}" }
            .sortedWith(compareByDescending<DownloadQualityOption> { it.height }.thenByDescending { it.isEditorReady })
            .take(10)

        return result
    }

    private fun defaultEditorReadyOption() = DownloadQualityOption(
        formatId = "editor_ready_auto",
        label = "تلقائي جاهز للمونتاج (H.264 + AAC MP4)",
        ext = "mp4",
        vcodec = "avc1",
        acodec = "mp4a",
        width = 1920,
        height = 1080,
        fps = 30f,
        fileSizeBytes = 0L,
        isEditorReady = true,
        isAudioOnly = false
    )

    private fun parseChapters(json: JSONObject): List<VideoChapterItem> = parseChaptersFromJson(json)

    private fun parseSubtitles(json: JSONObject): List<SubtitleTrackOption> {
        val tracks = mutableListOf<SubtitleTrackOption>()
        fun collect(obj: JSONObject?, auto: Boolean) {
            if (obj == null) return
            val keys = obj.keys()
            while (keys.hasNext()) {
                val lang = keys.next()
                val arr = obj.optJSONArray(lang) ?: continue
                var bestUrl = ""
                var bestExt = "vtt"
                var langName = lang
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val ext = item.optString("ext")
                    val url = item.optString("url")
                    if (url.isBlank()) continue
                    if (ext == "vtt" || ext == "srt" || bestUrl.isBlank()) {
                        bestUrl = url
                        bestExt = ext.ifBlank { "vtt" }
                        langName = item.optString("name").ifBlank { lang }
                        if (ext == "vtt") break
                    }
                }
                if (bestUrl.isNotBlank()) {
                    tracks += SubtitleTrackOption(lang, langName, bestUrl, bestExt, auto)
                }
            }
        }
        collect(json.optJSONObject("subtitles"), auto = false)
        collect(json.optJSONObject("automatic_captions"), auto = true)
        return tracks.take(30)
    }

    private fun parsePlaylistEntries(json: JSONObject, fallbackUrl: String): List<PlaylistEntryItem> {
        val arr = json.optJSONArray("entries") ?: return emptyList()
        val hostPrefix = runCatching {
            val u = URI(fallbackUrl)
            "${u.scheme}://${u.host}"
        }.getOrDefault("https://www.youtube.com")

        return (0 until arr.length()).mapNotNull { idx ->
            val e = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = e.optString("id")
            val rawEntryUrl = e.optString("webpage_url").ifBlank { e.optString("url") }
            val resolvedEntryUrl = when {
                rawEntryUrl.startsWith("http", ignoreCase = true) -> rawEntryUrl
                id.isNotBlank() && hostPrefix.contains("youtube", true) -> "https://www.youtube.com/watch?v=$id"
                rawEntryUrl.isNotBlank() -> "$hostPrefix/${rawEntryUrl.trimStart('/')}"
                else -> return@mapNotNull null
            }
            PlaylistEntryItem(
                index = idx + 1,
                id = id.ifBlank { resolvedEntryUrl.hashCode().toString() },
                title = e.optString("title").ifBlank { "مقطع ${idx + 1}" },
                url = resolvedEntryUrl,
                durationSec = e.optLong("duration", 0L)
            )
        }
    }

    private fun saveOutputFile(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
        subFolderName: String,
        settings: UserSettings
    ): String? {
        // 1. Respect custom SAF folder if the user explicitly picked one
        if (settings.saveFolderUri.isNotBlank()) {
            val savedSaf = runCatching {
                val rootTree = DocumentFile.fromTreeUri(context, Uri.parse(settings.saveFolderUri))
                val targetDir = if (subFolderName.isNotBlank() && rootTree != null) {
                    val safeSub = sanitizeFileName(subFolderName)
                    rootTree.findFile(safeSub)?.takeIf { it.isDirectory }
                        ?: rootTree.createDirectory(safeSub)
                        ?: rootTree
                } else rootTree
                val created = targetDir?.createFile(mimeType, fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (savedSaf != null) return savedSaf
        }

        // 2. Otherwise save cleanly to MediaStore (Scoped Storage Android 10+)
        val isSubtitle = mimeType.contains("subrip", true) || fileName.endsWith(".srt", true)
        val subPathSuffix = if (subFolderName.isNotBlank()) "/${sanitizeFileName(subFolderName)}" else ""

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, baseDir) = when {
                isSubtitle -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek/Subtitles$subPathSuffix"
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/Vidyohatek$subPathSuffix"
                else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Vidyohatek$subPathSuffix"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, baseDir)
            }
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val legacyRoot = when {
                isSubtitle -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                isAudio -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            }
            val dir = File(legacyRoot, "Vidyohatek$subPathSuffix").apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }

    companion object {
        private val DIRECT_MEDIA_EXTENSIONS = setOf(
            "mp4", "m4v", "webm", "mkv", "mov", "3gp", "mp3", "m4a", "opus", "aac", "ogg", "wav", "flac"
        )

        fun isPlaylistOrChannelUrl(url: String): Boolean {
            val low = url.lowercase(Locale.ROOT)
            return "list=" in low || "/playlist" in low || "/playlists" in low || "/channel/" in low
        }

        fun formatOutputName(
            template: String,
            title: String,
            quality: String,
            uploader: String,
            seriesIndex: Int?
        ): String {
            val paddedIdx = seriesIndex?.let { String.format(Locale.US, "%02d", it) }.orEmpty()
            val cleanTitle = sanitizeFileName(title).ifBlank { "video" }
            val cleanQuality = sanitizeFileName(quality).ifBlank { "HD" }
            val cleanUploader = sanitizeFileName(uploader).ifBlank { "Vidyohatek" }

            var formatted = template.ifBlank { "{title}_{quality}" }
                .replace("{title}", cleanTitle)
                .replace("{quality}", cleanQuality)
                .replace("{uploader}", cleanUploader)
                .replace("{index}", paddedIdx)
                .trim('_', '-', ' ', '.')

            if (seriesIndex != null && !template.contains("{index}")) {
                formatted = "$paddedIdx - $formatted"
            }
            return sanitizeFileName(formatted).take(90).ifBlank { "video" }
        }

        fun sanitizeFileName(raw: String): String {
            return raw.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }

        fun parseChaptersFromJson(json: JSONObject): List<VideoChapterItem> {
            val arr = json.optJSONArray("chapters") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val start = obj.optDouble("start_time", 0.0)
                val end = obj.optDouble("end_time", 0.0)
                if (end <= start) return@mapNotNull null
                VideoChapterItem(
                    index = i + 1,
                    title = obj.optString("title").ifBlank { "فصل ${i + 1}" },
                    startSec = start,
                    endSec = end
                )
            }
        }
    }
}
