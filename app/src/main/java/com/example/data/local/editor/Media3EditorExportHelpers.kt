package com.example.data.local.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.ClipExportResult
import com.example.data.model.EditorClip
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

@OptIn(UnstableApi::class)
internal object Media3EditorExportHelpers {

    fun ensureProceduralBlankUri(context: Context): String {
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

    suspend fun generate720pProxy(
        context: Context,
        sourceUriString: String,
        clipId: String
    ): Result<String> = withContext(Dispatchers.Main) {
        val proxyDir = File(context.filesDir, "proxies").apply { mkdirs() }
        val proxyFile = File(proxyDir, "proxy_${clipId}_${System.currentTimeMillis()}.mp4")
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(sourceUriString)))
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(720))))
            .build()

        val result = runTransformerExport(
            context = context,
            composition = Composition.Builder(EditedMediaItemSequence.Builder(listOf(item)).build()).build(),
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

    suspend fun exportLosslessFastTrim(
        context: Context,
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
                    bufferInfo.flags = MediaCodecCompatUtils.extractorSampleFlagsToCodecFlags(extractor.sampleFlags)
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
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

        val savedUri = saveExportedMp4(context, tempFile, fileName, saveFolderUri)
        tempFile.delete()
        if (savedUri != null) {
            ClipExportResult(success = true, outputUriString = savedUri, outputName = fileName)
        } else {
            ClipExportResult(success = false, errorMessage = "تعذر حفظ الفيديو المقصوص")
        }
    }

    suspend fun runTransformerExport(
        context: Context,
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

    fun saveExportedMp4(
        context: Context,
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
}
