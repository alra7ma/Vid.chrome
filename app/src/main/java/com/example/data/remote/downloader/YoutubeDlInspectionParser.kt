package com.example.data.remote.downloader

import android.net.Uri
import com.example.core.util.rethrowIfCancellation
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DownloadQualityOption
import com.example.data.model.InspectedMedia
import com.example.data.model.PlaylistEntryItem
import com.example.data.model.SubtitleTrackOption
import com.example.data.model.VideoChapterItem
import com.yausername.youtubedl_android.YoutubeDLRequest
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.Locale

internal class YoutubeDlInspectionParser(
    private val networkClientProvider: NetworkClientProvider
) {
    fun inspectM3u8(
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
        }.onFailure { it.rethrowIfCancellation() }.getOrDefault("")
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

    fun probeDirectContentLength(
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

    fun applyNetworkOptions(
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

    fun parseQualities(json: JSONObject): List<DownloadQualityOption> {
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

    fun parseSubtitles(json: JSONObject): List<SubtitleTrackOption> {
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

    fun parsePlaylistEntries(json: JSONObject, fallbackUrl: String): List<PlaylistEntryItem> {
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
