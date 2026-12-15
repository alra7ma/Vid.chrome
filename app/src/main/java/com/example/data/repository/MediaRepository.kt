package com.example.data.repository

import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.data.local.db.TaskLogDao
import com.example.data.local.db.TaskLogEntity
import com.example.data.local.db.VideoBookmarkDao
import com.example.data.local.db.VideoBookmarkEntity
import com.example.data.local.db.VideoTagDao
import com.example.data.local.db.VideoTagEntity
import com.example.data.local.media.DeviceVideoScanner
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.media.HardwareCodecInspector
import com.example.data.local.media.MediaPermissionsManager
import com.example.data.local.media.StorageAnalyzer
import com.example.data.model.CodecCapabilityInfo
import com.example.data.model.DuplicateGroup
import com.example.data.model.DurationFilter
import com.example.data.model.GalleryFilter
import com.example.data.model.MediaPermissionState
import com.example.data.model.OrientationFilter
import com.example.data.model.ResolutionFilter
import com.example.data.model.SmartAlbum
import com.example.data.model.SmartAlbumType
import com.example.data.model.SortOption
import com.example.data.model.StorageStats
import com.example.data.model.VideoItem
import com.example.data.model.VideoOrientation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

class MediaRepository(
    private val context: Context,
    private val permissionsManager: MediaPermissionsManager,
    private val videoScanner: DeviceVideoScanner,
    private val duplicateEngine: DuplicateDetectorEngine,
    private val storageAnalyzer: StorageAnalyzer,
    private val codecInspector: HardwareCodecInspector,
    private val videoTagDao: VideoTagDao,
    private val bookmarkDao: VideoBookmarkDao,
    private val taskLogDao: TaskLogDao
) {
    private val _rawVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    private val _pickerUris = MutableStateFlow<List<Uri>>(emptyList())
    private val _permissionState = MutableStateFlow(permissionsManager.currentPermissionState())
    val permissionState: StateFlow<MediaPermissionState> = _permissionState.asStateFlow()

    val indexedVideos: Flow<List<VideoItem>> = combine(
        _rawVideos,
        videoTagDao.observeAll()
    ) { videos, tags ->
        val tagsByUri = tags.groupBy { it.videoUri }
        videos.map { video ->
            val videoTags = tagsByUri[video.uriString].orEmpty()
            val fav = videoTags.any { it.isFavorite }
            val labels = videoTags.map { it.tagName }.filter { it != FAVORITE_TAG_KEY }
            video.copy(isFavorite = fav, tags = labels)
        }
    }

    val allTags: Flow<List<VideoTagEntity>> = videoTagDao.observeAll()
    val allBookmarks: Flow<List<VideoBookmarkEntity>> = bookmarkDao.observeAll()

    fun refreshPermissionState() {
        _permissionState.value = permissionsManager.currentPermissionState()
    }

    fun requiredPermissions(): Array<String> = permissionsManager.requiredRuntimePermissions()

    fun persistSafFolder(uri: Uri): String = permissionsManager.persistSafFolderPermission(uri)

    suspend fun addPickedVideos(uris: List<Uri>, safFolderUri: String) {
        val current = _pickerUris.value.toMutableList()
        uris.forEach { uri ->
            if (uri !in current) current += uri
        }
        _pickerUris.value = current
        refreshVideos(safFolderUri)
    }

    suspend fun refreshVideos(safFolderUri: String = ""): List<VideoItem> {
        refreshPermissionState()
        val scanned = videoScanner.scanDeviceVideos(
            extraPickerUris = _pickerUris.value,
            safTreeUriString = safFolderUri
        )
        _rawVideos.value = scanned
        return scanned
    }

    suspend fun loadThumbnail(uriString: String): Bitmap? = videoScanner.loadVideoThumbnail(uriString)

    suspend fun enrichVideoMetadata(video: VideoItem): VideoItem {
        if (video.fps > 0f && video.bitrateBps > 0L) return video
        val meta = videoScanner.inspectMetadataQuick(Uri.parse(video.uriString))
        val updated = video.copy(
            durationMs = if (video.durationMs > 0L) video.durationMs else meta.durationMs,
            width = if (video.width > 0) video.width else meta.width,
            height = if (video.height > 0) video.height else meta.height,
            bitrateBps = if (meta.bitrateBps > 0L) meta.bitrateBps else video.bitrateBps,
            fps = if (meta.fps > 0f) meta.fps else video.fps
        )
        _rawVideos.value = _rawVideos.value.map {
            if (it.uriString == updated.uriString) updated else it
        }
        return updated
    }

    suspend fun toggleFavorite(videoUri: String) {
        val currentlyFav = videoTagDao.isFavorite(videoUri)
        if (currentlyFav) {
            videoTagDao.deleteTag(videoUri, FAVORITE_TAG_KEY)
        } else {
            videoTagDao.upsert(
                VideoTagEntity(
                    videoUri = videoUri,
                    tagName = FAVORITE_TAG_KEY,
                    isFavorite = true
                )
            )
        }
    }

    suspend fun addCustomTag(videoUri: String, tag: String) {
        val cleaned = tag.trim()
        if (cleaned.isBlank()) return
        videoTagDao.upsert(
            VideoTagEntity(
                videoUri = videoUri,
                tagName = cleaned,
                isFavorite = false
            )
        )
    }

    suspend fun removeCustomTag(videoUri: String, tag: String) {
        videoTagDao.deleteTag(videoUri, tag)
    }

    suspend fun addBookmark(videoUri: String, title: String, positionMs: Long, label: String) {
        bookmarkDao.insert(
            VideoBookmarkEntity(
                videoUri = videoUri,
                videoTitle = title,
                positionMs = positionMs,
                label = label.ifBlank { "علامة مرجعية" }
            )
        )
    }

    fun buildSmartAlbums(videos: List<VideoItem>, largeThresholdMb: Int): List<SmartAlbum> {
        val thresholdBytes = largeThresholdMb.toLong() * 1024L * 1024L
        return listOf(
            SmartAlbumType.ALL to videos,
            SmartAlbumType.ULTRA_HD_4K to videos.filter { it.is4K },
            SmartAlbumType.FULL_HD_1080P to videos.filter { it.is1080p },
            SmartAlbumType.HIGH_FPS_60 to videos.filter { it.isHighFps },
            SmartAlbumType.PORTRAIT to videos.filter { it.orientation == VideoOrientation.PORTRAIT },
            SmartAlbumType.LANDSCAPE to videos.filter { it.orientation == VideoOrientation.LANDSCAPE },
            SmartAlbumType.LARGE_FILES to videos.filter { it.sizeBytes >= thresholdBytes },
            SmartAlbumType.FAVORITES to videos.filter { it.isFavorite }
        ).map { (type, list) ->
            SmartAlbum(
                type = type,
                count = list.size,
                totalSizeBytes = list.sumOf { it.sizeBytes }
            )
        }
    }

    fun applyGalleryFilter(
        videos: List<VideoItem>,
        filter: GalleryFilter,
        largeThresholdMb: Int
    ): List<VideoItem> {
        val largeBytes = largeThresholdMb.toLong() * 1024L * 1024L
        val minBytes = filter.minSizeMb.toLong() * 1024L * 1024L

        val filtered = videos.filter { video ->
            val albumOk = when (filter.selectedAlbum) {
                SmartAlbumType.ALL -> true
                SmartAlbumType.ULTRA_HD_4K -> video.is4K
                SmartAlbumType.FULL_HD_1080P -> video.is1080p
                SmartAlbumType.HIGH_FPS_60 -> video.isHighFps
                SmartAlbumType.PORTRAIT -> video.orientation == VideoOrientation.PORTRAIT
                SmartAlbumType.LANDSCAPE -> video.orientation == VideoOrientation.LANDSCAPE
                SmartAlbumType.LARGE_FILES -> video.sizeBytes >= largeBytes
                SmartAlbumType.FAVORITES -> video.isFavorite
            }
            val queryOk = filter.query.isBlank() ||
                video.title.contains(filter.query, ignoreCase = true) ||
                video.folderName.contains(filter.query, ignoreCase = true) ||
                video.tags.any { it.contains(filter.query, ignoreCase = true) }
            val formatOk = filter.formatFilter == "الكل" ||
                video.formatLabel.equals(filter.formatFilter, ignoreCase = true)
            val resOk = when (filter.resolutionFilter) {
                ResolutionFilter.ALL -> true
                ResolutionFilter.UHD_4K -> video.is4K
                ResolutionFilter.FHD_1080 -> video.is1080p
                ResolutionFilter.HD_720 -> !video.is4K && !video.is1080p && maxOf(video.width, video.height) >= 1260
                ResolutionFilter.SD -> maxOf(video.width, video.height) < 1260
            }
            val orientOk = when (filter.orientationFilter) {
                OrientationFilter.ALL -> true
                OrientationFilter.PORTRAIT -> video.orientation == VideoOrientation.PORTRAIT
                OrientationFilter.LANDSCAPE -> video.orientation == VideoOrientation.LANDSCAPE
                OrientationFilter.SQUARE -> video.orientation == VideoOrientation.SQUARE
            }
            val durOk = when (filter.durationFilter) {
                DurationFilter.ALL -> true
                DurationFilter.SHORT -> video.durationMs < 60_000L
                DurationFilter.MEDIUM -> video.durationMs in 60_000L..300_000L
                DurationFilter.LONG -> video.durationMs > 300_000L
            }
            val sizeOk = video.sizeBytes >= minBytes
            val fpsOk = !filter.only60Fps || video.isHighFps
            val tagOk = filter.selectedTag.isBlank() || video.tags.contains(filter.selectedTag)

            albumOk && queryOk && formatOk && resOk && orientOk && durOk && sizeOk && fpsOk && tagOk
        }

        return when (filter.sortOption) {
            SortOption.DATE_DESC -> filtered.sortedByDescending { it.dateModifiedSec }
            SortOption.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
            SortOption.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
            SortOption.NAME_ASC -> filtered.sortedBy { it.title.lowercase() }
        }
    }

    suspend fun scanDuplicates(
        videos: List<VideoItem>,
        maxHamming: Int,
        onProgress: (DuplicateDetectorEngine.ScanProgress) -> Unit
    ): List<DuplicateGroup> {
        val groups = duplicateEngine.findDuplicates(videos, maxHamming, onProgress)
        taskLogDao.insert(
            TaskLogEntity(
                taskType = "DUPLICATE_SCAN",
                title = "فحص التكرار (dHash + SHA-256)",
                detail = "تم فحص ${videos.size} فيديو والعثور على ${groups.size} مجموعات مكررة.",
                status = "SUCCESS"
            )
        )
        return groups
    }

    fun analyzeStorage(videos: List<VideoItem>, largeThresholdMb: Int): StorageStats =
        storageAnalyzer.analyze(videos, largeThresholdMb)

    fun getLargeFiles(videos: List<VideoItem>, thresholdMb: Int): List<VideoItem> =
        storageAnalyzer.filterLargeFiles(videos, thresholdMb)

    suspend fun inspectCodecs(): List<CodecCapabilityInfo> {
        val codecs = codecInspector.inspectDeviceVideoCodecs()
        taskLogDao.insert(
            TaskLogEntity(
                taskType = "CODEC_CHECK",
                title = "فحص قدرات الترميز بالعتاد",
                detail = "تم رصد ${codecs.count { it.isHardwareAccelerated }} وحدة ترميز عتادية من أصل ${codecs.size}.",
                status = "SUCCESS"
            )
        )
        return codecs
    }

    fun buildDeleteIntentSender(uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uris.isNotEmpty()) {
            return runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
            }.getOrNull()
        }
        return null
    }

    fun deleteDirectlyLegacy(uris: List<Uri>): Int {
        var deleted = 0
        uris.forEach { uri ->
            runCatching {
                if (context.contentResolver.delete(uri, null, null) > 0) deleted++
            }
        }
        return deleted
    }

    companion object {
        const val FAVORITE_TAG_KEY = "__FAVORITE__"
    }
}
