package com.example.data.stage10

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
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
import com.example.data.audio.AudioBitrateOption
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.AudioExportFormat
import com.example.data.audio.AudioSampleRateOption
import com.example.data.audio.PcmAudioBuffer
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage8.LosslessVideoToolsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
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
        runCatching {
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
        runCatching {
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
                // Mix source audio + reaction mic audio into M4A
                val mixedAudioFile = mixDualAudioToM4a(
                    sourceUri = sourceVideoUri,
                    reactionPath = reactionCameraPath,
                    sourceGain = sourceAudioGain,
                    reactionGain = reactionMicGain,
                    workDir = workDir
                )
                onProgress(20)

                val outMp4 = File(workDir, "Reaction_${System.currentTimeMillis()}.mp4")
                encodeCompositeVideo(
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

    private suspend fun mixDualAudioToM4a(
        sourceUri: String,
        reactionPath: String,
        sourceGain: Float,
        reactionGain: Float,
        workDir: File
    ): File? {
        val srcPcm = audioEngine.decodeUriToPcm(sourceUri, maxDurationMs = 95_000L).getOrNull()
        val camPcm = audioEngine.decodeUriToPcm(Uri.fromFile(File(reactionPath)).toString(), maxDurationMs = 95_000L).getOrNull()
        if (srcPcm == null && camPcm == null) return null

        val sr = (camPcm ?: srcPcm)!!.sampleRate
        val srcResampled = srcPcm?.let {
            if (it.sampleRate != sr) com.example.data.audio.AudioDspProcessor.resampleBuffer(it, sr) else it
        }
        val len = maxOf(srcResampled?.frameCount ?: 0, camPcm?.frameCount ?: 0)
        if (len == 0) return null

        val outL = FloatArray(len)
        val outR = FloatArray(len)
        for (i in 0 until len) {
            val sL = if (srcResampled != null && i < srcResampled.left.size) srcResampled.left[i] * sourceGain else 0f
            val sR = if (srcResampled != null && i < srcResampled.right.size) srcResampled.right[i] * sourceGain else 0f
            val cL = if (camPcm != null && i < camPcm.left.size) camPcm.left[i] * reactionGain else 0f
            val cR = if (camPcm != null && i < camPcm.right.size) camPcm.right[i] * reactionGain else 0f
            outL[i] = (sL + cL).coerceIn(-0.98f, 0.98f)
            outR[i] = (sR + cR).coerceIn(-0.98f, 0.98f)
        }

        val buffer = PcmAudioBuffer(
            left = outL,
            right = outR,
            sampleRate = sr,
            channels = 2
        )
        val aacOut = File(workDir, "mixed_reaction_audio.m4a")
        runCatching {
            audioEngine.encodeAacM4aNative(buffer, aacOut, 128_000)
        }
        return if (aacOut.exists() && aacOut.length() > 128L) aacOut else null
    }

    private fun encodeCompositeVideo(
        srcRet: MediaMetadataRetriever,
        camRet: MediaMetadataRetriever,
        outFile: File,
        mixedAudioM4a: File?,
        outW: Int,
        outH: Int,
        fps: Int,
        totalFrames: Int,
        layoutMode: ReactionLayoutMode,
        onProgress: (Int) -> Unit
    ) {
        val vFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        vCodec.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = vCodec.createInputSurface()
        vCodec.start()

        val aExtractor = MediaExtractor()
        var aTrackSrc = -1
        var aFmt: MediaFormat? = null
        if (mixedAudioM4a != null && mixedAudioM4a.exists()) {
            aExtractor.setDataSource(mixedAudioM4a.absolutePath)
            for (i in 0 until aExtractor.trackCount) {
                val fmt = aExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    aTrackSrc = i
                    aFmt = fmt
                    break
                }
            }
        }

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var vTrackMux = -1
        var aTrackMux = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drain(eos: Boolean) {
            if (eos) vCodec.signalEndOfInputStream()
            while (true) {
                val idx = vCodec.dequeueOutputBuffer(info, 8_000L)
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!eos) break
                } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    vTrackMux = muxer.addTrack(vCodec.outputFormat)
                    if (aTrackSrc >= 0 && aFmt != null) {
                        aExtractor.selectTrack(aTrackSrc)
                        aTrackMux = muxer.addTrack(aFmt)
                    }
                    muxer.start()
                    muxerStarted = true
                } else if (idx >= 0) {
                    val buf = vCodec.getOutputBuffer(idx)
                    if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(vTrackMux, buf, info)
                    }
                    vCodec.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }

        try {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00E5A3")
                style = Paint.Style.STROKE
                strokeWidth = 6f
            }
            val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG)

            for (frameIdx in 0 until totalFrames) {
                val timeUs = (frameIdx.toLong() * 1_000_000L) / fps
                val srcFrame = srcRet.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                val camFrame = camRet.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)

                val canvas = surface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.rgb(10, 14, 22))
                    when (layoutMode) {
                        ReactionLayoutMode.PIP_TOP_END -> {
                            if (srcFrame != null) {
                                drawCenterCrop(canvas, srcFrame, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), filterPaint)
                            }
                            if (camFrame != null) {
                                val pipW = outW * 0.34f
                                val pipH = pipW * 1.28f
                                val rect = RectF(outW - pipW - 24f, 40f, outW - 24f, 40f + pipH)
                                val clipPath = Path().apply { addRoundRect(rect, 22f, 22f, Path.Direction.CW) }
                                canvas.save()
                                canvas.clipPath(clipPath)
                                drawCenterCrop(canvas, camFrame, rect, filterPaint)
                                canvas.restore()
                                canvas.drawRoundRect(rect, 22f, 22f, borderPaint)
                            }
                        }
                        ReactionLayoutMode.SIDE_BY_SIDE -> {
                            val halfW = (outW - 12f) / 2f
                            if (srcFrame != null) {
                                drawCenterCrop(canvas, srcFrame, RectF(0f, 0f, halfW, outH.toFloat()), filterPaint)
                            }
                            if (camFrame != null) {
                                drawCenterCrop(canvas, camFrame, RectF(halfW + 12f, 0f, outW.toFloat(), outH.toFloat()), filterPaint)
                            }
                        }
                    }
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                    srcFrame?.recycle()
                    camFrame?.recycle()
                }
                drain(eos = false)
                onProgress((frameIdx * 100) / totalFrames)
            }
            drain(eos = true)

            if (muxerStarted && aTrackMux >= 0) {
                val aBuf = ByteBuffer.allocate(65536)
                val aInfo = MediaCodec.BufferInfo()
                while (true) {
                    val sz = aExtractor.readSampleData(aBuf, 0)
                    if (sz < 0) break
                    aInfo.set(
                        0,
                        sz,
                        aExtractor.sampleTime,
                        com.example.core.util.MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
                    )
                    muxer.writeSampleData(aTrackMux, aBuf, aInfo)
                    aExtractor.advance()
                }
            }
        } finally {
            runCatching { vCodec.stop() }
            runCatching { vCodec.release() }
            runCatching { surface.release() }
            runCatching { aExtractor.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
        if (bmp.width <= 0 || bmp.height <= 0) return
        val scale = max(dst.width() / bmp.width, dst.height() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = dst.centerX() - dw * 0.5f
        val top = dst.centerY() - dh * 0.5f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
    }
}
