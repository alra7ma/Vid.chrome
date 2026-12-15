package com.example.data.remote.network

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.rethrowIfCancellation
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.TaskCategory
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

internal class LocalWifiTransferHandler(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val taskCenterManager: TaskCenterManager
) {
    suspend fun handleRawUpload(
        input: InputStream,
        contentLength: Long,
        fileName: String,
        out: OutputStream,
        onUploadSucceeded: (fileName: String) -> Unit
    ) {
        if (contentLength <= 0L || contentLength > MAX_UPLOAD_BYTES) {
            sendJson(out, """{"ok":false,"error":"Invalid or oversized upload"}""", 413)
            return
        }
        val availableBytes = runCatching { android.os.StatFs(context.cacheDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (contentLength + 64L * 1024L * 1024L > availableBytes) {
            sendJson(out, """{"ok":false,"error":"Insufficient device storage"}""", 507)
            return
        }
        val safeFileName = sanitizeTransferFileName(fileName)
        val taskId = "upload_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "استقبال ملف عبر Wi-Fi: $safeFileName",
            detail = "جاري نقل الملف من المتصفح...",
            category = TaskCategory.WIFI_TRANSFER,
            indeterminate = false
        )

        val uploadDir = File(context.cacheDir, "wifi_uploads").apply { mkdirs() }
        val temp = resolveConfinedTransferFile(uploadDir, "up_${System.currentTimeMillis()}_$safeFileName")
        var remaining = contentLength
        var received = 0L

        runCatching {
            temp.outputStream().use { fos ->
                val buf = ByteArray(16 * 1024)
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val r = input.read(buf, 0, toRead)
                    if (r <= 0) break
                    fos.write(buf, 0, r)
                    remaining -= r
                    received += r
                    taskCenterManager.updateTask(
                        taskId,
                        received.toFloat() / contentLength.toFloat(),
                        "${received / 1024} KB"
                    )
                }
            }
            val saved = saveFileToDownloadsOrMovies(temp, safeFileName, "video/mp4")
            temp.delete()
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "WIFI_UPLOAD",
                title = "استقبال لاسلكي: $safeFileName",
                detail = "تم حفظ الملف (${received / 1024} KB) في الجهاز.",
                success = saved != null
            )
            if (saved != null) {
                onUploadSucceeded(safeFileName)
                mediaRepository.refreshVideos()
                sendJson(
                    out,
                    JSONObject().apply {
                        put("ok", true)
                        put("savedUri", saved)
                    }.toString()
                )
            } else {
                sendJson(out, """{"ok":false,"error":"Failed to save"}""", 500)
            }
        }.onFailure { err ->
            err.rethrowIfCancellation()
            runCatching { temp.delete() }
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "WIFI_UPLOAD",
                title = "فشل استقبال: $safeFileName",
                detail = err.localizedMessage ?: "خطأ في النقل",
                success = false
            )
            sendJson(out, """{"ok":false}""", 500)
        }
    }

    suspend fun streamVideoUri(
        uriString: String,
        asAttachment: Boolean,
        rangeHeader: String?,
        out: OutputStream
    ) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull()
        if (uri == null) {
            sendText(out, 400, "Invalid video URI")
            return
        }
        val detectedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val isIndexed = runCatching {
            mediaRepository.indexedVideos.first().any { it.uriString == uriString }
        }.onFailure { it.rethrowIfCancellation() }.getOrDefault(false)
        if (!isAllowedStreamUri(context.packageName, uri, detectedMime, isIndexed)) {
            sendText(out, 403, "Forbidden stream target")
            return
        }

        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        val mime = detectedMime ?: "video/mp4"

        if (pfd == null) {
            sendText(out, 404, "Video not accessible")
            return
        }

        val totalSize = pfd.statSize
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { stream ->
            if (totalSize > 0 && rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val rangeSpec = rangeHeader.removePrefix("bytes=").split("-")
                val start = (rangeSpec.getOrNull(0)?.toLongOrNull() ?: 0L).coerceIn(0L, totalSize - 1)
                val end = (rangeSpec.getOrNull(1)?.toLongOrNull() ?: (totalSize - 1))
                    .coerceIn(start, totalSize - 1)
                val len = (end - start + 1).coerceAtLeast(0L)

                var toSkip = start
                while (toSkip > 0L) {
                    val skipped = stream.skip(toSkip)
                    if (skipped <= 0L) break
                    toSkip -= skipped
                }
                val header = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Type: $mime\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Range: bytes $start-$end/$totalSize\r\n")
                    append("Content-Length: $len\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.US_ASCII))
                copyFixed(stream, out, len)
            } else {
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $mime\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (totalSize > 0) append("Content-Length: $totalSize\r\n")
                    if (asAttachment) {
                        append("Content-Disposition: attachment; filename=\"video_${System.currentTimeMillis()}.mp4\"\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.US_ASCII))
                stream.copyTo(out, 16 * 1024)
            }
            out.flush()
        }
    }

    fun saveFileToDownloadsOrMovies(file: File, fileName: String, mime: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, if (mime.startsWith("video/")) mime else "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: error("Failed to open output stream")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek"
            ).apply { mkdirs() }
            val dest = resolveConfinedTransferFile(dir, fileName)
            file.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }

    private fun copyFixed(input: InputStream, out: OutputStream, bytesToCopy: Long) {
        val buf = ByteArray(16 * 1024)
        var rem = bytesToCopy
        while (rem > 0) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (r <= 0) break
            out.write(buf, 0, r)
            rem -= r
        }
    }

    fun readLineAscii(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            b = input.read()
        }
        return baos.toString("UTF-8")
    }

    fun readFixedBytes(input: InputStream, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val data = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(data, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) data else data.copyOf(offset)
    }

    fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to pair.substring(eq + 1)
        }.toMap()
    }

    fun sendHtml(out: OutputStream, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    fun sendJson(out: OutputStream, json: String, status: Int = 200) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val statusText = if (status == 200) "OK" else "Error"
        val header = "HTTP/1.1 $status $statusText\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    fun sendText(out: OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status Status\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    companion object {
        fun sanitizeTransferFileName(raw: String): String {
            val leaf = File(raw).name.trim()
            val cleaned = leaf.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
                .trim('.')
            return cleaned.ifBlank { "wifi_transfer_${System.currentTimeMillis()}.mp4" }.take(96)
        }

        fun resolveConfinedTransferFile(baseDir: File, fileName: String): File {
            val safeLeaf = sanitizeTransferFileName(fileName)
            val candidate = File(baseDir, safeLeaf).canonicalFile
            require(MediaCodecCompatUtils.isCanonicalChildOf(candidate, baseDir)) {
                "مسار ملف غير مسموح"
            }
            return candidate
        }

        private const val MAX_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L

        fun isDisallowedIpAddress(addr: java.net.InetAddress): Boolean {
            return addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
        }

        fun isAllowedRemoteDownloadUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank()) return false
            return runCatching {
                val parsed = URL(trimmed)
                val protocol = parsed.protocol.lowercase()
                if (protocol != "http" && protocol != "https") return@runCatching false
                val host = parsed.host?.trim()?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return@runCatching false
                if (host.isBlank()) return@runCatching false
                if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") || host == "0.0.0.0") {
                    return@runCatching false
                }
                // Check IPv4/IPv6 numeric literals offline-safely without triggering DNS failures in unit tests
                val ipv4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""").matchEntire(host)
                if (ipv4 != null) {
                    val o1 = ipv4.groupValues[1].toIntOrNull() ?: return@runCatching false
                    val o2 = ipv4.groupValues[2].toIntOrNull() ?: return@runCatching false
                    val o3 = ipv4.groupValues[3].toIntOrNull() ?: return@runCatching false
                    val o4 = ipv4.groupValues[4].toIntOrNull() ?: return@runCatching false
                    if (o1 > 255 || o2 > 255 || o3 > 255 || o4 > 255) return@runCatching false
                    val isPrivateOrReserved = o1 == 0 || o1 == 10 || o1 == 127 ||
                        (o1 == 169 && o2 == 254) ||
                        (o1 == 172 && o2 in 16..31) ||
                        (o1 == 192 && o2 == 168) ||
                        (o1 == 100 && o2 in 64..127) ||
                        o1 >= 224
                    return@runCatching !isPrivateOrReserved
                }
                if (host.contains(':')) {
                    val lower = host.lowercase()
                    if (lower == "::1" || lower == "::" || lower.startsWith("fe80:") || lower.startsWith("fc") || lower.startsWith("fd")) {
                        return@runCatching false
                    }
                }
                true
            }.getOrDefault(false)
        }

        fun isAllowedStreamUri(
            packageName: String,
            uri: Uri,
            mimeType: String?,
            isIndexedVideo: Boolean
        ): Boolean {
            if (!uri.scheme.equals("content", ignoreCase = true)) return false
            val authority = uri.authority.orEmpty()
            if (authority.isBlank()) return false
            if (authority.equals("$packageName.fileprovider", ignoreCase = true)) return false
            val raw = uri.toString().lowercase()
            if (raw.contains("private_vault") || raw.contains("vault_playback") || raw.contains(".vault_local_master_key")) {
                return false
            }
            if (isIndexedVideo) return true
            val cleanMime = mimeType.orEmpty().lowercase()
            return cleanMime.startsWith("video/") || cleanMime.startsWith("audio/")
        }

        fun resolveLocalWifiIpAddress(): String {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces().toList()
                val candidates = interfaces
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                candidates.firstOrNull()?.hostAddress ?: "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }
    }
}
