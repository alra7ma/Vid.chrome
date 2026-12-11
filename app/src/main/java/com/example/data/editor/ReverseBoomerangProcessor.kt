package com.example.data.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ReverseBoomerangProcessor {

    /**
     * Generates a reversed or Boomerang (forward + backward) MP4 from the source clip segment
     * using MediaMetadataRetriever + Surface-fed MediaCodec H.264 encoder + MediaMuxer.
     */
    suspend fun generateReversedOrBoomerangMp4(
        context: Context,
        sourceUriString: String,
        trimStartMs: Long,
        trimEndMs: Long,
        boomerang: Boolean,
        targetFps: Int,
        outputMp4: File,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val fps = targetFps.coerceIn(15, 30)
            val spanMs = (trimEndMs - trimStartMs).coerceAtLeast(400L)
            val maxFrames = if (boomerang) 90 else 150
            val rawFrameCount = ((spanMs / 1000.0) * fps).toInt().coerceIn(8, maxFrames)

            val retriever = MediaMetadataRetriever()
            val forwardFrames = mutableListOf<Bitmap>()
            var outW = 1280
            var outH = 720

            try {
                retriever.setDataSource(context, Uri.parse(sourceUriString))
                for (i in 0 until rawFrameCount) {
                    val ms = trimStartMs + (spanMs * i) / rawFrameCount
                    val raw = retriever.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: continue
                    if (forwardFrames.isEmpty()) {
                        val scale = minOf(1280f / raw.width.toFloat(), 720f / raw.height.toFloat(), 1f)
                        outW = ((raw.width * scale).toInt() / 2) * 2
                        outH = ((raw.height * scale).toInt() / 2) * 2
                        outW = outW.coerceAtLeast(320)
                        outH = outH.coerceAtLeast(240)
                    }
                    val scaled = Bitmap.createScaledBitmap(raw, outW, outH, true)
                    if (scaled !== raw) raw.recycle()
                    forwardFrames += scaled
                    onProgress(0.4f * (i + 1) / rawFrameCount)
                }
            } finally {
                runCatching { retriever.release() }
            }

            if (forwardFrames.isEmpty()) {
                throw IllegalStateException("تعذر استخراج الإطارات لعكس المقطع")
            }

            val sequenceFrames = if (boomerang) {
                forwardFrames + forwardFrames.asReversed().drop(1)
            } else {
                forwardFrames.asReversed()
            }

            encodeBitmapsToMp4(
                frames = sequenceFrames,
                width = outW,
                height = outH,
                fps = fps,
                outputFile = outputMp4,
                onEncodeProgress = { p -> onProgress(0.4f + 0.6f * p) }
            )

            forwardFrames.forEach { it.recycle() }
            if (!outputMp4.exists() || outputMp4.length() == 0L) {
                throw IllegalStateException("فشل ترميز ملف العكس/Boomerang")
            }
            outputMp4
        }
    }

    private fun encodeBitmapsToMp4(
        frames: List<Bitmap>,
        width: Int,
        height: Int,
        fps: Int,
        outputFile: File,
        onEncodeProgress: (Float) -> Unit
    ) {
        outputFile.parentFile?.mkdirs()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps.toLong()

            frames.forEachIndexed { idx, bmp ->
                val canvas = inputSurface.lockCanvas(Rect(0, 0, width, height))
                try {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                // Drain available encoded samples while feeding
                drainEncoder(
                    encoder = encoder,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    trackIndexRef = trackIndex,
                    muxerStartedRef = muxerStarted,
                    presentationTimeOverrideUs = idx * frameDurationUs,
                    onTrackAdded = { newTrack, started ->
                        trackIndex = newTrack
                        muxerStarted = started
                    }
                )
                onEncodeProgress((idx + 1).toFloat() / frames.size.toFloat())
            }

            encoder.signalEndOfInputStream()
            drainEncoder(
                encoder = encoder,
                muxer = muxer,
                bufferInfo = bufferInfo,
                endOfStream = true,
                trackIndexRef = trackIndex,
                muxerStartedRef = muxerStarted,
                presentationTimeOverrideUs = -1L,
                onTrackAdded = { newTrack, started ->
                    trackIndex = newTrack
                    muxerStarted = started
                }
            )
            inputSurface.release()
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        trackIndexRef: Int,
        muxerStartedRef: Boolean,
        presentationTimeOverrideUs: Long,
        onTrackAdded: (Int, Boolean) -> Unit
    ) {
        var trackIndex = trackIndexRef
        var muxerStarted = muxerStartedRef
        val timeoutUs = if (endOfStream) 10_000L else 0L

        while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                        onTrackAdded(trackIndex, true)
                    }
                }
                status >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(status)
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            if (presentationTimeOverrideUs >= 0L) {
                                bufferInfo.presentationTimeUs = presentationTimeOverrideUs
                            }
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }
}
