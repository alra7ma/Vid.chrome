package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.data.local.db.VideoHashCacheDao
import com.example.data.local.db.VideoHashCacheEntity
import com.example.domain.model.DuplicateCandidate
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.DuplicateMatchType
import com.example.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.abs

class DuplicateDetectorEngine(
    private val context: Context,
    private val hashCacheDao: VideoHashCacheDao
) {

    data class ScanProgress(
        val processed: Int,
        val total: Int,
        val currentVideoTitle: String
    )

    suspend fun findDuplicates(
        videos: List<VideoItem>,
        maxHammingThreshold: Int = 10,
        onProgress: (ScanProgress) -> Unit = {}
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        if (videos.size < 2) return@withContext emptyList()

        val fingerprints = mutableListOf<VideoFingerprint>()

        videos.forEachIndexed { index, video ->
            onProgress(ScanProgress(index + 1, videos.size, video.title))
            val fp = getOrComputeFingerprint(video)
            if (fp != null) {
                fingerprints += fp
            }
        }

        val groups = mutableListOf<DuplicateGroup>()
        val assignedUris = mutableSetOf<String>()

        // 1. Exact SHA-256 groups
        val bySha = fingerprints
            .filter { it.sha256.isNotBlank() }
            .groupBy { it.sha256 }

        bySha.forEach { (sha, matches) ->
            if (matches.size > 1) {
                val sorted = matches.sortedByDescending { it.video.sizeBytes }
                sorted.forEach { assignedUris += it.video.uriString }
                val savings = sorted.drop(1).sumOf { it.video.sizeBytes }
                groups += DuplicateGroup(
                    groupId = "sha_${sha.take(12)}",
                    matchType = DuplicateMatchType.EXACT_SHA256,
                    similarityPercent = 100,
                    candidates = sorted.map {
                        DuplicateCandidate(
                            video = it.video,
                            sha256 = it.sha256,
                            frameHashes = it.dHashes,
                            hammingDistanceFromAnchor = 0
                        )
                    },
                    potentialSavingsBytes = savings
                )
            }
        }

        // 2. Perceptual dHash groups (catches WhatsApp / Telegram re-compression & resizing)
        val remaining = fingerprints.filter {
            it.video.uriString !in assignedUris && it.dHashes.isNotEmpty()
        }

        val visited = mutableSetOf<String>()
        for (i in remaining.indices) {
            val anchor = remaining[i]
            if (anchor.video.uriString in visited) continue

            val cluster = mutableListOf(
                DuplicateCandidate(
                    video = anchor.video,
                    sha256 = anchor.sha256,
                    frameHashes = anchor.dHashes,
                    hammingDistanceFromAnchor = 0
                )
            )
            var worstDistance = 0

            for (j in (i + 1) until remaining.size) {
                val candidate = remaining[j]
                if (candidate.video.uriString in visited) continue

                // Quick duration sanity guard (within 15% or <= 3 seconds difference)
                val durDiff = abs(anchor.video.durationMs - candidate.video.durationMs)
                val maxAllowedDurDiff = maxOf(3_000L, (anchor.video.durationMs * 0.15).toLong())
                if (anchor.video.durationMs > 0 && candidate.video.durationMs > 0 && durDiff > maxAllowedDurDiff) {
                    continue
                }

                val dist = compareFrameSignatures(anchor.dHashes, candidate.dHashes)
                if (dist <= maxHammingThreshold) {
                    visited += candidate.video.uriString
                    worstDistance = maxOf(worstDistance, dist)
                    cluster += DuplicateCandidate(
                        video = candidate.video,
                        sha256 = candidate.sha256,
                        frameHashes = candidate.dHashes,
                        hammingDistanceFromAnchor = dist
                    )
                }
            }

            if (cluster.size > 1) {
                visited += anchor.video.uriString
                val sortedCluster = cluster.sortedByDescending { it.video.sizeBytes }
                val similarity = (((64.0 - worstDistance) / 64.0) * 100.0).toInt().coerceIn(50, 99)
                val savings = sortedCluster.drop(1).sumOf { it.video.sizeBytes }
                groups += DuplicateGroup(
                    groupId = "dhash_${anchor.video.id}",
                    matchType = DuplicateMatchType.VISUAL_DHASH,
                    similarityPercent = similarity,
                    candidates = sortedCluster,
                    potentialSavingsBytes = savings
                )
            }
        }

        groups.sortedByDescending { it.potentialSavingsBytes }
    }

    private suspend fun getOrComputeFingerprint(video: VideoItem): VideoFingerprint? {
        val cached = hashCacheDao.getByUri(video.uriString)
        if (cached != null &&
            cached.sizeBytes == video.sizeBytes &&
            cached.dateModifiedSec == video.dateModifiedSec
        ) {
            val parsedHashes = cached.dHashSamplesCsv
                .split(',')
                .filter { it.isNotBlank() }
                .mapNotNull { runCatching { it.toULong(16).toLong() }.getOrNull() }
            return VideoFingerprint(video, cached.sha256, parsedHashes)
        }

        val uri = Uri.parse(video.uriString)
        val sha256 = computeSha256(uri)
        val dHashes = computeMultiFrameDHashes(uri, video.durationMs)

        if (sha256.isBlank() && dHashes.isEmpty()) return null

        val csv = dHashes.joinToString(",") { it.toULong().toString(16) }
        hashCacheDao.upsert(
            VideoHashCacheEntity(
                videoUri = video.uriString,
                sizeBytes = video.sizeBytes,
                dateModifiedSec = video.dateModifiedSec,
                sha256 = sha256,
                dHashSamplesCsv = csv
            )
        )
        return VideoFingerprint(video, sha256, dHashes)
    }

    private fun computeSha256(uri: Uri): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(16 * 1024)
                var read = stream.read(buffer)
                while (read != -1) {
                    digest.update(buffer, 0, read)
                    read = stream.read(buffer)
                }
            } ?: return ""
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private fun computeMultiFrameDHashes(uri: Uri, knownDurationMs: Long): List<Long> {
        val retriever = MediaMetadataRetriever()
        val hashes = mutableListOf<Long>()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = if (knownDurationMs > 0L) {
                knownDurationMs
            } else {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            }

            val samplePercents = listOf(0.15, 0.40, 0.65, 0.85)
            val timestampsUs = if (durationMs > 1_000L) {
                samplePercents.map { (durationMs * 1_000L * it).toLong() }
            } else {
                listOf(0L)
            }

            timestampsUs.forEach { timeUs ->
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    hashes += computeBitmapDHash(frame)
                    frame.recycle()
                }
            }
        } catch (_: Throwable) {
            // Skip unreadable frame gracefully
        } finally {
            runCatching { retriever.release() }
        }
        return hashes
    }

    private fun computeBitmapDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val luma = IntArray(9 * 8)
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val pixel = scaled.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                luma[y * 9 + x] = (299 * r + 587 * g + 114 * b) / 1000
            }
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return computeDHashFromLuma(luma)
    }

    data class VideoFingerprint(
        val video: VideoItem,
        val sha256: String,
        val dHashes: List<Long>
    )

    companion object {
        /**
         * Computes a 64-bit Perceptual Difference Hash (dHash) from a 9x8 grayscale luma array.
         */
        fun computeDHashFromLuma(luma9x8: IntArray): Long {
            require(luma9x8.size == 72) { "Expected 9x8 (72) luma pixels" }
            var hash = 0L
            var bitIndex = 0
            for (y in 0 until 8) {
                val rowOffset = y * 9
                for (x in 0 until 8) {
                    if (luma9x8[rowOffset + x] > luma9x8[rowOffset + x + 1]) {
                        hash = hash or (1L shl bitIndex)
                    }
                    bitIndex++
                }
            }
            return hash
        }

        fun hammingDistance(a: Long, b: Long): Int {
            return java.lang.Long.bitCount(a xor b)
        }

        fun compareFrameSignatures(hashesA: List<Long>, hashesB: List<Long>): Int {
            val count = minOf(hashesA.size, hashesB.size)
            if (count == 0) return 64
            var total = 0
            for (i in 0 until count) {
                total += hammingDistance(hashesA[i], hashesB[i])
            }
            return total / count
        }
    }
}
