package com.example.feature.player

import com.example.data.local.db.AbLoopBookmarkDao
import com.example.data.local.db.AbLoopBookmarkEntity
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.db.PlaybackProgressEntity
import com.example.data.local.db.VideoBookmarkDao
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.player.ClipAndGifExporter
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.TaskCategory

class PlayerBookmarksAndExportHelper(
    private val playbackProgressDao: PlaybackProgressDao,
    private val abLoopBookmarkDao: AbLoopBookmarkDao,
    private val videoBookmarkDao: VideoBookmarkDao,
    private val clipAndGifExporter: ClipAndGifExporter,
    private val taskCenterManager: TaskCenterManager
) {
    suspend fun persistProgress(
        state: PlayerUiState,
        positionMs: Long,
        durationMs: Long
    ) {
        if (state.currentUri.isBlank()) return
        val existing = playbackProgressDao.getByUri(state.currentUri)
        playbackProgressDao.upsert(
            (existing ?: PlaybackProgressEntity(
                videoUri = state.currentUri,
                videoTitle = state.currentTitle
            )).copy(
                videoTitle = state.currentTitle,
                positionMs = positionMs,
                durationMs = durationMs,
                playbackSpeed = state.playbackSpeed,
                skipSilenceEnabled = state.skipSilenceEnabled,
                nightDialogueBoost = state.nightDialogueBoost,
                subtitleOffsetMs = state.subtitleOffsetMs,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveAbBookmark(state: PlayerUiState, label: String): String {
        val start = state.abLoopStartMs ?: (state.positionMs - 10_000L).coerceAtLeast(0L)
        val end = state.abLoopEndMs ?: state.positionMs.coerceAtLeast(start + 2_000L)
        abLoopBookmarkDao.insert(
            AbLoopBookmarkEntity(
                videoUri = state.currentUri,
                videoTitle = state.currentTitle,
                startMs = start,
                endMs = end,
                label = label.ifBlank { "نقطة مراجعة" }
            )
        )
        videoBookmarkDao.insert(
            VideoBookmarkEntity(
                videoUri = state.currentUri,
                videoTitle = state.currentTitle,
                positionMs = start,
                label = label.ifBlank { "علامة A-B" }
            )
        )
        return "تم حفظ المقطع للمراجعة والمذاكرة"
    }

    suspend fun exportInstantClip(state: PlayerUiState, lastSeconds: Int): String? {
        val end = state.abLoopEndMs ?: state.positionMs.coerceAtLeast(2_000L)
        val start = state.abLoopStartMs ?: (end - lastSeconds * 1000L).coerceAtLeast(0L)
        val taskId = "clip_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "قص مقطع فوري (${state.currentTitle})",
            detail = "جاري تصدير MP4 عبر Media3 Transformer...",
            category = TaskCategory.CLIP_EXPORT
        )
        val res = clipAndGifExporter.exportVideoClip(state.currentUri, start, end, "Vidyohatek_Clip")
        taskCenterManager.finishTask(
            id = taskId,
            taskType = "CLIP_EXPORT",
            title = "قص مقطع: ${state.currentTitle}",
            detail = if (res.success) "تم الحفظ: ${res.outputName}" else (res.errorMessage ?: "فشل"),
            success = res.success
        )
        return if (res.success) "تم تصدير المقطع: ${res.outputName}" else res.errorMessage
    }

    suspend fun exportInstantGif(state: PlayerUiState): String? {
        val end = state.abLoopEndMs ?: state.positionMs.coerceAtLeast(2_000L)
        val start = state.abLoopStartMs ?: (end - 6_000L).coerceAtLeast(0L)
        val taskId = "gif_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "التقاط GIF متحركة",
            detail = "جاري ترميز الإطارات إلى GIF89a...",
            category = TaskCategory.GIF_CAPTURE
        )
        val res = clipAndGifExporter.exportAnimatedGif(state.currentUri, start, end, "Vidyohatek_GIF")
        taskCenterManager.finishTask(
            id = taskId,
            taskType = "GIF_CAPTURE",
            title = "التقاط GIF: ${state.currentTitle}",
            detail = if (res.success) "تم الحفظ: ${res.outputName}" else (res.errorMessage ?: "فشل"),
            success = res.success
        )
        return if (res.success) "تم حفظ GIF في الصور: ${res.outputName}" else res.errorMessage
    }

    suspend fun exportAllStudyReviewClips(segments: List<AbLoopBookmarkEntity>): String {
        val taskId = "study_export_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "تصدير مقاطع المراجعة (${segments.size})",
            detail = "جاري تجهيز المقاطع القصيرة للمذاكرة...",
            category = TaskCategory.CLIP_EXPORT,
            indeterminate = false
        )
        var exportedCount = 0
        segments.forEachIndexed { idx, seg ->
            taskCenterManager.updateTask(
                taskId,
                (idx + 1).toFloat() / segments.size.toFloat(),
                "تصدير (${idx + 1}/${segments.size}): ${seg.label}"
            )
            val res = clipAndGifExporter.exportVideoClip(
                seg.videoUri,
                seg.startMs,
                seg.endMs,
                "Study_${idx + 1}"
            )
            if (res.success) exportedCount++
        }
        taskCenterManager.finishTask(
            id = taskId,
            taskType = "STUDY_EXPORT",
            title = "تصدير مقاطع المراجعة",
            detail = "تم تصدير $exportedCount من أصل ${segments.size} مقطع بنجاح.",
            success = exportedCount > 0
        )
        return "تم تصدير $exportedCount مقاطع مراجعة إلى مجلد الأفلام"
    }
}
