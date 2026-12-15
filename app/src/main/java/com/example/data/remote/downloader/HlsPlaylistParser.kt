package com.example.data.remote.downloader

import com.example.data.model.HlsSegment
import com.example.data.model.HlsVariant
import com.example.data.model.ParsedHlsPlaylist
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object HlsPlaylistParser {

    fun parseM3u8(content: String, baseUrl: String): ParsedHlsPlaylist {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) {
            val variants = mutableListOf<HlsVariant>()
            var idx = 0
            while (idx < lines.size) {
                val line = lines[idx]
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val res = Regex("""RESOLUTION=([0-9x]+)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    val codecs = Regex("""CODECS="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    val uriLine = lines.drop(idx + 1).firstOrNull { !it.startsWith("#") }.orEmpty()
                    if (uriLine.isNotBlank()) {
                        variants += HlsVariant(
                            bandwidth = bw,
                            resolution = res,
                            codecs = codecs,
                            uri = resolveUrl(baseUrl, uriLine)
                        )
                    }
                }
                idx++
            }
            return ParsedHlsPlaylist(isMaster = true, variants = variants)
        }

        var mediaSeq = 0L
        var keyMethod = "NONE"
        var keyUri = ""
        var keyIvHex = ""
        var initUri = ""
        var pendingDuration = 0.0
        val segments = mutableListOf<HlsSegment>()
        var hasEndList = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) -> {
                    mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-ENDLIST", true) -> {
                    hasEndList = true
                }
                line.startsWith("#EXT-X-MAP:", true) -> {
                    val rawUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    if (rawUri.isNotBlank()) initUri = resolveUrl(baseUrl, rawUri)
                }
                line.startsWith("#EXT-X-KEY:", true) -> {
                    keyMethod = Regex("""METHOD=([A-Z0-9-]+)""").find(line)?.groupValues?.getOrNull(1) ?: "NONE"
                    val rawUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    keyUri = if (rawUri.isNotBlank()) resolveUrl(baseUrl, rawUri) else ""
                    keyIvHex = Regex("""IV=0[xX]([0-9A-Fa-f]+)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                }
                line.startsWith("#EXTINF:", true) -> {
                    pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                }
                !line.startsWith("#") -> {
                    val seq = mediaSeq + segments.size
                    segments += HlsSegment(
                        sequenceNumber = seq,
                        durationSec = pendingDuration,
                        uri = resolveUrl(baseUrl, line),
                        keyMethod = keyMethod,
                        keyUri = keyUri,
                        ivHex = keyIvHex
                    )
                    pendingDuration = 0.0
                }
            }
        }

        return ParsedHlsPlaylist(
            isMaster = false,
            segments = segments,
            initSegmentUri = initUri,
            mediaSequenceStart = mediaSeq,
            isLiveStream = !hasEndList
        )
    }

    fun buildHlsIv(sequenceNumber: Long, explicitIvHex: String): ByteArray {
        if (explicitIvHex.isNotBlank()) {
            val padded = explicitIvHex.padStart(32, '0').takeLast(32)
            return ByteArray(16) { i ->
                padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
        val iv = ByteArray(16)
        var v = sequenceNumber
        for (i in 15 downTo 8) {
            iv[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return iv
    }

    fun decryptAes128Segment(encrypted: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val secretKey = SecretKeySpec(keyBytes.copyOf(16), "AES")
        val ivSpec = IvParameterSpec(ivBytes.copyOf(16))
        cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec)
        return cipher.doFinal(encrypted)
    }

    fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        return runCatching { URL(URL(baseUrl), relativeOrAbsolute).toString() }
            .getOrDefault(relativeOrAbsolute)
    }
}
