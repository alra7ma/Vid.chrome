package com.example.data.remote.downloader

import android.net.Uri
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DownloadQualityOption
import com.example.data.model.InspectedMedia
import com.example.data.model.VideoChapterItem
import org.json.JSONObject
import java.util.Locale

internal object YoutubeDlUrlAndNamingHelper {
    val DIRECT_MEDIA_EXTENSIONS = setOf(
        "mp4", "m4v", "webm", "mkv", "mov", "3gp", "mp3", "m4a", "opus", "aac", "ogg", "wav", "flac"
    )

    fun buildRtspLivePreview(cleanedInput: String, resolved: String, platform: String): InspectedMedia =
        InspectedMedia(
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

    suspend fun buildDirectFilePreview(
        cleanedInput: String,
        resolved: String,
        platform: String,
        lower: String,
        parser: YoutubeDlInspectionParser,
        settings: UserSettings,
        cookieHeader: String,
        extraReferer: String
    ): InspectedMedia {
        val directSize = parser.probeDirectContentLength(resolved, settings, cookieHeader, extraReferer)
        val guessedName = Uri.parse(resolved).lastPathSegment
            ?.substringBefore('?')
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
            ?: "فيديو_مباشر_${System.currentTimeMillis()}"
        val ext = lower.substringBefore('?').substringAfterLast('.', "mp4")
        val audioOnly = ext in listOf("mp3", "m4a", "opus", "aac", "ogg", "wav", "flac")
        return InspectedMedia(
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
