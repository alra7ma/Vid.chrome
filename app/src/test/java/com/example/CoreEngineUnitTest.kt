package com.example

import com.example.core.util.FormatUtils
import com.example.data.local.media.DuplicateDetectorEngine
import com.example.data.local.media.StorageAnalyzer
import com.example.data.model.VideoItem
import com.example.data.model.VideoOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreEngineUnitTest {

    @Test
    fun dhash_identical_luma_returns_zero_hamming_distance() {
        val luma = IntArray(72) { idx -> (idx * 3) % 255 }
        val hashA = DuplicateDetectorEngine.computeDHashFromLuma(luma)
        val hashB = DuplicateDetectorEngine.computeDHashFromLuma(luma.copyOf())
        assertEquals(0, DuplicateDetectorEngine.hammingDistance(hashA, hashB))
    }

    @Test
    fun dhash_recompressed_slight_luma_shift_stays_within_threshold() {
        val base = IntArray(72) { idx ->
            val x = idx % 9
            x * 25 // clear horizontal brightness gradient
        }
        // Simulate minor WhatsApp compression noise (+2/-2)
        val recompressed = IntArray(72) { idx ->
            val x = idx % 9
            (x * 25) + if (idx % 2 == 0) 2 else -2
        }
        val hashA = DuplicateDetectorEngine.computeDHashFromLuma(base)
        val hashB = DuplicateDetectorEngine.computeDHashFromLuma(recompressed)
        val dist = DuplicateDetectorEngine.hammingDistance(hashA, hashB)
        assertTrue("Expected small Hamming distance, got $dist", dist <= 4)
    }

    @Test
    fun format_utils_formats_size_duration_and_resolution_correctly() {
        assertEquals("1.50 GB", FormatUtils.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("02:05", FormatUtils.formatDuration(125_000L))
        assertEquals("4K", FormatUtils.formatResolutionBadge(3840, 2160))
        assertEquals("1080p", FormatUtils.formatResolutionBadge(1080, 1920))
    }

    @Test
    fun storage_analyzer_identifies_large_files_and_folders() {
        val videos = listOf(
            VideoItem(
                id = 1,
                uriString = "content://v/1",
                title = "cinema_4k.mp4",
                folderName = "Camera",
                durationMs = 60_000L,
                width = 3840,
                height = 2160,
                sizeBytes = 320L * 1024L * 1024L,
                mimeType = "video/mp4",
                formatLabel = "MP4",
                dateModifiedSec = 1000L
            ),
            VideoItem(
                id = 2,
                uriString = "content://v/2",
                title = "reel.mp4",
                folderName = "WhatsApp Video",
                durationMs = 15_000L,
                width = 1080,
                height = 1920,
                sizeBytes = 12L * 1024L * 1024L,
                mimeType = "video/mp4",
                formatLabel = "MP4",
                dateModifiedSec = 900L
            )
        )

        val analyzer = StorageAnalyzer()
        val stats = analyzer.analyze(videos, largeFileThresholdMb = 100)
        assertEquals(2, stats.totalVideosCount)
        assertEquals(1, stats.largeFilesCount)
        assertEquals(1, stats.count4K)
        assertEquals(1, stats.count1080p)
        assertEquals(VideoOrientation.PORTRAIT, videos[1].orientation)
    }
}
