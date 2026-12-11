package com.example.data.stage8

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.PcmAudioBuffer
import com.example.data.editor.EditorAspectRatio
import com.example.domain.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object BeatSyncDetector {

    /**
     * Analyzes PCM audio energy flux on 20ms windows to detect musical beats & BPM.
     */
    fun detectBeatsFromPcm(
        buffer: PcmAudioBuffer,
        maxBeats: Int = 64
    ): BeatSyncAnalysis {
        val n = buffer.frameCount
        val sr = buffer.sampleRate.coerceAtLeast(8000)
        val win = (sr / 50).coerceAtLeast(64) // 20ms window
        val frameCount = n / win
        if (frameCount < 4) {
            return BeatSyncAnalysis(detectedBpm = 100, beatTimestampsMs = listOf(0L, 600L, 1200L), energyPeaksCount = 0)
        }

        val energies = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            val from = f * win
            val to = min(n, from + win)
            var sumSq = 0.0
            for (i in from until to) {
                val m = 0.5f * (buffer.left[i] + buffer.right[i])
                sumSq += m * m
            }
            energies[f] = sqrt(sumSq / (to - from).coerceAtLeast(1)).toFloat()
        }

        // Half-wave rectified energy flux
        val flux = FloatArray(frameCount)
        for (f in 1 until frameCount) {
            flux[f] = max(0f, energies[f] - energies[f - 1])
        }

        val beats = mutableListOf<Long>()
        val refractoryFrames = 14 // 280ms (~214 BPM ceiling)
        var lastBeatFrame = -refractoryFrames

        for (f in 2 until frameCount - 1) {
            val lo = max(0, f - 15)
            val hi = min(frameCount, f + 15)
            var avg = 0f
            for (k in lo until hi) avg += flux[k]
            avg /= (hi - lo).coerceAtLeast(1)

            val threshold = max(0.012f, avg * 1.65f)
            if (flux[f] > threshold &&
                flux[f] >= flux[f - 1] &&
                flux[f] >= flux[f + 1] &&
                (f - lastBeatFrame) >= refractoryFrames
            ) {
                beats += f * 20L
                lastBeatFrame = f
                if (beats.size >= maxBeats) break
            }
        }

        val bpm = if (beats.size >= 2) {
            val intervals = beats.zipWithNext { a, b -> (b - a).coerceIn(280L, 1500L) }.sorted()
            val medianMs = intervals[intervals.size / 2]
            (60_000.0 / medianMs.toDouble()).roundToInt().coerceIn(55, 195)
        } else 100

        return BeatSyncAnalysis(
            detectedBpm = bpm,
            beatTimestampsMs = beats,
            energyPeaksCount = beats.size
        )
    }

    /**
     * Maps slide durations cleanly onto detected musical beat timestamps.
     */
    fun alignSlideDurationsToBeats(
        slideCount: Int,
        beatTimestampsMs: List<Long>,
        fallbackDurationMs: Long = 2200L
    ): List<Long> {
        if (slideCount <= 0) return emptyList()
        if (beatTimestampsMs.size < 2) return List(slideCount) { fallbackDurationMs }

        // Group beats so each slide spans ~2 to 4 beats cleanly (>= 900ms per slide)
        val chosenMarkers = mutableListOf(0L)
        var lastMark = 0L
        for (bt in beatTimestampsMs) {
            if (bt - lastMark >= 1100L) {
                chosenMarkers += bt
                lastMark = bt
            }
        }
        val durations = mutableListOf<Long>()
        for (i in 0 until slideCount) {
            val dur = if (i + 1 < chosenMarkers.size) {
                (chosenMarkers[i + 1] - chosenMarkers[i]).coerceIn(900L, 5000L)
            } else {
                fallbackDurationMs
            }
            durations += dur
        }
        return durations
    }
}

