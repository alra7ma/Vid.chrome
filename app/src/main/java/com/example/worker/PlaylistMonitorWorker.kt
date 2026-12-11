package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.VidyohatekApp
import com.example.data.downloader.DownloadMode
import com.example.data.downloader.DownloadRequestSpec
import kotlinx.coroutines.flow.first
import org.json.JSONArray

class PlaylistMonitorWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? VidyohatekApp)?.container ?: return Result.failure()
        val watches = container.database.playlistWatchDao().observeAll().first()
        if (watches.isEmpty()) return Result.success()

        val settings = container.settingsDataStore.settingsFlow.first()
        val now = System.currentTimeMillis()
        var totalNewQueued = 0

        for (watch in watches) {
            val inspected = container.youtubeDlEngine.inspectPlaylistEntriesOnly(watch.playlistUrl, settings)
            inspected.onSuccess { (_, entries) ->
                val knownSet = parseKnownIds(watch.knownEntryIdsJson)
                val isFirstBaseline = knownSet.isEmpty() && watch.itemCount == 0
                val newEntries = if (isFirstBaseline) {
                    emptyList()
                } else {
                    entries.filter { it.id !in knownSet }
                }

                if (watch.autoDownloadNew && newEntries.isNotEmpty()) {
                    newEntries.forEach { entry ->
                        container.downloadWorkScheduler.enqueueDownload(
                            DownloadRequestSpec(
                                sourceUrl = entry.url,
                                title = entry.title,
                                mode = if (settings.dlEditorReadyMode) DownloadMode.EDITOR_READY else DownloadMode.BEST_VIDEO,
                                seriesIndex = entry.index
                            )
                        )
                        totalNewQueued++
                    }
                }

                val updatedIdsJson = JSONArray(entries.map { it.id }).toString()
                val statusLabel = when {
                    isFirstBaseline -> "تم الفهرسة المبدئية (${entries.size} فيديو)"
                    newEntries.isEmpty() -> "لا توجد إضافات جديدة (${entries.size} فيديو)"
                    else -> "رُصد ${newEntries.size} فيديو جديد (${entries.size} إجمالي)"
                }

                container.database.playlistWatchDao().updateWatchState(
                    id = watch.id,
                    count = entries.size,
                    knownIdsJson = updatedIdsJson,
                    status = statusLabel,
                    checkedAt = now
                )
            }.onFailure { err ->
                container.database.playlistWatchDao().updateWatchState(
                    id = watch.id,
                    count = watch.itemCount,
                    knownIdsJson = watch.knownEntryIdsJson,
                    status = "تعذر الفحص: ${err.localizedMessage ?: "خطأ شبكة"}",
                    checkedAt = now
                )
            }
        }

        if (totalNewQueued > 0) {
            container.taskCenterManager.finishTask(
                id = "playlist_watch_$now",
                taskType = "PLAYLIST_WATCH",
                title = "متابعة القوائم والقنوات",
                detail = "تمت إضافة $totalNewQueued فيديو جديد تلقائياً لطابور التنزيل.",
                success = true
            )
        }

        return Result.success()
    }

    private fun parseKnownIds(jsonStr: String): Set<String> {
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }.toSet()
        }.getOrDefault(emptySet())
    }
}
