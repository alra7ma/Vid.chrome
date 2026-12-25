package com.example.data.local.editor

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.ClipExportResult
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.MotionOffsetSample
import com.example.data.model.SpeedRampPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@OptIn(UnstableApi::class)
class Media3VideoEditorEngine(
    private val context: Context,
    private val analyzerEngine: VideoAnalyzerEngine
) {
    fun ensureProceduralBlankUri(): String =
        Media3EditorExportHelpers.ensureProceduralBlankUri(context)

    suspend fun generate720pProxy(
        sourceUriString: String,
        clipId: String
    ): Result<String> = Media3EditorExportHelpers.generate720pProxy(context, sourceUriString, clipId)

    suspend fun exportLosslessFastTrim(
        clip: EditorClip,
        outputBaseName: String,
        saveFolderUri: String = ""
    ): ClipExportResult =
        Media3EditorExportHelpers.exportLosslessFastTrim(context, clip, outputBaseName, saveFolderUri)

    fun buildPreviewVideoEffects(
        clip: EditorClip?,
        aspectRatio: EditorAspectRatio,
        bpm: Int = 120,
        pipLayers: List<EditorPipLayer> = emptyList(),
        splitCompareEnabled: Boolean = false,
        splitCompareX: Float = 0.5f,
        zebraWarningEnabled: Boolean = false,
        eisSamples: List<MotionOffsetSample> = emptyList(),
        project: EditorProjectState? = null
    ): List<Effect> = Media3EditorEffectsBuilder.buildPreviewVideoEffects(
        clip = clip,
        aspectRatio = aspectRatio,
        bpm = bpm,
        pipLayers = pipLayers,
        splitCompareEnabled = splitCompareEnabled,
        splitCompareX = splitCompareX,
        zebraWarningEnabled = zebraWarningEnabled,
        eisSamples = eisSamples,
        project = project
    )

    suspend fun exportProjectComposition(
        project: EditorProjectState,
        saveFolderUri: String = "",
        onProgress: (percent: Int, stageLabel: String) -> Unit
    ): ClipExportResult {
        if (project.clips.isEmpty()) {
            return ClipExportResult(false, errorMessage = "الخط الزمني فارغ — أضف فيديو أولاً")
        }
        val estimatedInputBytes = project.clips
            .filterNot { it.isProcedural }
            .sumOf { StoragePreflightGuard.estimateInputSizeBytes(context, it.sourceUri) }
        val spaceCheck = StoragePreflightGuard.checkSpace(
            targetDir = context.cacheDir,
            estimatedOutputBytes = estimatedInputBytes.coerceAtLeast(32L * 1024L * 1024L),
            minSafetyMarginMb = 64
        )
        if (spaceCheck is StorageCheckResult.Insufficient) {
            return ClipExportResult(false, errorMessage = spaceCheck.messageAr)
        }
        val unreadableClip = project.clips.firstOrNull { clip ->
            !clip.isProcedural && MediaEdgeCaseGuards.validateReadableMediaUri(context, clip.sourceUri).isFailure
        }
        if (unreadableClip != null) {
            val err = MediaEdgeCaseGuards.validateReadableMediaUri(context, unreadableClip.sourceUri)
                .exceptionOrNull()?.localizedMessage ?: "تعذر قراءة أحد مقاطع المشروع"
            return ClipExportResult(false, errorMessage = err)
        }

        val tempDir = File(context.cacheDir, "editor_work_${System.currentTimeMillis()}").apply { mkdirs() }
        val safeTitle = project.title.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_").ifBlank { "Vidyohatek_Edit" }
        val outFileName = "${safeTitle}_${System.currentTimeMillis()}.mp4"
        val outMp4 = File(tempDir, outFileName)

        try {
            val expandedClips = project.clips.flatMap { clip ->
                if (clip.isCompound && clip.compoundChildren.isNotEmpty()) clip.compoundChildren else listOf(clip)
            }

            val editedItems = mutableListOf<EditedMediaItem>()
            expandedClips.forEachIndexed { idx, clip ->
                val basePct = (idx * 25) / expandedClips.size.coerceAtLeast(1)
                onProgress(basePct, "تجهيز المقطع ${idx + 1}/${expandedClips.size}...")

                val effectiveUri = when {
                    clip.isProcedural -> ensureProceduralBlankUri()
                    clip.isFreezeFrame && clip.freezeImageUri.isNotBlank() -> clip.freezeImageUri
                    clip.isReversed || clip.isBoomerang -> {
                        val revOut = File(tempDir, "rev_${clip.id}_$idx.mp4")
                        val proc = ReverseBoomerangProcessor.generateReversedOrBoomerangMp4(
                            context = context,
                            sourceUriString = clip.sourceUri,
                            trimStartMs = clip.trimStartMs,
                            trimEndMs = clip.trimEndMs,
                            boomerang = clip.isBoomerang,
                            targetFps = project.targetFps.coerceAtMost(30),
                            outputMp4 = revOut,
                            onProgress = { p ->
                                onProgress((basePct + (p * 12)).toInt(), "معالجة ${if (clip.isBoomerang) "Boomerang" else "العكس"}...")
                            }
                        )
                        if (proc.isFailure) {
                            throw proc.exceptionOrNull() ?: IllegalStateException("تعذر عكس المقطع")
                        }
                        Uri.fromFile(revOut).toString()
                    }
                    else -> clip.sourceUri
                }

                val eisSamples = if (clip.eisSmoothingStrength > 0.05f && !clip.isFreezeFrame && !clip.isProcedural) {
                    onProgress(basePct + 5, "تحليل تثبيت الاهتزاز (EIS)...")
                    analyzerEngine.estimateMotionStabilizationCurve(
                        uriString = clip.sourceUri,
                        trimStartMs = clip.trimStartMs,
                        trimEndMs = clip.trimEndMs,
                        strength = clip.eisSmoothingStrength
                    )
                } else emptyList()

                val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(effectiveUri))
                if (clip.isFreezeFrame || clip.isProcedural) {
                    mediaItemBuilder.setImageDurationMs(clip.effectiveDurationMs)
                } else if (!clip.isReversed && !clip.isBoomerang) {
                    mediaItemBuilder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                            .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L))
                            .build()
                    )
                }

                val audioProcessors = mutableListOf<AudioProcessor>()
                val videoEffects = Media3EditorEffectsBuilder.buildClipVideoEffects(
                    clip = clip,
                    targetFps = project.targetFps,
                    bpm = project.bpm,
                    includeFrameRateDrop = true,
                    splitCompareEnabled = false,
                    splitCompareX = 0.5f,
                    zebraWarningEnabled = false,
                    eisSamples = eisSamples
                ).toMutableList()

                if (!clip.isFreezeFrame && !clip.isProcedural && (abs(clip.speed - 1f) > 0.02f || clip.speedRampPreset != SpeedRampPreset.NONE)) {
                    val provider = Media3EditorEffectsBuilder.buildSpeedProvider(clip)
                    val speedPair = Effects.createExperimentalSpeedChangingEffect(provider)
                    audioProcessors += speedPair.first
                    videoEffects += speedPair.second
                }

                val itemBuilder = EditedMediaItem.Builder(mediaItemBuilder.build())
                    .setEffects(Effects(audioProcessors, videoEffects))
                if (clip.isFreezeFrame || clip.isProcedural) {
                    itemBuilder.setFrameRate(project.targetFps)
                }
                if (clip.isMuted || clip.isFreezeFrame || clip.isProcedural) {
                    itemBuilder.setRemoveAudio(true)
                }
                editedItems += itemBuilder.build()
            }

            val sequences = mutableListOf<EditedMediaItemSequence>()
            sequences += EditedMediaItemSequence.Builder(editedItems).build()

            if (project.audioLayers.isNotEmpty()) {
                val audioItems = project.audioLayers.map { audio ->
                    val media = MediaItem.Builder()
                        .setUri(Uri.parse(audio.sourceUri))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(0L)
                                .setEndPositionMs(minOf(audio.durationMs, project.totalTimelineDurationMs).coerceAtLeast(500L))
                                .build()
                        )
                        .build()
                    EditedMediaItem.Builder(media)
                        .setRemoveVideo(true)
                        .build()
                }
                sequences += EditedMediaItemSequence.Builder(audioItems).build()
            }

            val globalVideoEffects = mutableListOf<Effect>()
            project.pipLayers.forEach { pip ->
                globalVideoEffects += PipOverlayGlEffect(pip)
            }
            if (project.aspectRatio != EditorAspectRatio.FREE) {
                globalVideoEffects += Presentation.createForAspectRatio(
                    project.aspectRatio.ratioFloat,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            }
            val stage6Global = Stage6GlobalOverlayGlEffect(project = project, previewTimelineOffsetMs = 0L)
            if (!stage6Global.isNoOp(1920, 1080)) {
                globalVideoEffects += stage6Global
            }

            val composition = Composition.Builder(sequences)
                .setEffects(Effects(emptyList(), globalVideoEffects))
                .setHdrMode(
                    if (project.hdrToSdr) {
                        Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                    } else {
                        Composition.HDR_MODE_KEEP_HDR
                    }
                )
                .build()

            onProgress(35, "بدء التصيير عبر Media3 Transformer...")
            val exportRes = withContext(Dispatchers.Main) {
                Media3EditorExportHelpers.runTransformerExport(
                    context = context,
                    composition = composition,
                    outputFile = outMp4,
                    onProgress = { pct ->
                        val mapped = 35 + ((pct * 60) / 100)
                        onProgress(mapped.coerceIn(35, 95), "جاري التصدير ($pct%)...")
                    }
                )
            }

            if (exportRes.isFailure) {
                return ClipExportResult(
                    success = false,
                    errorMessage = exportRes.exceptionOrNull()?.localizedMessage ?: "تعذر إتمام التصدير"
                )
            }

            onProgress(97, "جاري حفظ الفيديو في وحدة التخزين...")
            val savedUri = withContext(Dispatchers.IO) {
                Media3EditorExportHelpers.saveExportedMp4(context, outMp4, outFileName, saveFolderUri)
            }
            return if (savedUri != null) {
                onProgress(100, "اكتمل التصدير بنجاح")
                ClipExportResult(success = true, outputUriString = savedUri, outputName = outFileName)
            } else {
                ClipExportResult(success = false, errorMessage = "تعذر حفظ الملف المصدر")
            }
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            return ClipExportResult(
                success = false,
                errorMessage = t.localizedMessage ?: "حدث خطأ أثناء المعالجة"
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    companion object {
        fun evaluateSpeedRampFactor(preset: SpeedRampPreset, baseSpeed: Float, normalizedTime: Float): Float =
            Media3EditorEffectsBuilder.evaluateSpeedRampFactor(preset, baseSpeed, normalizedTime)

        fun interpolateEisOffset(samples: List<MotionOffsetSample>, timeUs: Long): Pair<Float, Float> =
            Media3EditorEffectsBuilder.interpolateEisOffset(samples, timeUs)
    }
}
