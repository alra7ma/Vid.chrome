package com.example.data.downloader

import java.net.URI
import java.util.Locale

object AdBlockFilter {

    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "outbrain.com",
        "taboola.com",
        "mgid.com",
        "revcontent.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.net",
        "clickadu.com",
        "adsterra.com",
        "hilltopads.net",
        "onclickads.net",
        "zedo.com",
        "bidswitch.net",
        "casalemedia.com",
        "amazon-adsystem.com",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "facebook.net"
    )

    private val adPathHints = listOf(
        "/pagead/",
        "/ads/",
        "/adserver",
        "/ad_banner",
        "/popunder",
        "/popup.js",
        "banner_ad"
    )

    fun isAdOrTrackerUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase(Locale.ROOT)
        if (!trimmed.startsWith("http")) return false
        val host = runCatching { URI(trimmed).host.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        if (host.isNotBlank()) {
            val hostMatches = blockedHosts.any { blocked ->
                host == blocked || host.endsWith(".$blocked")
            }
            if (hostMatches) return true
        }
        return adPathHints.any { trimmed.contains(it) }
    }

    /**
     * Returns a clean label like "MP4", "HLS (M3U8)", "DASH (MPD)", "AUDIO (M4A)"
     * if [url] or [mimeHint] points to a downloadable video/audio stream.
     */
    fun detectMediaCandidateLabel(url: String, mimeHint: String = ""): String? {
        val low = url.trim().lowercase(Locale.ROOT)
        if (!low.startsWith("http")) return null
        if (isAdOrTrackerUrl(low)) return null

        val pathPart = low.substringBefore('?').substringBefore('#')
        val mime = mimeHint.lowercase(Locale.ROOT)

        return when {
            pathPart.endsWith(".m3u8") || mime.contains("mpegurl") -> "HLS (M3U8)"
            pathPart.endsWith(".mpd") || mime.contains("dash+xml") -> "DASH (MPD)"
            pathPart.endsWith(".mp4") || pathPart.endsWith(".m4v") || mime == "video/mp4" -> "MP4"
            pathPart.endsWith(".webm") || mime == "video/webm" -> "WEBM"
            pathPart.endsWith(".mkv") || mime == "video/x-matroska" -> "MKV"
            pathPart.endsWith(".mov") || mime == "video/quicktime" -> "MOV"
            pathPart.endsWith(".m4a") || mime == "audio/mp4" -> "M4A"
            pathPart.endsWith(".mp3") || mime == "audio/mpeg" -> "MP3"
            pathPart.endsWith(".opus") || pathPart.endsWith(".ogg") || mime == "audio/ogg" -> "OPUS"
            pathPart.endsWith(".aac") || mime == "audio/aac" -> "AAC"
            mime.startsWith("video/") -> mime.substringAfter('/').uppercase(Locale.ROOT)
            mime.startsWith("audio/") -> mime.substringAfter('/').uppercase(Locale.ROOT)
            else -> null
        }
    }

    val mediaDomSnifferJavascript: String = """
        (function() {
            var found = [];
            var elems = document.querySelectorAll('video, audio, source');
            for (var i = 0; i < elems.length; i++) {
                var s = elems[i].currentSrc || elems[i].src || '';
                if (s && s.indexOf('http') === 0) {
                    found.push(s);
                }
            }
            return JSON.stringify(found);
        })();
    """.trimIndent()
}
