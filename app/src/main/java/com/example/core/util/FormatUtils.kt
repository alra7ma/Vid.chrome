package com.example.core.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Isolates LTR technical strings (numbers, URLs, resolutions, hashes, codec names)
 * inside RTL Arabic text so punctuation and digits never flip visually.
 */
fun ltrIsolate(value: String): String = "\u2066$value\u2069"

@Composable
fun LtrContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

object FormatUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatResolutionBadge(width: Int, height: Int): String {
        val maxDim = maxOf(width, height)
        val minDim = minOf(width, height)
        return when {
            maxDim >= 3800 || minDim >= 2100 -> "4K"
            maxDim >= 2500 || minDim >= 1400 -> "2K"
            maxDim >= 1900 || minDim >= 1060 -> "1080p"
            maxDim >= 1260 || minDim >= 700 -> "720p"
            maxDim >= 840 || minDim >= 460 -> "480p"
            maxDim > 0 -> "${width}x${height}"
            else -> "SD"
        }
    }

    fun formatBitrate(bps: Long): String {
        if (bps <= 0L) return "—"
        val mbps = bps / 1_000_000.0
        return if (mbps >= 1.0) {
            String.format(Locale.US, "%.1f Mbps", mbps)
        } else {
            "${(bps / 1000L)} kbps"
        }
    }

    fun formatFps(fps: Float): String {
        if (fps <= 0f) return "—"
        return "${fps.roundToInt()} fps"
    }

    fun shortContainerFormat(mimeType: String, fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").uppercase(Locale.US)
        if (ext.isNotBlank() && ext.length <= 5) return ext
        return when {
            mimeType.contains("mp4", ignoreCase = true) -> "MP4"
            mimeType.contains("webm", ignoreCase = true) -> "WEBM"
            mimeType.contains("matroska", ignoreCase = true) -> "MKV"
            mimeType.contains("quicktime", ignoreCase = true) -> "MOV"
            mimeType.contains("3gpp", ignoreCase = true) -> "3GP"
            else -> "VIDEO"
        }
    }

    fun formatRelativeDate(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "الآن"
            diffSec < 3600L -> "منذ ${diffSec / 60L} د"
            diffSec < 86_400L -> "منذ ${diffSec / 3600L} س"
            else -> "منذ ${diffSec / 86_400L} ي"
        }
    }
}
