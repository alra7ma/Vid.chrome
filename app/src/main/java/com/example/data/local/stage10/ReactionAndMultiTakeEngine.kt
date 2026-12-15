package com.example.data.local.stage10

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.example.core.util.suspendRunCatching
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.ReactionLayoutMode
import com.example.data.model.SceneTakeRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * Stage 10 Reaction Video Merger + Multi-Take Prompter Scene Store & Media3 Auto-Merger.
 */
class ReactionAndMultiTakeEngine(
    private val context: Context,
    private val audioEngine: AudioCodecAndTagEngine,
    private val losslessTools: LosslessVideoToolsEngine
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun loadTakesForScript(scriptId: Long): List<SceneTakeRecord> {
        val file = takeFileForScript(scriptId)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SceneTakeRecord>>(file.readText())
        }.getOrDefault(emptyList())
    }

    fun saveTakeForScript(scriptId: Long, record: SceneTakeRecord): List<SceneTakeRecord> {
        val existing = loadTakesForScript(scriptId)
            .filterNot { it.sceneId == record.sceneId }
            .toMutableList()
        existing.add(record)
        takeFileForScript(scriptId).writeText(json.encodeToString(existing))
        return existing
    }

    fun clearTakesForScript(scriptId: Long) {
        takeFileForScript(scriptId).delete()
    }

    private fun takeFileForScript(scriptId: Long): File {
        val dir = File(context.filesDir, "prompter_takes").apply { mkdirs() }
        return File(dir, "script_$scriptId.json")
    }

    /**
     * Merges recorded Teleprompter scene takes sequentially into a single MP4 via Media3 Transformer.
     */
    @OptIn(UnstableApi::class)
    suspend fun mergeSceneTakesWithMedia3(
        takes: List<SceneTakeRecord>,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.Main) {
        suspendRunCatching {
            require(takes.isNotEmpty()) { "سجّل مشهداً واحداً على الأقل قبل الدمج" }
            val outDir = File(context.cacheDir, "prompter_merge_${System.currentTimeMillis()}").apply { mkdirs() }
            val mergedTmp = File(outDir, "MergedScenes.mp4")

            try {
                val editedItems = takes.map { take ->
                    val uri = if (take.videoPath.isNotBlank() && File(take.videoPath).exists()) {
                        Uri.fromFile(File(take.videoPath))
                    } else {
                        Uri.parse(take.videoUriString)
                    }
                    EditedMediaItem.Builder(MediaItem.fromUri(uri)).build()
                }
                val sequence = EditedMediaItemSequence.Builder(editedItems).build()
                val composition = Composition.Builder(listOf(sequence)).build()

                suspendCancellableCoroutine { cont ->
                    val transformer = Transformer.Builder(context)
                        .setLooper(Looper.getMainLooper())
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        })
                        .build()
                    transformer.start(composition, mergedTmp.absolutePath)
                    cont.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post { transformer.cancel() }
                    }
                }

                val finalName = "PrompterMerge_${System.currentTimeMillis()}.mp4"
                val savedUri = withContext(Dispatchers.IO) {
                    losslessTools.saveVideoOrContainerToStorage(mergedTmp, finalName, "video/mp4", saveFolderUri)
                } ?: throw IllegalStateException("تعذر حفظ الفيديو المدمج")

                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(finalName),
                    totalOutputBytes = mergedTmp.length(),
                    note = "تم دمج ${takes.size} مشاهد في فيديو واحد بنجاح"
                )
            } finally {
                withContext(Dispatchers.IO) { outDir.deleteRecursively() }
            }
        }
    }

    /**
     * Merges a base local video + recorded front-camera reaction video into a synchronized
     * PiP or Side-by-Side MP4 with mixed dual-track audio.
     */
    suspend fun mergeReactionVideo(
        sourceVideoUri: String,
        reactionCameraPath: String,
        layoutMode: ReactionLayoutMode,
        sourceAudioGain: Float = 0.72f,
        reactionMicGain: Float = 1.15f,
        saveFolderUri: String = "",
        onProgress: (Int) -> Unit = {}
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val workDir = File(context.cacheDir, "reaction_merge_${System.currentTimeMillis()}").apply { mkdirs() }
            val srcRet = MediaMetadataRetriever()
            val camRet = MediaMetadataRetriever()
            try {
                if (sourceVideoUri.startsWith("/")) {
                    srcRet.setDataSource(sourceVideoUri)
                } else {
                    srcRet.setDataSource(context, Uri.parse(sourceVideoUri))
                }
                camRet.setDataSource(reactionCameraPath)

                val srcDur = srcRet.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
                val camDur = camRet.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
                val durationMs = minOf(srcDur, camDur).coerceIn(1000L, 90_000L)

                val outW = if (layoutMode == ReactionLayoutMode.SIDE_BY_SIDE) 1280 else 720
                val outH = if (layoutMode == ReactionLayoutMode.SIDE_BY_SIDE) 720 else 1280
                val fps = 20
                val totalFrames = ((durationMs / 1000.0) * fps).roundToInt().coerceAtLeast(1)

                onProgress(5)
                val mixedAudioFile = ReactionCompositeMuxer.mixDualAudioToM4a(
                    audioEngine = audioEngine,
                    sourceUri = sourceVideoUri,
                    reactionPath = reactionCameraPath,
                    sourceGain = sourceAudioGain,
                    reactionGain = reactionMicGain,
                    workDir = workDir
                )
                onProgress(20)

                val outMp4 = File(workDir, "Reaction_${System.currentTimeMillis()}.mp4")
                ReactionCompositeMuxer.encodeCompositeVideo(
                    srcRet = srcRet,
                    camRet = camRet,
                    outFile = outMp4,
                    mixedAudioM4a = mixedAudioFile,
                    outW = outW,
                    outH = outH,
                    fps = fps,
                    totalFrames = totalFrames,
                    layoutMode = layoutMode,
                    onProgress = { p -> onProgress(20 + (p * 75) / 100) }
                )

                val finalName = "Reaction_${System.currentTimeMillis()}.mp4"
                val savedUri = losslessTools.saveVideoOrContainerToStorage(outMp4, finalName, "video/mp4", saveFolderUri)
                    ?: throw IllegalStateException("تعذر حفظ فيديو ردة الفعل المدمج")
                onProgress(100)
                LosslessOperationOutput(
                    outputUris = listOf(savedUri),
                    outputNames = listOf(finalName),
                    totalOutputBytes = outMp4.length(),
                    note = "تم دمج فيديو ردة الفعل مع الصوتين بنجاح"
                )
            } finally {
                runCatching { srcRet.release() }
                runCatching { camRet.release() }
                workDir.deleteRecursively()
            }
        }
    }
}
