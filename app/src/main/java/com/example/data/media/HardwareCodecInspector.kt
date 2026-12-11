package com.example.data.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.example.domain.model.CodecCapabilityInfo
import com.example.domain.model.CodecDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HardwareCodecInspector {

    private val targetVideoMimes = mapOf(
        MediaFormat.MIMETYPE_VIDEO_AVC to "H.264 (AVC)",
        MediaFormat.MIMETYPE_VIDEO_HEVC to "H.265 (HEVC)",
        "video/av01" to "AV1",
        MediaFormat.MIMETYPE_VIDEO_VP9 to "VP9"
    )

    suspend fun inspectDeviceVideoCodecs(): List<CodecCapabilityInfo> = withContext(Dispatchers.Default) {
        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        val results = mutableListOf<CodecCapabilityInfo>()

        codecList.codecInfos.forEach { info ->
            // Skip Android alias entries on API 29+ to prevent duplicate rows
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info.isAlias) return@forEach

            val direction = if (info.isEncoder) CodecDirection.ENCODER else CodecDirection.DECODER
            val isHardware = isHardwareCodec(info)

            info.supportedTypes.forEach { mime ->
                val family = targetVideoMimes[mime.lowercase()] ?: return@forEach
                val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: return@forEach
                val videoCaps = caps.videoCapabilities ?: return@forEach

                val maxW = videoCaps.supportedWidths.upper
                val maxH = videoCaps.supportedHeights.upper
                val maxBitrate = videoCaps.bitrateRange.upper

                val fps1080 = runCatching {
                    if (videoCaps.isSizeSupported(1920, 1080)) {
                        videoCaps.getSupportedFrameRatesFor(1920, 1080).upper.toInt()
                    } else 0
                }.getOrDefault(0)

                val fps4K = runCatching {
                    if (videoCaps.isSizeSupported(3840, 2160)) {
                        videoCaps.getSupportedFrameRatesFor(3840, 2160).upper.toInt()
                    } else 0
                }.getOrDefault(0)

                val supports10Bit = caps.profileLevels.any { pl ->
                    when (mime.lowercase()) {
                        MediaFormat.MIMETYPE_VIDEO_HEVC ->
                            pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                                pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
                        "video/av01" ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10 ||
                                    pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10 ||
                                    pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
                            } else false
                        MediaFormat.MIMETYPE_VIDEO_AVC ->
                            pl.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10
                        else -> false
                    }
                }

                results += CodecCapabilityInfo(
                    codecName = info.name,
                    familyLabel = family,
                    mimeType = mime,
                    direction = direction,
                    isHardwareAccelerated = isHardware,
                    maxWidth = maxW,
                    maxHeight = maxH,
                    maxFpsAt1080p = fps1080,
                    maxFpsAt4K = fps4K,
                    maxBitrateBps = maxBitrate,
                    supports10Bit = supports10Bit
                )
            }
        }

        results.sortedWith(
            compareByDescending<CodecCapabilityInfo> { it.isHardwareAccelerated }
                .thenBy { it.familyLabel }
                .thenBy { it.direction.ordinal }
        )
    }

    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated
        }
        val name = info.name.lowercase()
        val isSoftware = name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains(".sw.")
        return !isSoftware
    }
}
