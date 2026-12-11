package com.example.data.media

import android.os.Environment
import android.os.StatFs
import com.example.domain.model.FolderStorageBreakdown
import com.example.domain.model.StorageStats
import com.example.domain.model.VideoItem

class StorageAnalyzer {

    fun analyze(videos: List<VideoItem>, largeFileThresholdMb: Int): StorageStats {
        val (totalDevice, freeDevice) = readDeviceStorageSpace()
        val usedDevice = (totalDevice - freeDevice).coerceAtLeast(0L)
        val thresholdBytes = largeFileThresholdMb.toLong() * 1024L * 1024L

        val largeVideos = videos.filter { it.sizeBytes >= thresholdBytes }
        val count4K = videos.count { it.is4K }
        val count1080p = videos.count { it.is1080p }
        val countOther = videos.size - count4K - count1080p

        val folders = videos
            .groupBy { it.folderName }
            .map { (folder, list) ->
                FolderStorageBreakdown(
                    folderName = folder,
                    videoCount = list.size,
                    totalBytes = list.sumOf { it.sizeBytes }
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(8)

        return StorageStats(
            totalDeviceBytes = totalDevice,
            freeDeviceBytes = freeDevice,
            usedDeviceBytes = usedDevice,
            totalVideosCount = videos.size,
            totalVideosBytes = videos.sumOf { it.sizeBytes },
            largeFilesCount = largeVideos.size,
            largeFilesBytes = largeVideos.sumOf { it.sizeBytes },
            count4K = count4K,
            count1080p = count1080p,
            countOtherRes = countOther,
            folderBreakdowns = folders
        )
    }

    fun filterLargeFiles(videos: List<VideoItem>, thresholdMb: Int): List<VideoItem> {
        val thresholdBytes = thresholdMb.toLong() * 1024L * 1024L
        return videos
            .filter { it.sizeBytes >= thresholdBytes }
            .sortedByDescending { it.sizeBytes }
    }

    private fun readDeviceStorageSpace(): Pair<Long, Long> {
        return runCatching {
            val path = Environment.getDataDirectory()
            val stat = StatFs(path.path)
            val total = stat.blockSizeLong * stat.blockCountLong
            val available = stat.blockSizeLong * stat.availableBlocksLong
            total to available
        }.getOrDefault(0L to 0L)
    }
}
