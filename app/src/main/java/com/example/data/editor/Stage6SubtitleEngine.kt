package com.example.data.editor

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.player.SubtitleParser
import java.util.Locale
import java.util.UUID

object Stage6SubtitleEngine {

    fun parseRawSubtitles(raw: String): List<EditableSubtitleCue> {
        return SubtitleParser.parse(raw).mapIndexed { i, cue ->
            EditableSubtitleCue(
                id = "sub_${i}_${cue.startMs}",
                startMs = cue.startMs,
                endMs = cue.endMs,
                text = cue.text
            )
        }
    }

    fun exportToSrt(cues: List<EditableSubtitleCue>): String {
        val sorted = cues.sortedBy { it.startMs }
        return buildString {
            sorted.forEachIndexed { idx, cue ->
                append(idx + 1).append('\n')
                append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n')
                append(cue.text.trim()).append("\n\n")
            }
        }.trimEnd() + "\n"
    }

    /**
     * Breaks overly long subtitle lines cleanly at word boundaries into balanced multi-line captions.
     */
    fun autoBreakLongLines(
        cues: List<EditableSubtitleCue>,
        maxCharsPerLine: Int = 36
    ): List<EditableSubtitleCue> {
        val limit = maxCharsPerLine.coerceIn(18, 64)
        return cues.map { cue ->
            val singleLine = cue.text.replace('\n', ' ').replace(Regex("""\s+"""), " ").trim()
            if (singleLine.length <= limit) {
                cue.copy(text = singleLine)
            } else {
                val words = singleLine.split(' ')
                val lines = mutableListOf<String>()
                var current = StringBuilder()
                for (word in words) {
                    if (current.isEmpty()) {
                        current.append(word)
                    } else if (current.length + 1 + word.length <= limit) {
                        current.append(' ').append(word)
                    } else {
                        lines += current.toString()
                        current = StringBuilder(word)
                    }
                }
                if (current.isNotEmpty()) lines += current.toString()
                cue.copy(text = lines.joinToString("\n"))
            }
        }
    }

    /**
     * Sorts cues chronologically and removes timestamp overlaps while enforcing minimum display duration.
     */
    fun fixOverlaps(
        cues: List<EditableSubtitleCue>,
        minGapMs: Long = 50L,
        minDurationMs: Long = 450L
    ): List<EditableSubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        val sorted = cues.sortedBy { it.startMs }.toMutableList()
        for (i in sorted.indices) {
            var curStart = sorted[i].startMs.coerceAtLeast(0L)
            if (i > 0) {
                val prevEnd = sorted[i - 1].endMs
                if (curStart < prevEnd + minGapMs) {
                    // Trim previous cue end if possible before shifting current start
                    val prevStart = sorted[i - 1].startMs
                    if (curStart - prevStart >= minDurationMs + minGapMs) {
                        sorted[i - 1] = sorted[i - 1].copy(endMs = (curStart - minGapMs).coerceAtLeast(prevStart + minDurationMs))
                    } else {
                        curStart = prevEnd + minGapMs
                    }
                }
            }
            val curEnd = maxOf(sorted[i].endMs, curStart + minDurationMs)
            sorted[i] = sorted[i].copy(startMs = curStart, endMs = curEnd)
        }
        return sorted
    }

    /**
     * Returns which word index inside [text] is currently active for Karaoke word-by-word highlighting.
     */
    fun activeWordIndexForKaraoke(
        cue: EditableSubtitleCue,
        currentMs: Long
    ): Int = activeWordIndexForKaraoke(cue.text, cue.startMs, cue.endMs, currentMs)

    fun activeWordIndexForKaraoke(
        text: String,
        cueStartMs: Long,
        cueEndMs: Long,
        currentMs: Long
    ): Int {
        val words = text.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.isEmpty()) return -1
        val span = (cueEndMs - cueStartMs).coerceAtLeast(100L).toFloat()
        val progress = ((currentMs - cueStartMs) / span).coerceIn(0f, 0.999f)
        return (progress * words.size).toInt().coerceIn(0, words.lastIndex)
    }

    /**
     * Formats timeline chapters into YouTube description timestamps (`00:00 Title`).
     */
    fun formatYouTubeChapters(chapters: List<ChapterMarker>): String {
        if (chapters.isEmpty()) return ""
        val sorted = chapters.sortedBy { it.startMs }.toMutableList()
        val hasZero = sorted.first().startMs < 1_000L
        if (!hasZero) {
            sorted.add(0, ChapterMarker(id = "yt_intro", title = "المقدمة", startMs = 0L))
        }
        val needsHours = (sorted.lastOrNull()?.startMs ?: 0L) >= 3_600_000L
        return sorted.joinToString("\n") { ch ->
            val totalSec = (ch.startMs / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val ts = if (needsHours || h > 0L) {
                String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
            } else {
                String.format(Locale.US, "%02d:%02d", m, s)
            }
            "$ts ${ch.title.ifBlank { "فصل" }}"
        }
    }

    fun newCue(startMs: Long, text: String, durationMs: Long = 2_500L): EditableSubtitleCue {
        return EditableSubtitleCue(
            id = UUID.randomUUID().toString().take(8),
            startMs = startMs.coerceAtLeast(0L),
            endMs = startMs.coerceAtLeast(0L) + durationMs.coerceAtLeast(500L),
            text = text.trim()
        )
    }

    private fun formatSrtTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val mins = (clamped % 3_600_000L) / 60_000L
        val secs = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis)
    }
}

class ArabicSpeechDictationController(
    private val context: Context,
    private val onResultText: (String) -> Unit,
    private val onStateChanged: (isListening: Boolean, errorAr: String?) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onStateChanged(false, "خدمة الإملاء الصوتي غير متوفرة على هذا الجهاز")
            return
        }
        stop()
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onStateChanged(true, null)
            override fun onBeginningOfSpeech() = onStateChanged(true, null)
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = onStateChanged(false, null)
            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "تعذر التقاط الصوت من الميكروفون"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "يرجى منح صلاحية الميكروفون أولاً"
                    SpeechRecognizer.ERROR_NO_MATCH -> "لم يتم التعرف على كلام واضح — حاول مجدداً"
                    else -> "تعذر الإملاء الصوتي (رمز $error)"
                }
                onStateChanged(false, msg)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull()?.trim().orEmpty()
                if (best.isNotBlank()) onResultText(best)
                onStateChanged(false, null)
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        sr.startListening(intent)
        onStateChanged(true, null)
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        onStateChanged(false, null)
    }
}
