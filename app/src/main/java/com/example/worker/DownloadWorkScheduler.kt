package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.core.util.ActionDebouncer
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.prefs.SettingsDataStore
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.remote.downloader.NetworkClientProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed interface EnqueueDownloadOutcome {
    data class Enqueued(val historyId: Long, val workerId: String) : EnqueueDownloadOutcome
    data class DuplicateDetected(val existing: DownloadHistoryEntity) : EnqueueDownloadOutcome
    data class Failed(val message: String) : EnqueueDownloadOutcome
}

class DownloadWorkScheduler(
    private val context: Context,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val settingsDataStore: SettingsDataStore
) {
    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }
    private val enqueueDebouncer = ActionDebouncer(defaultWindowMs = 1_200L)

    suspend fun enqueueDownload(spec: DownloadRequestSpec): EnqueueDownloadOutcome {
        val normalizedUrl = spec.sourceUrl.trim()
        if (normalizedUrl.isBlank()) {
            return EnqueueDownloadOutcome.Failed("الرابط فارغ")
        }
        val debounceKey = "${normalizedUrl}|${spec.mode.name}|${spec.selectedFormatId}"
        if (!enqueueDebouncer.shouldAllow(debounceKey)) {
            val existing = downloadHistoryDao.findExistingByUrlAndMode(normalizedUrl, spec.mode.name)
            return if (existing != null) {
                EnqueueDownloadOutcome.DuplicateDetected(existing)
            } else {
                EnqueueDownloadOutcome.Failed("الطلب قيد الإرسال بالفعل — انتظر لحظة")
            }
        }

        val spaceCheck = StoragePreflightGuard.checkSpace(
            targetDir = context.cacheDir,
            estimatedOutputBytes = 40L * 1024L * 1024L,
            minSafetyMarginMb = 64
        )
        if (spaceCheck is StorageCheckResult.Insufficient) {
            return EnqueueDownloadOutcome.Failed(spaceCheck.messageAr)
        }

        if (!spec.allowDuplicate) {
            val existing = downloadHistoryDao.findExistingByUrlAndMode(normalizedUrl, spec.mode.name)
                ?: spec.resolvedUrl.takeIf { it.isNotBlank() }?.let {
                    downloadHistoryDao.findExistingByUrlAndMode(it, spec.mode.name)
                }
            if (existing != null) {
                return EnqueueDownloadOutcome.DuplicateDetected(existing)
            }
        }

        val settings = settingsDataStore.settingsFlow.first()
        val platform = spec.platform.ifBlank { NetworkClientProvider.detectPlatformName(normalizedUrl) }
        val guessedTitle = spec.title.ifBlank {
            "تنزيل_${platform}_${System.currentTimeMillis() % 10000}"
        }
        val formatSummary = buildString {
            append(spec.mode.shortAr)
            if (spec.selectedFormatId.isNotBlank() && spec.selectedFormatId != "editor_ready_auto") {
                append(" • ").append(spec.selectedFormatId.substringBefore('|').take(16))
            }
            if (spec.clipStartSec != null && spec.clipEndSec != null) {
                append(" • قص ${spec.clipStartSec}-${spec.clipEndSec}ث")
            }
            if (spec.splitByChapters) {
                append(" • تقسيم فصول")
            }
        }

        val rowId = downloadHistoryDao.insert(
            DownloadHistoryEntity(
                title = guessedTitle,
                sourceUrl = normalizedUrl,
                resolvedUrl = spec.resolvedUrl,
                formatLabel = formatSummary,
                mode = spec.mode.name,
                platform = platform,
                thumbnailUrl = spec.thumbnailUrl,
                durationMs = spec.durationMs,
                status = "QUEUED"
            )
        )

        val inputData = Data.Builder()
            .putLong(DownloadWorker.KEY_HISTORY_ID, rowId)
            .putString(DownloadWorker.KEY_SOURCE_URL, normalizedUrl)
            .putString(DownloadWorker.KEY_RESOLVED_URL, spec.resolvedUrl)
            .putString(DownloadWorker.KEY_TITLE, guessedTitle)
            .putString(DownloadWorker.KEY_UPLOADER, spec.uploader)
            .putString(DownloadWorker.KEY_PLATFORM, platform)
            .putString(DownloadWorker.KEY_MODE, spec.mode.name)
            .putString(DownloadWorker.KEY_FORMAT_ID, spec.selectedFormatId)
            .putString(DownloadWorker.KEY_AUDIO_EXT, spec.audioFormat.ext)
            .putInt(DownloadWorker.KEY_CLIP_START, spec.clipStartSec ?: -1)
            .putInt(DownloadWorker.KEY_CLIP_END, spec.clipEndSec ?: -1)
            .putBoolean(DownloadWorker.KEY_SPLIT_CHAPTERS, spec.splitByChapters)
            .putBoolean(DownloadWorker.KEY_ALL_SUBTITLES, spec.downloadAllSubtitles)
            .putStringArray(DownloadWorker.KEY_SUBTITLE_LANGS, spec.selectedSubtitleLangs.toTypedArray())
            .putInt(DownloadWorker.KEY_SERIES_INDEX, spec.seriesIndex ?: -1)
            .putString(DownloadWorker.KEY_COOKIES, spec.cookieHeader)
            .putString(DownloadWorker.KEY_REFERER, spec.customReferer)
            .putInt(DownloadWorker.KEY_LIVE_MAX_SEC, spec.liveDurationLimitSec)
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.dlWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val requestBuilder = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .setConstraints(constraints)
            .addTag(TAG_VIDYOHATEK_DOWNLOAD)

        if (settings.dlScheduleDelayMinutes > 0) {
            requestBuilder.setInitialDelay(settings.dlScheduleDelayMinutes.toLong(), TimeUnit.MINUTES)
        }

        val workRequest = requestBuilder.build()
        val existingRow = downloadHistoryDao.getById(rowId)
        if (existingRow != null) {
            downloadHistoryDao.update(existingRow.copy(workerId = workRequest.id.toString()))
        }
        if (!spec.allowDuplicate) {
            val uniqueWorkName = "dl_${debounceKey.hashCode().toUInt()}"
            workManager.enqueueUniqueWork(uniqueWorkName, ExistingWorkPolicy.KEEP, workRequest)
        } else {
            workManager.enqueue(workRequest)
        }

        return EnqueueDownloadOutcome.Enqueued(rowId, workRequest.id.toString())
    }

    suspend fun resumeOrRetryDownload(existing: DownloadHistoryEntity): EnqueueDownloadOutcome {
        val parsedMode = runCatching {
            DownloadMode.valueOf(existing.mode)
        }.getOrDefault(DownloadMode.EDITOR_READY)

        val settings = settingsDataStore.settingsFlow.first()
        downloadHistoryDao.updateProgress(
            id = existing.id,
            status = "QUEUED",
            percent = existing.progressPercent,
            downloadedBytes = existing.downloadedBytes,
            totalBytes = existing.fileSizeBytes,
            speed = "استئناف...",
            eta = ""
        )

        val inputData = Data.Builder()
            .putLong(DownloadWorker.KEY_HISTORY_ID, existing.id)
            .putString(DownloadWorker.KEY_SOURCE_URL, existing.sourceUrl)
            .putString(DownloadWorker.KEY_RESOLVED_URL, existing.resolvedUrl)
            .putString(DownloadWorker.KEY_TITLE, existing.title)
            .putString(DownloadWorker.KEY_PLATFORM, existing.platform)
            .putString(DownloadWorker.KEY_MODE, parsedMode.name)
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (settings.dlWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .setConstraints(constraints)
            .addTag(TAG_VIDYOHATEK_DOWNLOAD)
            .build()

        downloadHistoryDao.update(existing.copy(status = "QUEUED", workerId = workRequest.id.toString(), errorMessage = ""))
        workManager.enqueue(workRequest)
        return EnqueueDownloadOutcome.Enqueued(existing.id, workRequest.id.toString())
    }

    suspend fun cancelDownload(item: DownloadHistoryEntity) {
        if (item.workerId.isNotBlank()) {
            runCatching { workManager.cancelWorkById(UUID.fromString(item.workerId)) }
        }
        downloadHistoryDao.updateFailure(item.id, "CANCELLED", "تم إلغاء التنزيل من المستخدم")
    }

    fun schedulePlaylistMonitor(intervalHours: Long = 6L, wifiOnly: Boolean = true) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<PlaylistMonitorWorker>(intervalHours.coerceAtLeast(1L), TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(TAG_PLAYLIST_WATCH)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PLAYLIST_MONITOR_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun triggerImmediatePlaylistCheck() {
        val req = OneTimeWorkRequestBuilder<PlaylistMonitorWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(TAG_PLAYLIST_WATCH)
            .build()
        workManager.enqueue(req)
    }

    companion object {
        const val TAG_VIDYOHATEK_DOWNLOAD = "vidyohatek_download"
        const val TAG_PLAYLIST_WATCH = "vidyohatek_playlist_watch"
        const val UNIQUE_PLAYLIST_MONITOR_WORK = "vidyohatek_periodic_playlist_monitor"

        private val concurrencyGate = Semaphore(permits = 4)

        suspend fun <T> runWithConcurrencyLimit(maxConcurrent: Int, block: suspend () -> T): T {
            val permitsNeeded = (5 - maxConcurrent.coerceIn(1, 4)).coerceIn(1, 4)
            var acquired = 0
            try {
                while (acquired < permitsNeeded) {
                    concurrencyGate.acquire()
                    acquired++
                }
                return block()
            } finally {
                repeat(acquired) {
                    concurrencyGate.release()
                }
            }
        }
    }
}
