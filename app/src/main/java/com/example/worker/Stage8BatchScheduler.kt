package com.example.worker

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.core.util.ActionDebouncer
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.data.editor.EditorAspectRatio
import com.example.data.stage8.BatchJobType
import com.example.data.stage8.CompressionResolutionPreset
import com.example.data.stage8.VideoCompressionCodec
import com.example.data.stage8.VideoSplitMode
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class Stage8BatchScheduler(private val context: Context) {

    private val workManager = WorkManager.getInstance(context.applicationContext)
    private val debouncer = ActionDebouncer(defaultWindowMs = 1_200L)
    private val recentJobIds = HashMap<String, UUID>()

    fun observeBatchJobs(): Flow<List<WorkInfo>> =
        workManager.getWorkInfosByTagFlow(Stage8BatchWorker.TAG_BATCH)

    fun checkPreflightSpace(uris: List<String>): StorageCheckResult {
        val totalInputBytes = uris.sumOf { StoragePreflightGuard.estimateInputSizeBytes(context, it) }
        return StoragePreflightGuard.checkSpace(
            targetDir = context.cacheDir,
            estimatedOutputBytes = totalInputBytes.coerceAtLeast(32L * 1024L * 1024L),
            minSafetyMarginMb = 64
        )
    }

    fun enqueueBatchCompression(
        uris: List<String>,
        codec: VideoCompressionCodec,
        resolutionPreset: CompressionResolutionPreset,
        bitrateKbps: Int,
        fps: Int,
        targetMb: Float?
    ): UUID {
        val data = Data.Builder()
            .putString(Stage8BatchWorker.KEY_JOB_TYPE, BatchJobType.COMPRESS_VIDEO.name)
            .putStringArray(Stage8BatchWorker.KEY_URIS, uris.toTypedArray())
            .putString(Stage8BatchWorker.KEY_CODEC, codec.name)
            .putString(Stage8BatchWorker.KEY_RES, resolutionPreset.name)
            .putInt(Stage8BatchWorker.KEY_BITRATE_KBPS, bitrateKbps)
            .putInt(Stage8BatchWorker.KEY_FPS, fps)
            .putFloat(Stage8BatchWorker.KEY_TARGET_MB, targetMb ?: -1f)
            .build()
        val fingerprint = "comp_${uris.joinToString(",")}_${codec.name}_${resolutionPreset.name}_${bitrateKbps}_$fps"
        return enqueueUnique(fingerprint, data)
    }

    fun enqueueMultiAspectBatch(uris: List<String>, aspects: List<EditorAspectRatio>): UUID {
        val data = Data.Builder()
            .putString(Stage8BatchWorker.KEY_JOB_TYPE, BatchJobType.MULTI_ASPECT_EXPORT.name)
            .putStringArray(Stage8BatchWorker.KEY_URIS, uris.toTypedArray())
            .putStringArray(Stage8BatchWorker.KEY_ASPECTS, aspects.map { it.name }.toTypedArray())
            .build()
        val fingerprint = "aspect_${uris.joinToString(",")}_${aspects.joinToString(",") { it.name }}"
        return enqueueUnique(fingerprint, data)
    }

    fun enqueueIntroOutroStampBatch(introUri: String?, outroUri: String?, mainUris: List<String>): UUID {
        val data = Data.Builder()
            .putString(Stage8BatchWorker.KEY_JOB_TYPE, BatchJobType.BATCH_INTRO_OUTRO.name)
            .putStringArray(Stage8BatchWorker.KEY_URIS, mainUris.toTypedArray())
            .putString(Stage8BatchWorker.KEY_INTRO_URI, introUri.orEmpty())
            .putString(Stage8BatchWorker.KEY_OUTRO_URI, outroUri.orEmpty())
            .build()
        val fingerprint = "stamp_${introUri.orEmpty()}_${outroUri.orEmpty()}_${mainUris.joinToString(",")}"
        return enqueueUnique(fingerprint, data)
    }

    fun enqueueSplitJob(
        sourceUri: String,
        mode: VideoSplitMode,
        customSec: Int,
        equalParts: Int,
        maxMb: Int,
        chaptersText: String
    ): UUID {
        val data = Data.Builder()
            .putString(Stage8BatchWorker.KEY_JOB_TYPE, BatchJobType.SPLIT_VIDEO.name)
            .putStringArray(Stage8BatchWorker.KEY_URIS, arrayOf(sourceUri))
            .putString(Stage8BatchWorker.KEY_SPLIT_MODE, mode.name)
            .putInt(Stage8BatchWorker.KEY_SPLIT_SEC, customSec)
            .putInt(Stage8BatchWorker.KEY_SPLIT_COUNT, equalParts)
            .putInt(Stage8BatchWorker.KEY_SPLIT_MB, maxMb)
            .putString(Stage8BatchWorker.KEY_CHAPTERS_TEXT, chaptersText)
            .build()
        val fingerprint = "split_${sourceUri}_${mode.name}_${customSec}_${equalParts}_$maxMb"
        return enqueueUnique(fingerprint, data)
    }

    fun enqueueFastStartBatch(uris: List<String>): UUID {
        val data = Data.Builder()
            .putString(Stage8BatchWorker.KEY_JOB_TYPE, BatchJobType.LOSSLESS_FAST_START.name)
            .putStringArray(Stage8BatchWorker.KEY_URIS, uris.toTypedArray())
            .build()
        val fingerprint = "faststart_${uris.joinToString(",")}"
        return enqueueUnique(fingerprint, data)
    }

    fun cancelAllBatchJobs() {
        synchronized(recentJobIds) {
            recentJobIds.clear()
        }
        workManager.cancelAllWorkByTag(Stage8BatchWorker.TAG_BATCH)
    }

    private fun enqueueUnique(fingerprint: String, data: Data): UUID {
        val uniqueName = "stage8_${fingerprint.hashCode().toUInt()}"
        synchronized(recentJobIds) {
            val prevId = recentJobIds[uniqueName]
            if (!debouncer.shouldAllow(uniqueName) && prevId != null) {
                return prevId
            }
        }
        val req = OneTimeWorkRequestBuilder<Stage8BatchWorker>()
            .setInputData(data)
            .addTag(Stage8BatchWorker.TAG_BATCH)
            .build()
        synchronized(recentJobIds) {
            recentJobIds[uniqueName] = req.id
        }
        workManager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, req)
        return req.id
    }
}
