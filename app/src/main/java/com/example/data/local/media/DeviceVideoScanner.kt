package com.example.data.local.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.util.Size
import com.example.core.util.FormatUtils
import com.example.core.util.ThumbnailBitmapPoolAndCache
import com.example.core.util.rethrowIfCancellation
import com.example.data.model.MediaPermissionState
import com.example.data.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DeviceVideoScanner(
    private val context: Context,
    private val permissionsManager: MediaPermissionsManager
) {
    private val thumbnailCache = ThumbnailBitmapPoolAndCache.shared

    suspend fun scanDeviceVideos(
        extraPickerUris: List<Uri> = emptyList(),
        safTreeUriString: String = ""
    ): List<VideoItem> = withContext(Dispatchers.IO) {
        val itemsByUri = LinkedHashMap<String, VideoItem>()

        if (permissionsManager.currentPermissionState() != MediaPermissionState.DENIED) {
            queryMediaStoreVideos().forEach { item ->
                itemsByUri[item.uriString] = item
            }
        }

        if (safTreeUriString.isNotBlank() && permissionsManager.hasValidPersistedUri(safTreeUriString)) {
            runCatching {
                querySafTreeVideos(Uri.parse(safTreeUriString)).forEach { item ->
                    if (!itemsByUri.containsKey(item.uriString)) {
                        itemsByUri[item.uriString] = item
                    }
                }
            }.onFailure { it.rethrowIfCancellation() }
        }

        extraPickerUris.forEach { uri ->
            val key = uri.toString()
            if (!itemsByUri.containsKey(key)) {
                inspectSingleUri(uri, fromPicker = true)?.let { itemsByUri[key] = it }
            }
        }

        itemsByUri.values.sortedByDescending { it.dateModifiedSec }
    }

    private fun queryMediaStoreVideos(): List<VideoItem> {
        val result = mutableListOf<VideoItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )

        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(nameCol) ?: "فيديو #$id"
                    val duration = cursor.getLong(durCol).coerceAtLeast(0L)
                    val width = cursor.getInt(wCol).coerceAtLeast(0)
                    val height = cursor.getInt(hCol).coerceAtLeast(0)
                    val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val mime = cursor.getString(mimeCol) ?: "video/mp4"
                    val dateModified = cursor.getLong(dateCol).coerceAtLeast(0L)
                    val folder = if (bucketCol >= 0) {
                        cursor.getString(bucketCol)?.ifBlank { "الجهاز" } ?: "الجهاز"
                    } else {
                        "الجهاز"
                    }
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )

                    result += VideoItem(
                        id = id,
                        uriString = contentUri.toString(),
                        title = title,
                        folderName = folder,
                        durationMs = duration,
                        width = width,
                        height = height,
                        sizeBytes = size,
                        mimeType = mime,
                        formatLabel = FormatUtils.shortContainerFormat(mime, title),
                        dateModifiedSec = dateModified
                    )
                }
            }
        }
        return result
    }

    private fun querySafTreeVideos(treeUri: Uri): List<VideoItem> {
        val result = mutableListOf<VideoItem>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val folderLabel = permissionsManager.extractReadableFolderName(treeUri)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            val modCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeCol) ?: continue
                if (!mime.startsWith("video/")) continue
                val docId = cursor.getString(idCol)
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                val name = cursor.getString(nameCol) ?: "video.mp4"
                val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                val modifiedSec = cursor.getLong(modCol) / 1000L

                val enriched = inspectMetadataQuick(docUri)
                result += VideoItem(
                    id = docUri.toString().hashCode().toLong(),
                    uriString = docUri.toString(),
                    title = name,
                    folderName = folderLabel,
                    durationMs = enriched.durationMs,
                    width = enriched.width,
                    height = enriched.height,
                    sizeBytes = size,
                    mimeType = mime,
                    formatLabel = FormatUtils.shortContainerFormat(mime, name),
                    dateModifiedSec = modifiedSec,
                    bitrateBps = enriched.bitrateBps,
                    fps = enriched.fps,
                    fromSafOrPicker = true
                )
            }
        }
        return result
    }

    fun inspectSingleUri(uri: Uri, fromPicker: Boolean = false): VideoItem? {
        var displayName = "فيديو محدد"
        var sizeBytes = 0L
        val mime = context.contentResolver.getType(uri) ?: "video/mp4"

        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        val meta = inspectMetadataQuick(uri)
        return VideoItem(
            id = uri.toString().hashCode().toLong(),
            uriString = uri.toString(),
            title = displayName,
            folderName = if (fromPicker) "منتقي النظام" else "ملف خارجي",
            durationMs = meta.durationMs,
            width = meta.width,
            height = meta.height,
            sizeBytes = sizeBytes,
            mimeType = mime,
            formatLabel = FormatUtils.shortContainerFormat(mime, displayName),
            dateModifiedSec = System.currentTimeMillis() / 1000L,
            bitrateBps = meta.bitrateBps,
            fps = meta.fps,
            fromSafOrPicker = true
        )
    }

    data class QuickVideoMeta(
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
        val bitrateBps: Long = 0L,
        val fps: Float = 0f
    )

    fun inspectMetadataQuick(uri: Uri): QuickVideoMeta {
        val retriever = MediaMetadataRetriever()
        var duration = 0L
        var width = 0
        var height = 0
        var bitrate = 0L
        var fps = 0f

        runCatching {
            retriever.setDataSource(context, uri)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull() ?: 0L
            fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull() ?: 0f
        }
        runCatching { retriever.release() }

        if (fps <= 0f) {
            fps = extractFpsWithMediaExtractor(uri)
        }
        return QuickVideoMeta(duration, width, height, bitrate, fps)
    }

    private fun extractFpsWithMediaExtractor(uri: Uri): Float {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    return format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                }
            }
            0f
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
            Log.w("DeviceVideoScanner", "extractFpsWithMediaExtractor failed for $uri", t)
            0f
        } finally {
            runCatching { extractor.release() }
        }
    }

    suspend fun loadVideoThumbnail(uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "gallery_thumb_$uriString"
        thumbnailCache.get(cacheKey)?.let { return@withContext it }
        val uri = Uri.parse(uriString)
        val rawBitmap = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(360, 240), null)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }.onFailure { it.rethrowIfCancellation() }.getOrNull() ?: return@withContext null

        val pooled = if (rawBitmap.width > 360 || rawBitmap.height > 240) {
            val scale = minOf(360f / rawBitmap.width.coerceAtLeast(1), 240f / rawBitmap.height.coerceAtLeast(1))
            val targetW = (rawBitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (rawBitmap.height * scale).toInt().coerceAtLeast(1)
            thumbnailCache.scaleIntoPooledBitmap(rawBitmap, targetW, targetH, recycleSource = true)
        } else {
            rawBitmap
        }
        thumbnailCache.put(cacheKey, pooled)
        pooled
    }
}
