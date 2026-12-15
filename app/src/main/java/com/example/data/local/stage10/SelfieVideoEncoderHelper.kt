package com.example.data.local.stage10

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.SelfieSegMode
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal object SelfieVideoEncoderHelper {

    suspend fun encodeSegmentedFrames(
        retriever: MediaMetadataRetriever,
        outFile: File,
        outW: Int,
        outH: Int,
        fps: Int,
        totalFrames: Int,
        mode: SelfieSegMode,
        bgBitmap: Bitmap?,
        blurRadius: Int,
        segmentFrame: suspend (Bitmap, SelfieSegMode, Bitmap?, Int) -> Bitmap?,
        onProgress: (Int) -> Unit
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = encoder.createInputSurface()
        encoder.start()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()

        fun drain(eos: Boolean) {
            if (eos) encoder.signalEndOfInputStream()
            while (true) {
                val outIdx = encoder.dequeueOutputBuffer(info, 8_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!eos) break
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    val buf = encoder.getOutputBuffer(outIdx)
                    if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, buf, info)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }

        try {
            for (idx in 0 until totalFrames) {
                val timeUs = (idx.toLong() * 1_000_000L) / fps
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                val scaledFg = if (raw != null) {
                    Bitmap.createScaledBitmap(raw, outW, outH, true).also { if (it !== raw) raw.recycle() }
                } else {
                    Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                }

                val segmented = segmentFrame(scaledFg, mode, bgBitmap, blurRadius) ?: scaledFg
                val canvas = surface.lockCanvas(null)
                try {
                    if (mode == SelfieSegMode.TRANSPARENT_CUTOUT) {
                        canvas.drawColor(Color.rgb(0, 177, 64))
                    } else {
                        canvas.drawColor(Color.BLACK)
                    }
                    canvas.drawBitmap(segmented, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                if (segmented !== scaledFg && !segmented.isRecycled) segmented.recycle()
                if (!scaledFg.isRecycled) scaledFg.recycle()
                drain(eos = false)
                onProgress((idx * 100) / totalFrames)
            }
            drain(eos = true)
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { surface.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    fun muxVideoWithSourceAudio(
        context: Context,
        videoOnlyFile: File,
        audioSourceUri: String,
        outputMp4: File
    ): Boolean {
        val vExtractor = MediaExtractor()
        val aExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            vExtractor.setDataSource(videoOnlyFile.absolutePath)
            var vTrackSrc = -1
            for (i in 0 until vExtractor.trackCount) {
                if (vExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                    vTrackSrc = i
                    break
                }
            }
            if (vTrackSrc < 0) return false
            vExtractor.selectTrack(vTrackSrc)

            if (audioSourceUri.startsWith("/")) {
                aExtractor.setDataSource(audioSourceUri)
            } else {
                aExtractor.setDataSource(context, Uri.parse(audioSourceUri), null)
            }
            var aTrackSrc = -1
            for (i in 0 until aExtractor.trackCount) {
                if (aExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    aTrackSrc = i
                    break
                }
            }
            if (aTrackSrc < 0) return false
            aExtractor.selectTrack(aTrackSrc)

            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vDst = muxer.addTrack(vExtractor.getTrackFormat(vTrackSrc))
            val aDst = muxer.addTrack(aExtractor.getTrackFormat(aTrackSrc))
            muxer.start()
            muxerStarted = true

            val buf = ByteBuffer.allocate(131072)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val sz = vExtractor.readSampleData(buf, 0)
                if (sz < 0) break
                info.set(
                    0,
                    sz,
                    vExtractor.sampleTime,
                    MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(vExtractor.sampleFlags)
                )
                muxer.writeSampleData(vDst, buf, info)
                vExtractor.advance()
            }
            while (true) {
                val sz = aExtractor.readSampleData(buf, 0)
                if (sz < 0 || aExtractor.sampleTime > 60_000_000L) break
                info.set(
                    0,
                    sz,
                    aExtractor.sampleTime,
                    MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(aExtractor.sampleFlags)
                )
                muxer.writeSampleData(aDst, buf, info)
                aExtractor.advance()
            }
            true
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("SelfieVideoEncoderHelper", "muxVideoWithSourceAudio failed", t)
            false
        } finally {
            runCatching { vExtractor.release() }
            runCatching { aExtractor.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    fun decodeScaledBitmap(context: Context, uriOrPath: String, maxW: Int, maxH: Int): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (uriOrPath.startsWith("/")) {
                BitmapFactory.decodeFile(uriOrPath, opts)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }
            var sample = 1
            while (max(opts.outWidth / sample, opts.outHeight / sample) > max(maxW, maxH) * 2) {
                sample *= 2
            }
            val dec = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = if (uriOrPath.startsWith("/")) {
                BitmapFactory.decodeFile(uriOrPath, dec)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use {
                    BitmapFactory.decodeStream(it, null, dec)
                }
            } ?: return@runCatching null
            if (raw.width > maxW || raw.height > maxH) {
                val scale = min(maxW.toFloat() / raw.width, maxH.toFloat() / raw.height)
                val nw = (raw.width * scale).roundToInt().coerceAtLeast(16)
                val nh = (raw.height * scale).roundToInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(raw, nw, nh, true).also { if (it !== raw) raw.recycle() }
            } else raw
        }.getOrNull()
    }

    fun savePngToPictures(context: Context, bitmap: Bitmap, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek/Cutouts")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                return uri
            }
        }
        val outDir = File(context.filesDir, "selfie_cutouts").apply { mkdirs() }
        val file = File(outDir, fileName)
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return Uri.fromFile(file)
    }
}
