package com.example.core.ui

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.data.remote.downloader.NetworkClientProvider
import com.example.service.FloatingToolboxService

object DeepLinkAndIntentParser {

    fun parseLaunchIntent(intent: Intent?): AppRoute? {
        if (intent == null) return null
        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        return parseLaunchSpec(
            action = intent.action,
            mimeType = intent.type,
            dataUri = intent.data,
            extraText = intent.getStringExtra(Intent.EXTRA_TEXT),
            streamUri = streamUri,
            clipboardExtra = intent.getStringExtra(FloatingToolboxService.EXTRA_CLIPBOARD_URL)
        )
    }

    fun parseLaunchSpec(
        action: String?,
        mimeType: String?,
        dataUri: Uri?,
        extraText: String? = null,
        streamUri: Uri? = null,
        clipboardExtra: String? = null
    ): AppRoute? {
        if (action == Intent.ACTION_SEND) {
            val type = mimeType.orEmpty().lowercase()
            if (type.startsWith("text/")) {
                val sharedText = extraText.orEmpty()
                val extracted = NetworkClientProvider.extractLinksFromText(sharedText).firstOrNull()
                    ?: sharedText.trim()
                if (extracted.isNotBlank()) {
                    return AppRoute.Downloader(initialUrl = extracted)
                }
            }
            val sharedMedia = streamUri ?: dataUri
            if (sharedMedia != null) {
                return when {
                    type.startsWith("audio/") -> AppRoute.AudioStudio(initialMediaUri = sharedMedia.toString())
                    else -> AppRoute.EditorStudio(initialVideoUri = sharedMedia.toString())
                }
            }
        }

        if (action == Intent.ACTION_VIEW && dataUri != null) {
            if (dataUri.scheme.equals("vidyohatek", ignoreCase = true)) {
                return parseCustomDeepLink(dataUri)
            }
            val type = mimeType.orEmpty().lowercase()
            val uriStr = dataUri.toString()
            return when {
                type.startsWith("audio/") -> AppRoute.AudioStudio(initialMediaUri = uriStr)
                type.startsWith("video/") -> AppRoute.VideoPlayer(
                    videoUri = uriStr,
                    videoTitle = dataUri.lastPathSegment?.substringAfterLast('/') ?: "فيديو خارجي"
                )
                else -> null
            }
        }

        return when (action) {
            MainActivity.ACTION_SHORTCUT_GALLERY -> AppRoute.Gallery
            MainActivity.ACTION_SHORTCUT_DUPLICATES -> AppRoute.DuplicateFinder
            MainActivity.ACTION_SHORTCUT_STORAGE -> AppRoute.StorageDashboard
            MainActivity.ACTION_SHORTCUT_CODECS -> AppRoute.CodecInspector
            FloatingToolboxService.ACTION_OPEN_SCREEN_RECORDER -> AppRoute.CaptureStudio(initialTab = 0)
            FloatingToolboxService.ACTION_OPEN_TELEPROMPTER -> AppRoute.Teleprompter
            FloatingToolboxService.ACTION_DOWNLOAD_CLIPBOARD -> AppRoute.Downloader(
                initialUrl = clipboardExtra.orEmpty()
            )
            else -> null
        }
    }

    private fun sanitizeHttpUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val scheme = runCatching { Uri.parse(trimmed).scheme?.lowercase() }.getOrNull()
        return if (scheme == "http" || scheme == "https") trimmed else ""
    }

    private fun sanitizeMediaUri(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val scheme = runCatching { Uri.parse(trimmed).scheme?.lowercase() }.getOrNull()
        return if (scheme == "content" || scheme == "http" || scheme == "https") trimmed else ""
    }

    private fun parseCustomDeepLink(uri: Uri): AppRoute? {
        val target = when {
            uri.host.equals("open", ignoreCase = true) -> uri.pathSegments.firstOrNull().orEmpty()
            else -> uri.host.orEmpty()
        }.lowercase()
        val mediaUriParam = sanitizeMediaUri(uri.getQueryParameter("uri").orEmpty())
        val urlParam = sanitizeHttpUrl(uri.getQueryParameter("url").orEmpty())

        return when (target) {
            "studio" -> AppRoute.Studio
            "gallery" -> AppRoute.Gallery
            "tools" -> AppRoute.ToolsHub
            "settings" -> AppRoute.Settings
            "editor" -> AppRoute.EditorStudio(initialVideoUri = mediaUriParam)
            "downloader" -> AppRoute.Downloader(initialUrl = urlParam)
            "sniffer" -> AppRoute.WebSniffer(
                initialUrl = urlParam.ifBlank { "https://vimeo.com/watch" }
            )
            "player" -> if (mediaUriParam.isNotBlank()) {
                AppRoute.VideoPlayer(videoUri = mediaUriParam, videoTitle = uri.getQueryParameter("title").orEmpty())
            } else {
                AppRoute.Gallery
            }
            "compressor" -> AppRoute.Compressor(initialVideoUri = mediaUriParam)
            "doctor" -> AppRoute.VideoDoctor(initialVideoUri = mediaUriParam)
            "audio" -> AppRoute.AudioStudio(initialMediaUri = mediaUriParam)
            "thumbnails" -> AppRoute.ThumbnailStudio(initialVideoUri = mediaUriParam)
            "teleprompter" -> AppRoute.Teleprompter
            "capture" -> AppRoute.CaptureStudio()
            "vault" -> AppRoute.Vault
            "tasks" -> AppRoute.TaskCenter
            "duplicates" -> AppRoute.DuplicateFinder
            "storage" -> AppRoute.StorageDashboard
            "codecs" -> AppRoute.CodecInspector
            else -> null
        }
    }
}
