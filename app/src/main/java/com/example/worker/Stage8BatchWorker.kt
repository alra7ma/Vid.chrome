package com.example.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.VidyohatekApp
import com.example.data.editor.EditorAspectRatio
import com.example.data.stage8.BatchJobType
import com.example.data.stage8.CompressionResolutionPreset
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage8.VideoCompressionCodec
import com.example.data.stage8.VideoSplitMode
import com.example.data.tasks.TaskCategory
import kotlinx.coroutines.flow.first
import java.util.UUID

class Stage8BatchWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? VidyohatekApp)?.container ?: return Result.failure()
        val jobType = runCatching {
            BatchJobType.valueOf(inputData.getString(KEY_JOB_TYPE).orEmpty())
        }.getOrDefault(BatchJobType.COMPRESS_VIDEO)
        val uris = inputData.getStringArray(KEY_URIS)?.toList().orEmpty()
        if (uris.isEmpty()) return Result.failure()

        ensureChannel()
        val notifId = NOTIF_ID_BASE + (UUID.randomUUID().hashCode() and 0x0FFF)
        runCatching { setForeground(buildForeground(notifId, jobType.labelAr, "جاري التنفيذ في الخلفية...")) }

        val taskId = "batch_${id.toString().take(8)}"
        container.taskCenterManager.startTask(
            id = taskId,
            title = jobType.labelAr,
            detail = "${uris.size} ملف",
            category = TaskCategory.BATCH_COMPRESS,
            indeterminate = false
        )

        val saveFolder = container.studioRepository.settings.first().saveFolderUri
        val outcome: kotlin.Result<LosslessOperationOutput> = when (jobType) {
            BatchJobType.COMPRESS_VIDEO -> {
                val codec = runCatching { VideoCompressionCodec.valueOf(inputData.getString(KEY_CODEC).orEmpty()) }
                    .getOrDefault(VideoCompressionCodec.H264_AVC)
                val resPreset = runCatching { CompressionResolutionPreset.valueOf(inputData.getString(KEY_RES).orEmpty()) }
                    .getOrDefault(CompressionResolutionPreset.P720)
                val bitrateKbps = inputData.getInt(KEY_BITRATE_KBPS, 2500)
                val fps = inputData.getInt(KEY_FPS, 30)
                val targetMb = inputData.getFloat(KEY_TARGET_MB, -1f).takeIf { it > 0f }

                val allUris = mutableListOf<String>()
                val allNames = mutableListOf<String>()
                var sumBytes = 0L
                var lastErr: Throwable? = null

                uris.forEachIndexed { idx, uri ->
                    if (isStopped) return@forEachIndexed
                    val r = container.smartCompressorEngine.compressVideo(
                        sourceUriString = uri,
                        codec = codec,
                        resolutionPreset = resPreset,
                        manualVideoBitrateKbps = bitrateKbps,
                        targetFps = fps,
                        targetFileSizeMb = targetMb,
                        saveFolderUri = saveFolder,
                        onProgress = { pct ->
                            val overall = ((idx * 100) + pct) / uris.size.coerceAtLeast(1)
                            container.taskCenterManager.updateTask(taskId, overall / 100f, "ضغط ${idx + 1}/${uris.size} ($pct%)")
                        }
                    )
                    r.onSuccess { out ->
                        allUris += out.outputUris
                        allNames += out.outputNames
                        sumBytes += out.totalOutputBytes
                    }.onFailure { lastErr = it }
                }
                if (allUris.isNotEmpty()) {
                    kotlin.Result.success(LosslessOperationOutput(allUris, allNames, sumBytes, "اكتمل ضغط ${allUris.size} فيديو في الخلفية"))
                } else {
                    kotlin.Result.failure(lastErr ?: IllegalStateException("فشل الضغط الجماعي"))
                }
            }

            BatchJobType.MULTI_ASPECT_EXPORT -> {
                val aspectNames = inputData.getStringArray(KEY_ASPECTS)?.toList().orEmpty()
                val aspects = aspectNames.mapNotNull { name -> runCatching { EditorAspectRatio.valueOf(name) }.getOrNull() }
                    .ifEmpty { listOf(EditorAspectRatio.RATIO_16_9, EditorAspectRatio.RATIO_9_16, EditorAspectRatio.RATIO_1_1) }
                container.smartCompressorEngine.exportMultiAspectBatch(uris, aspects, saveFolder) { done, total, lbl ->
                    container.taskCenterManager.updateTask(taskId, done.toFloat() / total.coerceAtLeast(1), lbl)
                }
            }

            BatchJobType.BATCH_INTRO_OUTRO -> {
                val intro = inputData.getString(KEY_INTRO_URI)
                val outro = inputData.getString(KEY_OUTRO_URI)
                container.smartCompressorEngine.batchStampIntroOutro(intro, outro, uris, saveFolder) { done, total ->
                    container.taskCenterManager.updateTask(taskId, done.toFloat() / total.coerceAtLeast(1), "ختم $done/$total")
                }
            }

            BatchJobType.SPLIT_VIDEO -> {
                val mode = runCatching { VideoSplitMode.valueOf(inputData.getString(KEY_SPLIT_MODE).orEmpty()) }
                    .getOrDefault(VideoSplitMode.STATUS_30S)
                container.losslessVideoToolsEngine.splitVideoMultiMode(
                    sourceUriString = uris.first(),
                    mode = mode,
                    customSeconds = inputData.getInt(KEY_SPLIT_SEC, 30),
                    equalPartsCount = inputData.getInt(KEY_SPLIT_COUNT, 3),
                    maxPartSizeMb = inputData.getInt(KEY_SPLIT_MB, 20),
                    chaptersText = inputData.getString(KEY_CHAPTERS_TEXT).orEmpty(),
                    saveFolderUri = saveFolder,
                    onProgress = { pct -> container.taskCenterManager.updateTask(taskId, pct / 100f) }
                )
            }

            BatchJobType.LOSSLESS_FAST_START -> {
                val allUris = mutableListOf<String>()
                val allNames = mutableListOf<String>()
                var sumBytes = 0L
                uris.forEachIndexed { idx, uri ->
                    container.losslessVideoToolsEngine.optimizeMp4FastStart(uri, saveFolder).onSuccess { out ->
                        allUris += out.outputUris
                        allNames += out.outputNames
                        sumBytes += out.totalOutputBytes
                    }
                    container.taskCenterManager.updateTask(taskId, (idx + 1).toFloat() / uris.size)
                }
                if (allUris.isNotEmpty()) kotlin.Result.success(LosslessOperationOutput(allUris, allNames, sumBytes))
                else kotlin.Result.failure(IllegalStateException("فشل تحسين Fast-Start"))
            }
        }

        return outcome.fold(
            onSuccess = { out ->
                container.taskCenterManager.finishTask(taskId, "BATCH_COMPRESS", jobType.labelAr, out.note ?: "تم بنجاح", true)
                Result.success(
                    Data.Builder()
                        .putStringArray(KEY_OUT_URIS, out.outputUris.toTypedArray())
                        .putString(KEY_OUT_NOTE, out.note.orEmpty())
                        .build()
                )
            },
            onFailure = { err ->
                container.taskCenterManager.finishTask(taskId, "BATCH_COMPRESS", "فشل: ${jobType.labelAr}", err.message ?: "", false)
                Result.failure(Data.Builder().putString(KEY_OUT_NOTE, err.message ?: "خطأ غير متوقع").build())
            }
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "معالجة وضغط الفيديو بالخلفية", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    private fun buildForeground(notifId: Int, title: String, detail: String): ForegroundInfo {
        val notif: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setProgress(100, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notif)
        }
    }

    companion object {
        const val CHANNEL_ID = "vidyohatek_stage8_batch"
        private const val NOTIF_ID_BASE = 8400
        const val TAG_BATCH = "stage8_batch_work"

        const val KEY_JOB_TYPE = "job_type"
        const val KEY_URIS = "uris"
        const val KEY_CODEC = "codec"
        const val KEY_RES = "res"
        const val KEY_BITRATE_KBPS = "bitrate_kbps"
        const val KEY_FPS = "fps"
        const val KEY_TARGET_MB = "target_mb"
        const val KEY_ASPECTS = "aspects"
        const val KEY_INTRO_URI = "intro_uri"
        const val KEY_OUTRO_URI = "outro_uri"
        const val KEY_SPLIT_MODE = "split_mode"
        const val KEY_SPLIT_SEC = "split_sec"
        const val KEY_SPLIT_COUNT = "split_count"
        const val KEY_SPLIT_MB = "split_mb"
        const val KEY_CHAPTERS_TEXT = "chapters_text"

        const val KEY_OUT_URIS = "out_uris"
        const val KEY_OUT_NOTE = "out_note"
    }
}
