package com.example.data.network

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.local.db.DownloadHistoryDao
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.repository.MediaRepository
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

data class WifiPortalState(
    val isRunning: Boolean = false,
    val serverUrl: String = "",
    val ipAddress: String = "",
    val port: Int = 8765,
    val uploadedCount: Int = 0,
    val lastClientEvent: String = ""
)

class LocalWifiHttpServer(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val projectDraftDao: ProjectDraftDao,
    private val downloadHistoryDao: DownloadHistoryDao,
    private val taskCenterManager: TaskCenterManager,
    private val onRemoteEnqueue: ((url: String, customTitle: String) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _state = MutableStateFlow(WifiPortalState())
    val state: StateFlow<WifiPortalState> = _state.asStateFlow()

    fun start(preferredPort: Int = 8765): WifiPortalState {
        if (_state.value.isRunning && serverSocket != null) return _state.value

        val socket = runCatching { ServerSocket(preferredPort) }.getOrElse {
            ServerSocket(0)
        }
        serverSocket = socket
        val actualPort = socket.localPort
        val ip = resolveLocalWifiIpAddress()
        val url = "http://$ip:$actualPort"

        _state.value = WifiPortalState(
            isRunning = true,
            serverUrl = url,
            ipAddress = ip,
            port = actualPort,
            lastClientEvent = "الخادم جاهز للاتصال على الشبكة المحلية"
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
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = WifiPortalState(isRunning = false)
    }

    fun buildVideoStreamUrl(videoUriString: String): String {
        val current = _state.value
        val base = if (current.isRunning) current.serverUrl else start().serverUrl
        val encoded = URLEncoder.encode(videoUriString, "UTF-8")
        return "$base/stream?uri=$encoded"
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

            runCatching {
                val conn = (URL(cleanedUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                conn.connect()
                val totalLen = conn.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L

                conn.inputStream.use { input ->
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

                val savedUri = saveFileToDownloadsOrMovies(temp, safeName, conn.contentType ?: "video/mp4")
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
        }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            val input = BufferedInputStream(client.getInputStream())
            val out = client.getOutputStream()

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore('?')
            val query = fullTarget.substringAfter('?', "")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            when {
                method == "GET" && path == "/" -> {
                    sendHtml(out, buildPortalHtml())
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
                                put("streamUrl", "/stream?uri=${URLEncoder.encode(v.uriString, "UTF-8")}")
                            }
                        )
                    }
                    sendJson(out, arr.toString())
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
                    sendJson(out, arr.toString())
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
                    sendJson(out, arr.toString())
                }
                method == "GET" && path == "/stream" -> {
                    val params = parseQueryParams(query)
                    val encodedUri = params["uri"].orEmpty()
                    val isDownload = params["download"] == "1"
                    val uriStr = URLDecoder.decode(encodedUri, "UTF-8")
                    streamVideoUri(uriStr, isDownload, headers["range"], out)
                }
                method == "POST" && path == "/api/remote-download" -> {
                    val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, MAX_CONTROL_BODY_BYTES)
                    val bodyBytes = readFixedBytes(input, len)
                    val bodyStr = bodyBytes.toString(Charsets.UTF_8)
                    val (urlVal, titleVal) = runCatching {
                        val json = JSONObject(bodyStr)
                        json.optString("url") to json.optString("title")
                    }.getOrElse {
                        val q = parseQueryParams(bodyStr)
                        URLDecoder.decode(q["url"].orEmpty(), "UTF-8") to
                            URLDecoder.decode(q["title"].orEmpty(), "UTF-8")
                    }
                    val trimmedUrl = urlVal.trim()
                    if (isAllowedRemoteDownloadUrl(trimmedUrl)) {
                        enqueueRemoteDownload(trimmedUrl, titleVal)
                        _state.value = _state.value.copy(
                            lastClientEvent = "تم استلام رابط تنزيل عن بُعد: $trimmedUrl"
                        )
                        sendJson(
                            out,
                            JSONObject().apply {
                                put("ok", true)
                                put("message", "تمت الإضافة إلى طابور التنزيل")
                            }.toString()
                        )
                    } else {
                        sendJson(
                            out,
                            JSONObject().apply {
                                put("ok", false)
                                put("message", "الرابط غير صالح (يُسمح بروابط http/https فقط)")
                            }.toString(),
                            400
                        )
                    }
                }
                method == "POST" && path == "/upload" -> {
                    val len = headers["content-length"]?.toLongOrNull() ?: 0L
                    val params = parseQueryParams(query)
                    val fileName = headers["x-filename"]
                        ?: params["filename"]?.let { URLDecoder.decode(it, "UTF-8") }
                        ?: "wifi_upload_${System.currentTimeMillis()}.mp4"
                    handleRawUpload(input, len, fileName, out)
                }
                else -> {
                    sendText(out, 404, "Not Found")
                }
            }
        }
    }

    private suspend fun handleRawUpload(
        input: InputStream,
        contentLength: Long,
        fileName: String,
        out: OutputStream
    ) {
        if (contentLength <= 0L) {
            sendJson(out, """{"ok":false,"error":"Empty upload"}""", 400)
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
                _state.value = _state.value.copy(
                    uploadedCount = _state.value.uploadedCount + 1,
                    lastClientEvent = "تم رفع ملف جديد: $safeFileName"
                )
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

    private suspend fun streamVideoUri(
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
        }.getOrDefault(false)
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

    private fun saveFileToDownloadsOrMovies(file: File, fileName: String, mime: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, if (mime.startsWith("video/")) mime else "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "Vidyohatek"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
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

    private fun readLineAscii(input: InputStream): String? {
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

    private fun readFixedBytes(input: InputStream, length: Int): ByteArray {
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

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to pair.substring(eq + 1)
        }.toMap()
    }

    private fun sendHtml(out: OutputStream, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun sendJson(out: OutputStream, json: String, status: Int = 200) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val statusText = if (status == 200) "OK" else "Error"
        val header = "HTTP/1.1 $status $statusText\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun sendText(out: OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status Status\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun buildPortalHtml(): String = """
<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>بوابة فيديوهاتك اللاسلكية</title>
<style>
  body{font-family:system-ui,-apple-system,sans-serif;background:#0B0F17;color:#F1F5F9;margin:0;padding:20px}
  .wrap{max-width:960px;margin:auto}
  .card{background:#121826;border:1px solid #2D3952;border-radius:16px;padding:18px;margin-bottom:16px}
  h1,h2{margin-top:0;color:#F5A623}
  input,button{padding:10px 14px;border-radius:10px;border:1px solid #2D3952;font-size:14px}
  input{background:#1A2233;color:#fff;width:100%;box-sizing:border-box;margin-bottom:8px}
  button{background:#F5A623;color:#1B1200;font-weight:bold;cursor:pointer;border:none}
  .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(240px,1fr));gap:12px}
  .item{background:#1A2233;padding:12px;border-radius:12px}
  a{color:#22D3EE;text-decoration:none;font-weight:bold}
</style>
</head>
<body>
<div class="wrap">
  <h1>بوابة فيديوهاتك — المشاركة والتحكم اللاسلكي</h1>
  <div class="card">
    <h2>إرسال رابط إلى طابور التنزيل على الهاتف (Remote Queue)</h2>
    <input id="dlUrl" type="url" dir="ltr" placeholder="https://example.com/video.mp4">
    <input id="dlTitle" type="text" placeholder="اسم اختياري للملف">
    <button onclick="sendRemoteDownload()">إرسال لطابور الهاتف</button>
    <p id="dlStatus"></p>
  </div>
  <div class="card">
    <h2>رفع فيديو من الكمبيوتر إلى الهاتف</h2>
    <input id="upFile" type="file" accept="video/*">
    <button onclick="uploadVideo()">رفع للهاتف الآن</button>
    <p id="upStatus"></p>
  </div>
  <div class="card">
    <h2>فيديوهات الهاتف المتاحة للتنزيل والمشاهدة</h2>
    <div id="videos" class="grid">جاري التحميل...</div>
  </div>
  <div class="card">
    <h2>مسودات المشاريع</h2>
    <div id="projects" class="grid"></div>
  </div>
</div>
<script>
function esc(s){
  return String(s==null?'':s).replace(/[&<>"']/g,function(c){
    return ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[c];
  });
}
async function loadData(){
  const vRes=await fetch('/api/videos'); const videos=await vRes.json();
  document.getElementById('videos').innerHTML=videos.map(function(v){
    return '<div class="item"><div><b>'+esc(v.title)+'</b></div><div dir="ltr">'+(Number(v.sizeBytes||0)/1048576).toFixed(1)+' MB • '+esc(v.format)+'</div><div style="margin-top:8px"><a href="'+esc(v.streamUrl)+'&download=1">تنزيل</a> • <a href="'+esc(v.streamUrl)+'" target="_blank" rel="noopener">تشغيل</a></div></div>';
  }).join('') || 'لا توجد فيديوهات مفهرسة';
  const pRes=await fetch('/api/projects'); const projects=await pRes.json();
  document.getElementById('projects').innerHTML=projects.map(function(p){
    return '<div class="item"><b>'+esc(p.title)+'</b><div dir="ltr">'+esc(p.aspectRatio)+' • '+esc(p.status)+'</div></div>';
  }).join('') || 'لا توجد مسودات';
}
async function sendRemoteDownload(){
  const url=document.getElementById('dlUrl').value.trim();
  const title=document.getElementById('dlTitle').value.trim();
  if(!url) return;
  const r=await fetch('/api/remote-download',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({url,title})});
  const j=await r.json();
  document.getElementById('dlStatus').textContent=j.message||'تم الإرسال';
  document.getElementById('dlUrl').value='';
}
async function uploadVideo(){
  const f=document.getElementById('upFile').files[0];
  if(!f) return;
  document.getElementById('upStatus').textContent='جاري الرفع...';
  const r=await fetch('/upload?filename='+encodeURIComponent(f.name),{method:'POST',headers:{'X-Filename':f.name},body:f});
  const j=await r.json();
  document.getElementById('upStatus').textContent=j.ok?'تم الرفع والحفظ بنجاح!':'فشل الرفع';
  loadData();
}
loadData();
</script>
</body>
</html>
    """.trimIndent()

    companion object {
        private const val MAX_CONTROL_BODY_BYTES = 65_536

        fun sanitizeTransferFileName(raw: String): String {
            val leaf = File(raw).name.trim()
            val cleaned = leaf.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
                .trim('.')
            return cleaned.ifBlank { "wifi_transfer_${System.currentTimeMillis()}.mp4" }.take(96)
        }

        fun resolveConfinedTransferFile(baseDir: File, fileName: String): File {
            val safeLeaf = sanitizeTransferFileName(fileName)
            val candidate = File(baseDir, safeLeaf).canonicalFile
            require(com.example.core.util.MediaCodecCompatUtils.isCanonicalChildOf(candidate, baseDir)) {
                "مسار ملف غير مسموح"
            }
            return candidate
        }

        fun isAllowedRemoteDownloadUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank()) return false
            return runCatching {
                val parsed = URL(trimmed)
                val protocol = parsed.protocol.lowercase()
                (protocol == "http" || protocol == "https") && !parsed.host.isNullOrBlank()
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
