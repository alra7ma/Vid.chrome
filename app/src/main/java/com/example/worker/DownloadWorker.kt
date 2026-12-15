package com.example.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.VidyohatekApp
import com.example.data.model.AudioTargetFormat
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.ExecutedDownloadOutput
import com.example.data.model.TaskCategory
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class DownloadProgressUpdate(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speed: String,
    val eta: String
)

class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? VidyohatekApp)?.container ?: return Result.failure()
        val historyId = inputData.getLong(KEY_HISTORY_ID, -1L)
        val sourceUrl = inputData.getString(KEY_SOURCE_URL).orEmpty()
        if (historyId <= 0L || sourceUrl.isBlank()) return Result.failure()

        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "جاري التنزيل..." }
        val mode = runCatching {
            DownloadMode.valueOf(inputData.getString(KEY_MODE).orEmpty())
        }.getOrDefault(DownloadMode.EDITOR_READY)
        val audioFmt = runCatching {
            val ext = inputData.getString(KEY_AUDIO_EXT).orEmpty()
            AudioTargetFormat.entries.first { it.ext.equals(ext, true) }
        }.getOrDefault(AudioTargetFormat.M4A)

        val clipStart = inputData.getInt(KEY_CLIP_START, -1).takeIf { it >= 0 }
        val clipEnd = inputData.getInt(KEY_CLIP_END, -1).takeIf { it > 0 }
        val seriesIndex = inputData.getInt(KEY_SERIES_INDEX, -1).takeIf { it > 0 }

        val spec = DownloadRequestSpec(
            sourceUrl = sourceUrl,
            resolvedUrl = inputData.getString(KEY_RESOLVED_URL).orEmpty(),
            title = title,
            uploader = inputData.getString(KEY_UPLOADER).orEmpty(),
            platform = inputData.getString(KEY_PLATFORM).orEmpty(),
            mode = mode,
            selectedFormatId = inputData.getString(KEY_FORMAT_ID).orEmpty(),
            audioFormat = audioFmt,
            clipStartSec = clipStart,
            clipEndSec = clipEnd,
            splitByChapters = inputData.getBoolean(KEY_SPLIT_CHAPTERS, false),
            downloadAllSubtitles = inputData.getBoolean(KEY_ALL_SUBTITLES, false),
            selectedSubtitleLangs = inputData.getStringArray(KEY_SUBTITLE_LANGS)?.toList().orEmpty(),
            seriesIndex = seriesIndex,
            cookieHeader = inputData.getString(KEY_COOKIES).orEmpty(),
            customReferer = inputData.getString(KEY_REFERER).orEmpty(),
            liveDurationLimitSec = inputData.getInt(KEY_LIVE_MAX_SEC, 300),
            allowDuplicate = true
        )

        ensureNotificationChannel()
        val notifId = NOTIF_ID_BASE + (historyId % 5000).toInt()
        runCatching { setForeground(buildForegroundInfo(notifId, title, 0, "جاري التحضير...")) }

        val taskId = "dl_worker_$historyId"
        container.taskCenterManager.startTask(
            id = taskId,
            title = "تنزيل: $title",
            detail = sourceUrl,
            category = TaskCategory.REMOTE_DOWNLOAD,
            indeterminate = false
        )

        val settings = container.settingsDataStore.settingsFlow.first()
        val processId = "yt_${historyId}_${id.toString().take(8)}"

        container.database.downloadHistoryDao().updateProgress(
            id = historyId,
            status = "DOWNLOADING",
            percent = 1,
            downloadedBytes = 0L,
            totalBytes = 0L,
            speed = "بدء الاتصال...",
            eta = ""
        )

        val execOutcome: kotlin.Result<ExecutedDownloadOutput> =
            DownloadWorkScheduler.runWithConcurrencyLimit(settings.dlMaxConcurrent) {
                if (isStopped) {
                    return@runWithConcurrencyLimit kotlin.Result.failure(IllegalStateException("تم إلغاء التنزيل"))
                }
                coroutineScope {
                    val progressChannel = Channel<DownloadProgressUpdate>(Channel.CONFLATED)
                    val progressJob = launch {
                        for (update in progressChannel) {
                            container.database.downloadHistoryDao().updateProgress(
                                id = historyId,
                                status = "DOWNLOADING",
                                percent = update.percent,
                                downloadedBytes = update.downloadedBytes,
                                totalBytes = update.totalBytes,
                                speed = update.speed,
                                eta = update.eta
                            )
                        }
                    }
                    try {
                        container.youtubeDlEngine.executeDownload(
                            spec = spec,
                            settings = settings,
                            processId = processId,
                            isCancelled = { isStopped },
                            onProgress = { pct, dlBytes, totalBytes, speed, eta ->
                                progressChannel.trySend(
                                    DownloadProgressUpdate(pct, dlBytes, totalBytes, speed, eta)
                                )
                                val statusSub = listOfNotNull(
                                    "$pct%",
                                    speed.takeIf { it.isNotBlank() },
                                    eta.takeIf { it.isNotBlank() }?.let { "متبقي $it" }
                                ).joinToString(" • ")

                                container.taskCenterManager.updateTask(
                                    taskId,
                                    (pct / 100f).coerceIn(0f, 1f),
                                    statusSub
                                )
                                updateNotification(notifId, title, pct, statusSub)
                            }
                        )
                    } finally {
                        progressChannel.close()
                        progressJob.join()
                    }
                }
            }

        val notifMgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        return execOutcome.fold(
            onSuccess = { out ->
                container.database.downloadHistoryDao().updateDownloadResult(
                    id = historyId,
                    status = "COMPLETED",
                    localUri = out.primaryLocalUri,
                    sizeBytes = out.totalBytes
                )
                container.mediaRepository.refreshVideos()
                container.taskCenterManager.finishTask(
                    id = taskId,
                    taskType = "DOWNLOAD",
                    title = "اكتمال تنزيل: ${out.finalFileName.ifBlank { title }}",
                    detail = buildString {
                        append("تم الحفظ بنجاح")
                        if (out.subtitleUris.isNotEmpty()) append(" (+ ${out.subtitleUris.size} ترجمة SRT)")
                        if (out.extraPartUris.isNotEmpty()) append(" (+ ${out.extraPartUris.size} فصل إضافي)")
                    },
                    success = true
                )
                notifMgr.notify(notifId, buildCompletedNotification(title, out.subtitleUris.size))
                Result.success()
            },
            onFailure = { err ->
                if (isStopped) {
                    container.youtubeDlEngine.cancelProcess(processId)
                    container.database.downloadHistoryDao().updateFailure(historyId, "CANCELLED", "تم إيقاف/إلغاء التنزيل")
                    container.taskCenterManager.finishTask(
                        id = taskId,
                        taskType = "DOWNLOAD",
                        title = "إلغاء تنزيل: $title",
                        detail = "تم إيقاف العملية بناءً على طلبك",
                        success = false
                    )
                    Result.failure()
                } else {
                    val msg = err.localizedMessage ?: "تعذر إتمام التنزيل"
                    container.database.downloadHistoryDao().updateFailure(historyId, "FAILED", msg)
                    container.taskCenterManager.finishTask(
                        id = taskId,
                        taskType = "DOWNLOAD",
                        title = "فشل تنزيل: $title",
                        detail = msg,
                        success = false
                    )
                    notifMgr.notify(notifId, buildFailedNotification(title, msg))
                    Result.failure()
                }
            }
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "تنزيلات فيديوهاتك",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعارات متابعة التقدم والتنزيل في الخلفية"
            }
            mgr.createNotificationChannel(ch)
        }
    }

    private fun buildForegroundInfo(notifId: Int, title: String, pct: Int, detail: String): ForegroundInfo {
        val notification = buildProgressNotification(title, pct, detail)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun buildProgressNotification(title: String, pct: Int, detail: String): Notification {
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail.ifBlank { "جاري التنزيل..." })
            .setProgress(100, pct.coerceIn(0, 100), pct <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء", cancelIntent)
            .build()
    }

    private fun updateNotification(notifId: Int, title: String, pct: Int, detail: String) {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(notifId, buildProgressNotification(title, pct, detail))
    }

    private fun buildCompletedNotification(title: String, subsCount: Int): Notification {
        val subText = if (subsCount > 0) "اكتمل الحفظ + $subsCount ترجمة SRT" else "اكتمل التحميل والحفظ في جهازك"
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(subText)
            .setAutoCancel(true)
            .build()
    }

    private fun buildFailedNotification(title: String, errorMsg: String): Notification {
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("تعذر تنزيل: $title")
            .setContentText(errorMsg.take(80))
            .setAutoCancel(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "vidyohatek_downloads_channel"
        private const val NOTIF_ID_BASE = 4100

        const val KEY_HISTORY_ID = "history_id"
        const val KEY_SOURCE_URL = "source_url"
        const val KEY_RESOLVED_URL = "resolved_url"
        const val KEY_TITLE = "title"
        const val KEY_UPLOADER = "uploader"
        const val KEY_PLATFORM = "platform"
        const val KEY_MODE = "mode"
        const val KEY_FORMAT_ID = "format_id"
        const val KEY_AUDIO_EXT = "audio_ext"
        const val KEY_CLIP_START = "clip_start"
        const val KEY_CLIP_END = "clip_end"
        const val KEY_SPLIT_CHAPTERS = "split_chapters"
        const val KEY_ALL_SUBTITLES = "all_subtitles"
        const val KEY_SUBTITLE_LANGS = "subtitle_langs"
        const val KEY_SERIES_INDEX = "series_index"
        const val KEY_COOKIES = "cookies"
        const val KEY_REFERER = "referer"
        const val KEY_LIVE_MAX_SEC = "live_max_sec"
    }
}
