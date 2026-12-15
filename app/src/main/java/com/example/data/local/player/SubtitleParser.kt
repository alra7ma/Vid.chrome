package com.example.data.local.player

import android.content.Context
import android.net.Uri
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.SubtitleCue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SubtitleParser {

    suspend fun loadFromUri(context: Context, uri: Uri): List<SubtitleCue> = withContext(Dispatchers.IO) {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }
        }.onFailure { it.rethrowIfCancellation() }.getOrNull().orEmpty()
        if (raw.isBlank()) emptyList() else parse(raw)
    }

    fun parse(rawContent: String): List<SubtitleCue> {
        val normalized = rawContent
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (normalized.isBlank()) return emptyList()

        val blocks = normalized.split(Regex("\n{2,}"))
        val cues = mutableListOf<SubtitleCue>()
        var runningIndex = 1

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            if (lines.first().startsWith("WEBVTT", ignoreCase = true) ||
                lines.first().startsWith("NOTE", ignoreCase = true)
            ) {
                continue
            }

            val timeLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIdx < 0) continue

            val timeLine = lines[timeLineIdx]
            val parts = timeLine.split("-->")
            if (parts.size < 2) continue

            val startMs = parseTimestampMs(parts[0].trim()) ?: continue
            val endToken = parts[1].trim().substringBefore(' ').trim()
            val endMs = parseTimestampMs(endToken) ?: continue

            val bodyLines = lines.drop(timeLineIdx + 1)
            if (bodyLines.isEmpty()) continue

            val cleanText = bodyLines
                .joinToString("\n")
                .replace(Regex("<[^>]*>"), "")
                .trim()

            if (cleanText.isNotBlank()) {
                cues += SubtitleCue(
                    index = runningIndex++,
                    startMs = startMs,
                    endMs = maxOf(endMs, startMs + 200L),
                    text = cleanText
                )
            }
        }
        return cues
    }

    fun findActiveCue(cues: List<SubtitleCue>, positionMs: Long, offsetMs: Long = 0L): SubtitleCue? {
        if (cues.isEmpty()) return null
        val effectivePos = positionMs - offsetMs
        return cues.firstOrNull { effectivePos in it.startMs..it.endMs }
    }

    fun searchCues(cues: List<SubtitleCue>, query: String): List<SubtitleCue> {
        if (query.isBlank()) return cues
        return cues.filter { it.text.contains(query, ignoreCase = true) }
    }

    fun parseTimestampMs(token: String): Long? {
        val cleaned = token.replace(',', '.').trim()
        val segments = cleaned.split(':')
        return runCatching {
            when (segments.size) {
                3 -> {
                    val h = segments[0].toLong()
                    val m = segments[1].toLong()
                    val sParts = segments[2].split('.')
                    val s = sParts[0].toLong()
                    val ms = sParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLong() ?: 0L
                    ((h * 3600L) + (m * 60L) + s) * 1000L + ms
                }
                2 -> {
                    val m = segments[0].toLong()
                    val sParts = segments[1].split('.')
                    val s = sParts[0].toLong()
                    val ms = sParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLong() ?: 0L
                    ((m * 60L) + s) * 1000L + ms
                }
                else -> null
            }
        }.getOrNull()
    }
}
