package com.example.feature.downloader

import android.net.Uri
import com.example.data.local.db.ClipboardLinkDao
import com.example.data.local.db.ClipboardLinkEntity
import com.example.data.local.db.PlaylistWatchDao
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DownloadRequestSpec
import com.example.data.remote.downloader.NetworkClientProvider
import com.example.data.remote.downloader.YoutubeDlEngine
import com.example.data.repository.DownloaderGateway
import com.example.worker.DownloadWorkScheduler
import com.example.worker.EnqueueDownloadOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

internal class DownloaderPlaylistAndBatchDelegate(
    private val youtubeDlEngine: YoutubeDlEngine,
    private val downloadWorkScheduler: DownloadWorkScheduler,
    private val clipboardLinkDao: ClipboardLinkDao,
    private val playlistWatchDao: PlaylistWatchDao,
    private val downloaderGateway: DownloaderGateway,
    private val formState: MutableStateFlow<DownloaderFormState>
) {
    suspend fun enqueueWithDuplicateCheck(spec: DownloadRequestSpec) {
        when (val outcome = downloadWorkScheduler.enqueueDownload(spec)) {
            is EnqueueDownloadOutcome.Enqueued -> {
                formState.update { it.copy(selectedTab = 1, statusMessage = "بدأت جدولة التنزيل في الخلفية") }
            }
            is EnqueueDownloadOutcome.DuplicateDetected -> {
                formState.update { it.copy(duplicateExistingItem = outcome.existing, duplicatePendingSpec = spec) }
            }
            is EnqueueDownloadOutcome.Failed -> {
                formState.update { it.copy(statusMessage = outcome.message) }
            }
        }
    }

    suspend fun downloadEntirePlaylist(autoNumbering: Boolean) {
        val entries = formState.value.inspectedMedia?.playlistEntries.orEmpty()
        if (entries.isEmpty()) return
        val mode = formState.value.selectedMode
        var count = 0
        entries.forEach { entry ->
            val out = downloadWorkScheduler.enqueueDownload(
                DownloadRequestSpec(
                    sourceUrl = entry.url,
                    title = entry.title,
                    mode = mode,
                    seriesIndex = if (autoNumbering) entry.index else null
                )
            )
            if (out is EnqueueDownloadOutcome.Enqueued) count++
        }
        formState.update {
            it.copy(selectedTab = 1, statusMessage = "تمت إضافة $count فيديو من القائمة بالترقيم التلقائي")
        }
    }

    suspend fun importBatchFromTxtUri(uri: Uri) {
        val urls = downloaderGateway.extractLinksFromTextUri(uri)
        if (urls.isEmpty()) {
            formState.update { it.copy(statusMessage = "لم يُعثر على روابط صالحة داخل الملف النصي") }
            return
        }
        urls.take(40).forEach { url ->
            runCatching { clipboardLinkDao.upsert(ClipboardLinkEntity(url = url, sourceType = "BATCH_TXT")) }
        }
        formState.update { it.copy(batchImportedUrls = urls, statusMessage = "تم استيراد ${urls.size} رابطاً من ملف .txt") }
    }

    suspend fun enqueueBatchImportedUrls(autoNumbering: Boolean) {
        val urls = formState.value.batchImportedUrls
        if (urls.isEmpty()) return
        val mode = formState.value.selectedMode
        var queued = 0
        urls.forEachIndexed { idx, url ->
            val out = downloadWorkScheduler.enqueueDownload(
                DownloadRequestSpec(sourceUrl = url, mode = mode, seriesIndex = if (autoNumbering) idx + 1 else null)
            )
            if (out is EnqueueDownloadOutcome.Enqueued) queued++
        }
        formState.update {
            it.copy(batchImportedUrls = emptyList(), selectedTab = 1, statusMessage = "تمت جدولة $queued رابطاً من الدفعة للتحميل في الخلفية")
        }
    }

    suspend fun addPlaylistWatch(urlInput: String, settings: UserSettings) {
        val cleaned = urlInput.trim()
        if (cleaned.isBlank()) return
        formState.update { it.copy(isInspecting = true) }
        youtubeDlEngine.inspectPlaylistEntriesOnly(cleaned, settings).onSuccess { (title, entries) ->
            val idsJson = JSONArray(entries.map { it.id }).toString()
            playlistWatchDao.insert(
                PlaylistWatchEntity(
                    title = title,
                    playlistUrl = cleaned,
                    itemCount = entries.size,
                    autoDownloadNew = true,
                    wifiOnly = true,
                    knownEntryIdsJson = idsJson,
                    lastStatus = "مفهرسة (${entries.size} فيديو) • مراقبة على Wi-Fi"
                )
            )
            downloadWorkScheduler.schedulePlaylistMonitor(intervalHours = 6L, wifiOnly = true)
            formState.update { it.copy(isInspecting = false, statusMessage = "تمت إضافة \"$title\" لقائمة المتابعة التلقائية") }
        }.onFailure { err ->
            playlistWatchDao.insert(
                PlaylistWatchEntity(
                    title = NetworkClientProvider.detectPlatformName(cleaned),
                    playlistUrl = cleaned,
                    itemCount = 0,
                    autoDownloadNew = true,
                    wifiOnly = true,
                    lastStatus = "بانتظار فحص الشبكة"
                )
            )
            downloadWorkScheduler.schedulePlaylistMonitor(intervalHours = 6L, wifiOnly = true)
            formState.update {
                it.copy(isInspecting = false, statusMessage = "تم الحفظ للمتابعة (${err.localizedMessage ?: "سيُفحص عند الاتصال"})")
            }
        }
    }
}