@OptIn(UnstableApi::class)
class AutoFolderHighlightPlanner(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {

    fun scanSafFolderVideos(treeUriString: String): List<VideoItem> {
        if (treeUriString.isBlank()) return emptyList()
        val tree = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) }.getOrNull()
            ?: return emptyList()
        val results = mutableListOf<VideoItem>()
        tree.listFiles().forEach { doc ->
            val mime = doc.type.orEmpty()
            val name = doc.name.orEmpty()
            val isVideo = mime.startsWith("video/") ||
                name.endsWith(".mp4", true) ||
                name.endsWith(".mkv", true) ||
                name.endsWith(".mov", true)
            if (doc.isFile && isVideo) {
                val dur = probeDurationMs(doc.uri)
                results += VideoItem(
                    id = doc.uri.toString().hashCode().toLong(),
                    uriString = doc.uri.toString(),
                    title = name.ifBlank { "فيديو" },
                    durationMs = dur,
                    sizeBytes = doc.length(),
                    width = 1280,
                    height = 720,
                    dateModifiedSec = doc.lastModified() / 1000L,
                    mimeType = mime.ifBlank { "video/mp4" },
                    folderName = tree.name ?: "مجلد",
                    formatLabel = name.substringAfterLast('.', "MP4").uppercase()
                )
            }
        }
        return results.sortedByDescending { it.durationMs }
    }

    /**
     * Plans multi-clip highlight reel segments from folder videos to hit [targetDurationSec].
     */
    fun planHighlightSegments(
        videos: List<VideoItem>,
        targetDurationSec: Int = 30
    ): List<HighlightSegmentPlan> {
        if (videos.isEmpty()) return emptyList()
        val targetMs = targetDurationSec.coerceIn(10, 120) * 1000L
        val validVideos = videos.filter { it.durationMs >= 1200L }.ifEmpty { videos }
        val maxSegments = min(14, max(validVideos.size, (targetMs / 2500L).toInt()))
        val perClipMs = (targetMs / maxSegments.coerceAtLeast(1)).coerceIn(1800L, 4200L)

        val plan = mutableListOf<HighlightSegmentPlan>()
        var accumulatedMs = 0L
        var videoIdx = 0
        var pass = 0

        while (accumulatedMs < targetMs && plan.size < maxSegments) {
            val video = validVideos[videoIdx % validVideos.size]
            val dur = video.durationMs.coerceAtLeast(2500L)
            // Pick energetic 35% & 68% points across passes to avoid boring static intro tails
            val anchorFrac = if (pass % 2 == 0) 0.35 else 0.68
            val start = ((dur * anchorFrac).toLong()).coerceIn(0L, max(0L, dur - perClipMs))
            val end = min(dur, start + min(perClipMs, targetMs - accumulatedMs + 200L))
            if (end - start >= 800L) {
                plan += HighlightSegmentPlan(
                    sourceUri = video.uriString,
                    title = video.title,
                    startMs = start,
                    endMs = end,
                    motionScore = 0.85f
                )
                accumulatedMs += (end - start)
            }
            videoIdx++
            if (videoIdx % validVideos.size == 0) pass++
            if (pass > 4) break
        }
        return plan
    }

    suspend fun exportHighlightReel(
        segments: List<HighlightSegmentPlan>,
        aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
        musicUriString: String = "",
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> {
        if (segments.isEmpty()) return Result.failure(IllegalArgumentException("لا توجد مقاطع لإنشاء الملخص"))

        val workDir = File(context.cacheDir, "highlight_${System.currentTimeMillis()}").apply { mkdirs() }
        val outName = "HighlightReel_${System.currentTimeMillis()}.mp4"
        val outMp4 = File(workDir, outName)

        return try {
            val editedItems = segments.map { seg ->
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(seg.sourceUri))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(seg.startMs.coerceAtLeast(0L))
                            .setEndPositionMs(seg.endMs.coerceAtLeast(seg.startMs + 500L))
                            .build()
                    )
                    .build()
                EditedMediaItem.Builder(item)
                    .apply { if (musicUriString.isNotBlank()) setRemoveAudio(true) }
                    .build()
            }

            val sequences = mutableListOf<EditedMediaItemSequence>()
            sequences += EditedMediaItemSequence(editedItems)

            if (musicUriString.isNotBlank()) {
                val totalMs = segments.sumOf { it.endMs - it.startMs }.coerceAtLeast(2000L)
                val audioItem = MediaItem.Builder()
                    .setUri(Uri.parse(musicUriString))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(totalMs)
                            .build()
                    )
                    .build()
                sequences += EditedMediaItemSequence(
                    listOf(EditedMediaItem.Builder(audioItem).setRemoveVideo(true).build())
                )
            }

            val globalEffects = mutableListOf<Effect>()
            if (aspectRatio != EditorAspectRatio.FREE) {
                globalEffects += Presentation.createForAspectRatio(
                    aspectRatio.ratioFloat,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            }

            val composition = Composition.Builder(sequences)
                .setEffects(Effects(emptyList(), globalEffects))
                .build()

            val txRes = withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Result<Unit>> { cont ->
                    val transformer = Transformer.Builder(context)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(Result.success(Unit))
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (cont.isActive) cont.resume(Result.failure(exportException))
                            }
                        })
                        .build()

                    transformer.start(composition, outMp4.absolutePath)
                    val holder = ProgressHolder()
                    val poller = CoroutineScope(Dispatchers.Main).launch {
                        while (isActive && cont.isActive) {
                            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(holder.progress.coerceIn(0, 99))
                            }
                            delay(250L)
                        }
                    }
                    cont.invokeOnCancellation {
                        poller.cancel()
                        transformer.cancel()
                    }
                }
            }

            if (txRes.isFailure || !outMp4.exists() || outMp4.length() == 0L) {
                throw txRes.exceptionOrNull() ?: IllegalStateException("تعذر تصدير الملخص التلقائي")
            }

            val savedUri = withContext(Dispatchers.IO) {
                losslessTools.saveVideoOrContainerToStorage(outMp4, outName, "video/mp4", saveFolderUri)
            } ?: throw IllegalStateException("تعذر حفظ الملخص التلقائي")

            Result.success(
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(outName),
                    totalOutputBytes = outMp4.length(),
                    note = "تم تجميع ${segments.size} لقطات مميزة من المجلد بنجاح"
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun probeDurationMs(uri: Uri): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 8000L
        } catch (_: Throwable) {
            8000L
        } finally {
            runCatching { mmr.release() }
        }
    }
}
