package com.example.ui.screens.editor

import android.content.Context
import android.net.Uri
import com.example.data.editor.AnimatedPathOverlay
import com.example.data.editor.EditableSubtitleCue
import com.example.data.editor.NormalizedPathPoint
import com.example.data.editor.Stage6SubtitleEngine
import com.example.data.editor.VideoAnalyzerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

object EditorStage6Helper {

    suspend fun captureFreezeImageUri(
        context: Context,
        analyzerEngine: VideoAnalyzerEngine,
        clipId: String,
        sourceUri: String,
        sourceMs: Long
    ): String? {
        val outDir = File(context.filesDir, "freeze_frames").apply { mkdirs() }
        val outFile = File(outDir, "freeze_${clipId}_${System.currentTimeMillis()}.png")
        val ok = analyzerEngine.captureFreezeFrameToFile(sourceUri, sourceMs, outFile)
        return if (ok) Uri.fromFile(outFile).toString() else null
    }

    suspend fun readSrtCuesFromUri(context: Context, uri: Uri): List<EditableSubtitleCue>? =
        withContext(Dispatchers.IO) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull() ?: return@withContext null
            Stage6SubtitleEngine.parseRawSubtitles(raw)
        }

    suspend fun writeSrtCuesToUri(
        context: Context,
        uri: Uri,
        cues: List<EditableSubtitleCue>
    ): Boolean = withContext(Dispatchers.IO) {
        val srt = Stage6SubtitleEngine.exportToSrt(cues)
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(srt.toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
    }

    fun buildPresetAnimatedPath(presetKey: String, startMs: Long): AnimatedPathOverlay {
        val points = when (presetKey) {
            "UNDERLINE" -> listOf(
                NormalizedPathPoint(0.22f, 0.72f),
                NormalizedPathPoint(0.42f, 0.70f),
                NormalizedPathPoint(0.62f, 0.71f),
                NormalizedPathPoint(0.78f, 0.72f)
            )
            "CIRCLE" -> listOf(
                NormalizedPathPoint(0.50f, 0.28f),
                NormalizedPathPoint(0.68f, 0.34f),
                NormalizedPathPoint(0.70f, 0.50f),
                NormalizedPathPoint(0.64f, 0.66f),
                NormalizedPathPoint(0.48f, 0.69f),
                NormalizedPathPoint(0.32f, 0.62f),
                NormalizedPathPoint(0.30f, 0.45f),
                NormalizedPathPoint(0.36f, 0.31f),
                NormalizedPathPoint(0.50f, 0.28f)
            )
            else -> listOf(
                NormalizedPathPoint(0.25f, 0.68f),
                NormalizedPathPoint(0.42f, 0.55f),
                NormalizedPathPoint(0.58f, 0.46f),
                NormalizedPathPoint(0.72f, 0.34f),
                NormalizedPathPoint(0.64f, 0.35f),
                NormalizedPathPoint(0.72f, 0.34f),
                NormalizedPathPoint(0.70f, 0.43f)
            )
        }
        val title = when (presetKey) {
            "UNDERLINE" -> "تسطير متحرك"
            "CIRCLE" -> "دائرة تمييز متحركة"
            else -> "سهم مسار متحرك"
        }
        return AnimatedPathOverlay(
            id = UUID.randomUUID().toString().take(8),
            title = title,
            points = points,
            colorArgb = 0xFF00E5A3L,
            strokeWidthPx = 9f,
            startMs = startMs.coerceAtLeast(0L),
            endMs = startMs.coerceAtLeast(0L) + 4_500L,
            animateReveal = true
        )
    }
}
