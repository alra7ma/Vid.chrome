package com.example.data.remote.network

import android.content.Context
import android.net.Uri
import com.example.core.util.rethrowIfCancellation
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.TaskCategory
import com.example.data.model.WifiPortalState
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class LocalWifiHttpServer(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val projectDraftDao: ProjectDraftDao,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val taskCenterManager: TaskCenterManager,
    private val onRemoteEnqueue: ((url: String, customTitle: String) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transferHandler = LocalWifiTransferHandler(context, mediaRepository, taskCenterManager)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var sessionToken: String = ""

    private val _state = MutableStateFlow(WifiPortalState())
    val state: StateFlow<WifiPortalState> = _state.asStateFlow()

    fun start(preferredPort: Int = 8765): WifiPortalState {
        if (_state.value.isRunning && serverSocket != null && sessionToken.isNotBlank()) return _state.value

        val tokenBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val newToken = tokenBytes.joinToString("") { "%02x".format(it) }
        sessionToken = newToken

        val socket = runCatching { ServerSocket(preferredPort) }.getOrElse {
            ServerSocket(0)
        }
        serverSocket = socket
        val actualPort = socket.localPort
        val ip = resolveLocalWifiIpAddress()
        val url = "http://$ip:$actualPort/?token=$newToken"

        _state.value = WifiPortalState(
            isRunning = true,
            serverUrl = url,
            ipAddress = ip,
            port = actualPort,
            lastClientEvent = "الخادم جاهز للاتصال المصادق على الشبكة المحلية"
        )

        acceptJob = scope.launch {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        return _state.value
    }

    fun stop() {
        acceptJob?.cancel()
        scope.coroutineContext.cancelChildren()
        runCatching { serverSocket?.close() }
        serverSocket = null
        sessionToken = ""
        _state.value = WifiPortalState(isRunning = false)
    }

    fun buildVideoStreamUrl(videoUriString: String): String {
        val current = _state.value
        val activeState = if (current.isRunning && sessionToken.isNotBlank()) current else start()
        val base = "http://${activeState.ipAddress}:${activeState.port}"
        val encoded = URLEncoder.encode(videoUriString, "UTF-8")
        return "$base/stream?uri=$encoded&token=$sessionToken"
    }

    fun enqueueRemoteDownload(url: String, customTitle: String = "") {
        val cleanedUrl = url.trim()
        if (!isAllowedRemoteDownloadUrl(cleanedUrl)) return
        onRemoteEnqueue?.let { delegate ->
            delegate(cleanedUrl, customTitle)
            return
        }
        scope.launch {
            val rawGuess = customTitle.ifBlank {
                Uri.parse(cleanedUrl).lastPathSegment?.takeIf { it.isNotBlank() }
                    ?: "remote_video_${System.currentTimeMillis()}.mp4"
            }
            val guessedTitle = sanitizeTransferFileName(rawGuess)
            val rowId = downloadHistoryDao.insert(
                DownloadHistoryEntity(
                    title = guessedTitle,
                    sourceUrl = cleanedUrl,
                    status = "DOWNLOADING"
                )
            )
            val taskId = "dl_$rowId"
            taskCenterManager.startTask(
                id = taskId,
                title = "تنزيل عن بُعد: $guessedTitle",
                detail = cleanedUrl,
                category = TaskCategory.REMOTE_DOWNLOAD,
                indeterminate = false
            )

            val downloadDir = File(context.cacheDir, "remote_downloads").apply { mkdirs() }
            val safeName = if (guessedTitle.contains('.')) guessedTitle else "$guessedTitle.mp4"
            val temp = resolveConfinedTransferFile(downloadDir, "dl_${rowId}_$safeName")

            var conn: HttpURLConnection? = null
            runCatching {
                val parsed = URL(cleanedUrl)
                val resolvedAddrs = InetAddress.getAllByName(parsed.host)
                require(resolvedAddrs.none { LocalWifiTransferHandler.isDisallowedIpAddress(it) }) {
                    "عنوان الشبكة الداخلية غير مسموح به"
                }

                val activeConn = (parsed.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                }
                conn = activeConn
                activeConn.connect()
                val code = activeConn.responseCode
                require(code in 200..299) { "استجابة الخادم غير صالحة: HTTP $code" }

                val totalLen = activeConn.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L

                activeConn.inputStream.use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        var read = input.read(buf)
                        while (read != -1) {
                            out.write(buf, 0, read)
                            downloaded += read
                            if (totalLen > 0L) {
                                taskCenterManager.updateTask(
                                    taskId,
                                    downloaded.toFloat() / totalLen.toFloat(),
                                    "${downloaded / 1024} KB / ${totalLen / 1024} KB"
                                )
                            }
                            read = input.read(buf)
                        }
                    }
                }

                val savedUri = transferHandler.saveFileToDownloadsOrMovies(temp, safeName, activeConn.contentType ?: "video/mp4")
                temp.delete()
                downloadHistoryDao.updateDownloadResult(
                    id = rowId,
                    status = if (savedUri != null) "COMPLETED" else "FAILED",
                    localUri = savedUri.orEmpty(),
                    sizeBytes = downloaded
                )
                taskCenterManager.finishTask(
                    id = taskId,
                    taskType = "REMOTE_DOWNLOAD",
                    title = "اكتمال التنزيل: $safeName",
                    detail = "تم تنزيل ${downloaded / 1024} كيلوبايت وحفظها في الجهاز.",
                    success = savedUri != null
                )
                if (savedUri != null) mediaRepository.refreshVideos()
            }.onFailure { err ->
                err.rethrowIfCancellation()
                runCatching { temp.delete() }
                downloadHistoryDao.updateDownloadResult(rowId, "FAILED", "", 0L)
                taskCenterManager.finishTask(
                    id = taskId,
                    taskType = "REMOTE_DOWNLOAD",
                    title = "فشل التنزيل: $guessedTitle",
                    detail = err.localizedMessage ?: "تعذر الاتصال بالرابط",
                    success = false
                )
            }
            runCatching { conn?.disconnect() }
        }
    }

    private fun isAuthorizedRequest(headers: Map<String, String>, query: String): Boolean {
        val expected = sessionToken
        if (expected.isBlank()) return false
        val headerToken = headers["x-vidyohatek-token"].orEmpty().trim()
        val queryToken = transferHandler.parseQueryParams(query)["token"].orEmpty().trim()
        val provided = headerToken.ifBlank { queryToken }
        if (provided.isBlank()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            provided.toByteArray(Charsets.UTF_8)
        )
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()

            val requestLine = transferHandler.readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore('?')
            val query = fullTarget.substringAfter('?', "")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = transferHandler.readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            if (!isAuthorizedRequest(headers, query)) {
                transferHandler.sendText(out, 401, "Unauthorized: Missing or invalid portal session token")
                return
            }

            when {
                method == "GET" && path == "/" -> {
                    transferHandler.sendHtml(out, LocalWifiHttpPages.buildPortalHtml(sessionToken))
                }
                method == "GET" && path == "/api/videos" -> {
                    val videos = mediaRepository.indexedVideos.first()
                    val arr = JSONArray()
                    videos.forEach { v ->
                        arr.put(
                            JSONObject().apply {
                                put("id", v.id)
                                put("title", v.title)
                                put("uri", v.uriString)
                                put("sizeBytes", v.sizeBytes)
                                put("durationMs", v.durationMs)
                                put("format", v.formatLabel)
                                put("streamUrl", "/stream?uri=${URLEncoder.encode(v.uriString, "UTF-8")}&token=$sessionToken")
                            }
                        )
                    }
                    transferHandler.sendJson(out, arr.toString())
                }
                method == "GET" && path == "/api/projects" -> {
                    val projects = projectDraftDao.observeAll().first()
                    val arr = JSONArray()
                    projects.forEach { p ->
                        arr.put(
                            JSONObject().apply {
                                put("id", p.id)
                                put("title", p.title)
                                put("aspectRatio", p.aspectRatio)
                                put("status", p.status)
                            }
                        )
                    }
                    transferHandler.sendJson(out, arr.toString())
                }
                method == "GET" && path == "/api/downloads" -> {
                    val downloads = downloadHistoryDao.observeAll().first()
                    val arr = JSONArray()
                    downloads.take(25).forEach { d ->
                        arr.put(
                            JSONObject().apply {
                                put("id", d.id)
                                put("title", d.title)
                                put("url", d.sourceUrl)
                                put("status", d.status)
                                put("sizeBytes", d.fileSizeBytes)
                            }
                        )
                    }
                    transferHandler.sendJson(out, arr.toString())
                }
                method == "GET" && path == "/stream" -> {
                    val params = transferHandler.parseQueryParams(query)
                    val encodedUri = params["uri"].orEmpty()
                    val isDownload = params["download"] == "1"
                    val uriStr = URLDecoder.decode(encodedUri, "UTF-8")
                    transferHandler.streamVideoUri(uriStr, isDownload, headers["range"], out)
                }
                method == "POST" && path == "/api/remote-download" -> {
                    val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, MAX_CONTROL_BODY_BYTES)
                    val bodyBytes = transferHandler.readFixedBytes(input, len)
                    val bodyStr = bodyBytes.toString(Charsets.UTF_8)
                    val (urlVal, titleVal) = runCatching {
                        val json = JSONObject(bodyStr)
                        json.optString("url") to json.optString("title")
                    }.getOrElse {
                        val q = transferHandler.parseQueryParams(bodyStr)
                        URLDecoder.decode(q["url"].orEmpty(), "UTF-8") to
                            URLDecoder.decode(q["title"].orEmpty(), "UTF-8")
                    }
                    val trimmedUrl = urlVal.trim()
                    if (isAllowedRemoteDownloadUrl(trimmedUrl)) {
                        enqueueRemoteDownload(trimmedUrl, titleVal)
                        _state.value = _state.value.copy(
                            lastClientEvent = "تم استلام رابط تنزيل عن بُعد: $trimmedUrl"
                        )
                        transferHandler.sendJson(
                            out,
                            JSONObject().apply {
                                put("ok", true)
                                put("message", "تمت الإضافة إلى طابور التنزيل")
                            }.toString()
                        )
                    } else {
                        transferHandler.sendJson(
                            out,
                            JSONObject().apply {
                                put("ok", false)
                                put("message", "الرابط غير صالح أو عنوان شبكة داخلية محظور")
                            }.toString(),
                            400
                        )
                    }
                }
                method == "POST" && path == "/upload" -> {
                    val len = headers["content-length"]?.toLongOrNull() ?: 0L
                    val params = transferHandler.parseQueryParams(query)
                    val fileName = headers["x-filename"]
                        ?: params["filename"]?.let { URLDecoder.decode(it, "UTF-8") }
                        ?: "wifi_upload_${System.currentTimeMillis()}.mp4"
                    transferHandler.handleRawUpload(input, len, fileName, out) { savedName ->
                        _state.value = _state.value.copy(
                            uploadedCount = _state.value.uploadedCount + 1,
                            lastClientEvent = "تم رفع ملف جديد: $savedName"
                        )
                    }
                }
                else -> transferHandler.sendText(out, 404, "Not Found")
            }
        }
    }

    companion object {
        private const val MAX_CONTROL_BODY_BYTES = 65_536

        fun sanitizeTransferFileName(raw: String): String = LocalWifiTransferHandler.sanitizeTransferFileName(raw)

        fun resolveConfinedTransferFile(baseDir: File, fileName: String): File =
            LocalWifiTransferHandler.resolveConfinedTransferFile(baseDir, fileName)

        fun isAllowedRemoteDownloadUrl(rawUrl: String): Boolean =
            LocalWifiTransferHandler.isAllowedRemoteDownloadUrl(rawUrl)

        fun isAllowedStreamUri(
            packageName: String,
            uri: Uri,
            mimeType: String?,
            isIndexedVideo: Boolean
        ): Boolean = LocalWifiTransferHandler.isAllowedStreamUri(packageName, uri, mimeType, isIndexedVideo)

        fun resolveLocalWifiIpAddress(): String = LocalWifiTransferHandler.resolveLocalWifiIpAddress()
    }
}
