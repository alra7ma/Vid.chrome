package com.example.data.local.stage8

import com.example.data.model.CompressionPlanEstimate
import com.example.data.model.CompressionResolutionPreset
import com.example.data.model.VideoCompressionCodec
import kotlin.math.roundToInt

object CompressionEstimator {

    /**
     * Computes exact bitrate, height recommendation, and output size estimate for either
     * manual bitrate mode or Target File Size (MB) mode (e.g. 10MB / 25MB / 100MB / Custom).
     */
    fun estimatePlan(
        durationMs: Long,
        originalSizeBytes: Long,
        codec: VideoCompressionCodec,
        resolutionPreset: CompressionResolutionPreset,
        manualVideoBitrateKbps: Int,
        targetFileSizeMb: Float? = null,
        audioBitrateKbps: Int = 128
    ): CompressionPlanEstimate {
        val durSec = (durationMs.coerceAtLeast(1000L) / 1000.0)
        val audioBps = audioBitrateKbps.coerceIn(64, 192) * 1000

        val rawVideoBps: Int
        val recHeight: Int
        if (targetFileSizeMb != null && targetFileSizeMb > 0f) {
            val targetBits = (targetFileSizeMb * 1024.0 * 1024.0 * 8.0 * 0.94).toLong()
            val totalBps = (targetBits / durSec).toLong()
            val usableAudioBps = if (totalBps < 380_000L) 64_000 else audioBps
            rawVideoBps = (totalBps - usableAudioBps).coerceIn(180_000L, 18_000_000L).toInt()
            recHeight = when {
                resolutionPreset != CompressionResolutionPreset.ORIGINAL -> resolutionPreset.maxHeight
                rawVideoBps < 480_000 -> 360
                rawVideoBps < 950_000 -> 480
                rawVideoBps < 2_400_000 -> 720
                else -> 1080
            }
            val estBytes = (((rawVideoBps.toLong() + usableAudioBps.toLong()) * durSec) / 8.0).toLong()
            val pct = if (originalSizeBytes > 0L) ((estBytes * 100L) / originalSizeBytes).toInt().coerceIn(5, 100) else 50
            return CompressionPlanEstimate(
                estimatedSizeBytes = estBytes,
                calculatedVideoBitrateBps = rawVideoBps,
                audioBitrateBps = usableAudioBps,
                recommendedMaxHeight = recHeight,
                compressionRatioPercent = pct
            )
        } else {
            rawVideoBps = ((manualVideoBitrateKbps.coerceIn(250, 25_000) * 1000f) * codec.sizeMultiplier).roundToInt()
            recHeight = resolutionPreset.maxHeight
            val estBytes = (((rawVideoBps.toLong() + audioBps.toLong()) * durSec) / 8.0).toLong()
            val pct = if (originalSizeBytes > 0L) ((estBytes * 100L) / originalSizeBytes).toInt().coerceIn(5, 100) else 55
            return CompressionPlanEstimate(
                estimatedSizeBytes = estBytes,
                calculatedVideoBitrateBps = rawVideoBps,
                audioBitrateBps = audioBps,
                recommendedMaxHeight = recHeight,
                compressionRatioPercent = pct
            )
        }
    }
}
