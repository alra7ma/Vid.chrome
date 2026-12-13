package com.example.data.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.MediaEdgeCaseGuards
import com.example.core.util.StorageCheckResult
import com.example.core.util.StoragePreflightGuard
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.data.player.ClipExportResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.math.abs

@OptIn(UnstableApi::class)
class Media3VideoEditorEngine(
    private val context: Context,
    private val analyzerEngine: VideoAnalyzerEngine
) {
    fun ensureProceduralBlankUri(): String {
        val file = File(context.filesDir, "procedural_canvas_base.png")
        if (!file.exists() || file.length() == 0L) {
            val bmp = Bitmap.createBitmap(intArrayOf(Color.BLACK), 1, 1, Bitmap.Config.ARGB_8888)
            val scaled = Bitmap.createScaledBitmap(bmp, 64, 64, false)
            bmp.recycle()
            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            scaled.recycle()
        }
        return Uri.fromFile(file).toString()
    }

    /**
     * Generates a lightweight 720p proxy MP4 for smooth Smart 4K Proxy editing.
     */
    suspend fun generate720pProxy(
        sourceUriString: String,
        clipId: String
    ): Result<String> = withContext(Dispatchers.Main) {
        val proxyDir = File(context.filesDir, "proxies").apply { mkdirs() }
        val proxyFile = File(proxyDir, "proxy_${clipId}_${System.currentTimeMillis()}.mp4")
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(sourceUriString)))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(720))))
            .build()

        val result = runTransformerExport(
            composition = Composition.Builder(EditedMediaItemSequence(listOf(item))).build(),
            outputFile = proxyFile,
            onProgress = {}
        )
        if (result.isSuccess && proxyFile.exists() && proxyFile.length() > 0L) {
            Result.success(Uri.fromFile(proxyFile).toString())
        } else {
            proxyFile.delete()
            Result.failure(result.exceptionOrNull() ?: IllegalStateException("تعذر إنشاء نسخة البروكسي 720p"))
        }
    }

    /**
     * Lossless Fast Trim using MediaExtractor + MediaMuxer directly synced to nearest keyframes
     * without decoding or re-encoding video/audio tracks.
     */
    suspend fun exportLosslessFastTrim(
        clip: EditorClip,
        outputBaseName: String,
        saveFolderUri: String = ""
    ): ClipExportResult = withContext(Dispatchers.IO) {
        val fileName = "${outputBaseName}_lossless_${System.currentTimeMillis()}.mp4"
        val tempFile = File(context.cacheDir, fileName)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(context, Uri.parse(clip.sourceUri), null)
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = mutableMapOf<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = muxer.addTrack(fmt)
                }
            }
            if (trackMap.isEmpty()) {
                return@withContext ClipExportResult(false, errorMessage = "لا توجد مسارات صالحة للقص السريع")
            }

            val startUs = clip.trimStartMs.coerceAtLeast(0L) * 1000L
            val endUs = clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L) * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(1024 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            var firstSampleUs = -1L

            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break
                val srcTrack = extractor.sampleTrackIndex
                val dstTrack = trackMap[srcTrack]
                if (dstTrack != null) {
                    if (firstSampleUs < 0L) firstSampleUs = sampleTimeUs
                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = (sampleTimeUs - firstSampleUs).coerceAtLeast(0L)
                    bufferInfo.flags = com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            return@withContext ClipExportResult(
                success = false,
                errorMessage = t.localizedMessage ?: "فشل القص السريع بدون ترميز"
            )
        } finally {
            runCatching { extractor.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

        val savedUri = saveExportedMp4(tempFile, fileName, saveFolderUri)
        tempFile.delete()
        if (savedUri != null) {
            ClipExportResult(success = true, outputUriString = savedUri, outputName = fileName)
        } else {
            ClipExportResult(success = false, errorMessage = "تعذر حفظ الفيديو المقصوص")
        }
    }

    /**
     * Builds preview Video Effects for live ExoPlayer preview so Color Lab, LUTs, Shaders,
     * Keyframes, PIP layers, Zebra warning, and Before/After split match final export.
     */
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
    ): List<Effect> {
        val list = mutableListOf<Effect>()
        if (clip != null) {
            list += buildClipVideoEffects(
                clip = clip,
                targetFps = 30,
                bpm = bpm,
                includeFrameRateDrop = false,
                splitCompareEnabled = splitCompareEnabled,
                splitCompareX = splitCompareX,
                zebraWarningEnabled = zebraWarningEnabled,
                eisSamples = eisSamples
            )
        }
        pipLayers.forEach { pip ->
            list += PipOverlayGlEffect(pip)
        }
        if (aspectRatio != EditorAspectRatio.FREE) {
            list += Presentation.createForAspectRatio(
                aspectRatio.ratioFloat,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
        }
        if (project != null) {
            val globalFx = Stage6GlobalOverlayGlEffect(
                project = project,
                previewTimelineOffsetMs = clip?.timelineStartMs ?: 0L
            )
            if (!globalFx.isNoOp(1280, 720)) {
                list += globalFx
            }
        }
        return list
    }

    /**
     * Full multi-track Composition export via AndroidX Media3 Transformer.
     */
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
            // Flatten compound clips cleanly into linear sequence while preserving children attributes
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
                    else -> clip.sourceUri // Always export using original full-res source (not 720p proxy!)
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
                val videoEffects = buildClipVideoEffects(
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
                    val provider = buildSpeedProvider(clip)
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
            sequences += EditedMediaItemSequence(editedItems)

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
                sequences += EditedMediaItemSequence(audioItems)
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
                runTransformerExport(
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
                saveExportedMp4(outMp4, outFileName, saveFolderUri)
            }
            return if (savedUri != null) {
                onProgress(100, "اكتمل التصدير بنجاح")
                ClipExportResult(success = true, outputUriString = savedUri, outputName = outFileName)
            } else {
                ClipExportResult(success = false, errorMessage = "تعذر حفظ الملف المصدر")
            }
        } catch (t: Throwable) {
            return ClipExportResult(
                success = false,
                errorMessage = t.localizedMessage ?: "حدث خطأ أثناء المعالجة"
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildClipVideoEffects(
        clip: EditorClip,
        targetFps: Int,
        bpm: Int,
        includeFrameRateDrop: Boolean,
        splitCompareEnabled: Boolean,
        splitCompareX: Float,
        zebraWarningEnabled: Boolean,
        eisSamples: List<MotionOffsetSample>
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // 0. Procedural Animated Background or Cinema 3-2-1 Countdown
        if (clip.isProcedural && clip.proceduralType != ProceduralGeneratorType.NONE) {
            effects += Presentation.createForHeight(if (clip.height >= 720) clip.height else 1080)
            effects += ProceduralShaderGlEffect(clip.proceduralType, clip.effectiveDurationMs)
        }

        // 1. Auto Black-Bar or Custom Crop
        if (clip.cropLeft > 0.01f || clip.cropTop > 0.01f || clip.cropRight < 0.99f || clip.cropBottom < 0.99f) {
            val glLeft = (-1f + 2f * clip.cropLeft).coerceIn(-1f, 0.8f)
            val glRight = (-1f + 2f * clip.cropRight).coerceIn(glLeft + 0.1f, 1f)
            val glBottom = (1f - 2f * clip.cropBottom).coerceIn(-1f, 0.8f)
            val glTop = (1f - 2f * clip.cropTop).coerceIn(glBottom + 0.1f, 1f)
            effects += Crop(glLeft, glRight, glBottom, glTop)
        }

        // 2. Rotation & Flip (Mirror Horizontal / Flip Vertical)
        if (clip.rotationDegrees != 0f || clip.flipHorizontal || clip.flipVertical) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(if (clip.flipHorizontal) -1f else 1f, if (clip.flipVertical) -1f else 1f)
                .setRotationDegrees(clip.rotationDegrees)
                .build()
        }

        // 3. Keyframes (POS_X, POS_Y, SCALE, ROTATION) + Smart Reframe + Camera Motion + Software EIS
        val hasMotionKeyframes = clip.keyframes.any { it.property != KeyframeProperty.OPACITY }
        val hasSmartReframe = clip.smartReframe.enabled && clip.smartReframe.points.isNotEmpty()
        if (clip.cameraMotion != CameraMotionPreset.NONE || eisSamples.isNotEmpty() || hasMotionKeyframes || hasSmartReframe) {
            val totalUs = (clip.sourceSpanMs * 1000L).coerceAtLeast(1_000_000L)
            effects += object : MatrixTransformation {
                override fun getMatrix(presentationTimeUs: Long): Matrix {
                    val matrix = Matrix()
                    val timeMs = presentationTimeUs / 1_000L
                    val t = (presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)

                    if (hasSmartReframe) {
                        val focalX = MlKitVisionEngine.interpolateReframeX(clip.smartReframe.points, timeMs)
                        val clampedFocal = focalX.coerceIn(0.18f, 0.82f)
                        val translateNdcX = ((0.5f - clampedFocal) * 1.45f).coerceIn(-0.62f, 0.62f)
                        matrix.postScale(1.12f, 1.12f)
                        matrix.postTranslate(translateNdcX, 0f)
                    }

                    if (hasMotionKeyframes) {
                        val kx = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.POS_X, timeMs, 0f)
                        val ky = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.POS_Y, timeMs, 0f)
                        val ks = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.SCALE, timeMs, 1f)
                        val kr = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.ROTATION, timeMs, 0f)
                        if (ks != 1f) matrix.postScale(ks, ks)
                        if (kr != 0f) matrix.postRotate(kr)
                        if (kx != 0f || ky != 0f) matrix.postTranslate(kx, ky)
                    }

                    when (clip.cameraMotion) {
                        CameraMotionPreset.KEN_BURNS_ZOOM_IN -> {
                            val s = 1.0f + 0.22f * t
                            matrix.postScale(s, s)
                        }
                        CameraMotionPreset.KEN_BURNS_PAN_RIGHT -> {
                            val s = 1.15f
                            val tx = -0.10f + 0.20f * t
                            matrix.postScale(s, s)
                            matrix.postTranslate(tx, 0f)
                        }
                        CameraMotionPreset.JUMP_PUNCH_IN -> {
                            val sec = presentationTimeUs / 1_000_000L
                            val punched = (sec / 3L) % 2L == 1L
                            val s = if (punched) clip.punchInScale else 1.0f
                            matrix.postScale(s, s)
                        }
                        CameraMotionPreset.NONE -> Unit
                    }

                    if (eisSamples.isNotEmpty()) {
                        val (dx, dy) = interpolateEisOffset(eisSamples, presentationTimeUs)
                        val overscanScale = 1.0f + (clip.eisSmoothingStrength * 0.12f)
                        matrix.postScale(overscanScale, overscanScale)
                        matrix.postTranslate(dx, dy)
                    }
                    return matrix
                }
            }
        }

        // 4. OpenGL Color Grading Lab, 3D LUT, Reinhard Match, Scopes Zebra & Before/After Split
        effects += ColorGradingGlEffect(
            config = clip.colorGrading,
            splitCompareEnabled = splitCompareEnabled,
            splitCompareX = splitCompareX,
            zebraWarningEnabled = zebraWarningEnabled
        )

        // 4b. Stage 6 Per-Clip Face Privacy Blur, Tracked Object Blur/Arrow/Label & Manual Keyframed Blur
        val clipVisionFx = Stage6ClipVisionGlEffect(clip)
        if (!clipVisionFx.isNoOp(clip.width, clip.height)) {
            effects += clipVisionFx
        }

        // 5. OpenGL Artistic/Lens/Motion Shaders, Opacity Keyframes & Clip-Out Transitions
        val opacityKeyframes = clip.keyframes.filter { it.property == KeyframeProperty.OPACITY }
        if (clip.shaderEffects.isNotEmpty()) {
            clip.shaderEffects.forEachIndexed { idx, shaderCfg ->
                effects += ArtisticShaderGlEffect(
                    shaderLayer = shaderCfg,
                    bpm = bpm,
                    clipDurationMs = clip.effectiveDurationMs,
                    transitionOut = if (idx == clip.shaderEffects.lastIndex) clip.transitionOut else ClipTransition(),
                    opacityKeyframes = if (idx == clip.shaderEffects.lastIndex) opacityKeyframes else emptyList()
                )
            }
        } else if (clip.transitionOut.type != TransitionType.NONE || opacityKeyframes.isNotEmpty()) {
            effects += ArtisticShaderGlEffect(
                shaderLayer = null,
                bpm = bpm,
                clipDurationMs = clip.effectiveDurationMs,
                transitionOut = clip.transitionOut,
                opacityKeyframes = opacityKeyframes
            )
        }

        // 6. Target FPS / Frame-Blending Slow-Mo Pacing
        if (includeFrameRateDrop && (targetFps != 30 || (clip.speed < 1f && clip.frameBlendingSlowMo))) {
            effects += FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat())
        }

        return effects
    }

    private fun buildSpeedProvider(clip: EditorClip): SpeedProvider {
        val totalUs = (clip.sourceSpanMs * 1000L).coerceAtLeast(500_000L)
        return object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float {
                val t = (timeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)
                return evaluateSpeedRampFactor(clip.speedRampPreset, clip.speed, t)
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                if (clip.speedRampPreset == SpeedRampPreset.NONE) return C.TIME_UNSET
                val stepUs = totalUs / 12L
                val next = timeUs + stepUs
                return if (next >= totalUs) C.TIME_UNSET else next
            }
        }
    }

    private suspend fun runTransformerExport(
        composition: Composition,
        outputFile: File,
        onProgress: (Int) -> Unit
    ): Result<Unit> = suspendCancellableCoroutine { cont ->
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

        transformer.start(composition, outputFile.absolutePath)

        val progressHolder = ProgressHolder()
        val poller = CoroutineScope(Dispatchers.Main).launch {
            while (isActive && cont.isActive) {
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(progressHolder.progress.coerceIn(0, 99))
                }
                delay(250L)
            }
        }

        cont.invokeOnCancellation {
            poller.cancel()
            transformer.cancel()
        }
    }

    private fun saveExportedMp4(
        sourceFile: File,
        fileName: String,
        saveFolderUri: String
    ): String? {
        if (saveFolderUri.isNotBlank()) {
            val safSaved = runCatching {
                val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                val created = tree?.createFile("video/mp4", fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (safSaved != null) return safSaved
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Exports")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek/Exports"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }

    companion object {
        fun evaluateSpeedRampFactor(preset: SpeedRampPreset, baseSpeed: Float, normalizedTime: Float): Float {
            val t = normalizedTime.coerceIn(0f, 1f)
            return when (preset) {
                SpeedRampPreset.NONE -> baseSpeed.coerceIn(0.25f, 8.0f)
                SpeedRampPreset.HERO_DIP -> {
                    when {
                        t < 0.25f -> 1.8f
                        t < 0.70f -> 0.4f
                        else -> 1.6f
                    }
                }
                SpeedRampPreset.MONTAGE_BUILD -> 0.6f + (2.6f * t)
                SpeedRampPreset.FAST_IN_SLOW_OUT -> 2.8f - (2.3f * t)
                SpeedRampPreset.SLOW_IN_FAST_OUT -> 0.5f + (2.5f * t)
            }.coerceIn(0.25f, 8.0f)
        }

        fun interpolateEisOffset(samples: List<MotionOffsetSample>, timeUs: Long): Pair<Float, Float> {
            if (samples.isEmpty()) return 0f to 0f
            if (timeUs <= samples.first().timeUs) return samples.first().shiftXNorm to samples.first().shiftYNorm
            if (timeUs >= samples.last().timeUs) return samples.last().shiftXNorm to samples.last().shiftYNorm
            val idx = samples.indexOfLast { it.timeUs <= timeUs }.coerceIn(0, samples.lastIndex - 1)
            val a = samples[idx]
            val b = samples[idx + 1]
            val span = (b.timeUs - a.timeUs).coerceAtLeast(1L).toFloat()
            val alpha = ((timeUs - a.timeUs) / span).coerceIn(0f, 1f)
            val dx = a.shiftXNorm + (b.shiftXNorm - a.shiftXNorm) * alpha
            val dy = a.shiftYNorm + (b.shiftYNorm - a.shiftYNorm) * alpha
            return dx to dy
        }
    }
}
