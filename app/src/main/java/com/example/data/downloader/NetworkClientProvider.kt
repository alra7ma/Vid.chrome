package com.example.data.downloader

import com.example.data.local.prefs.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit

data class ByteRangeDownloadResult(
    val success: Boolean,
    val file: File,
    val totalBytes: Long,
    val resumedFromBytes: Long,
    val errorMessage: String? = null
)

class NetworkClientProvider {

    fun buildClient(
        settings: UserSettings,
        extraReferer: String = "",
        cookieHeader: String = ""
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)

        parseProxySpec(settings.dlProxyUrl)?.let { proxy ->
            builder.proxy(proxy)
        }

        if (settings.dlUseDoh) {
            val bootstrap = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
            val doh = DnsOverHttps.Builder()
                .client(bootstrap)
                .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                .bootstrapDnsHosts(
                    InetAddress.getByName("1.1.1.1"),
                    InetAddress.getByName("1.0.0.1")
                )
                .includeIPv6(false)
                .build()
            builder.dns(doh)
        }

        val ua = settings.dlCustomUserAgent.ifBlank { DEFAULT_USER_AGENT }
        val ref = extraReferer.ifBlank { settings.dlCustomReferer }

        builder.addInterceptor(Interceptor { chain ->
            val reqBuilder = chain.request().newBuilder()
                .header("User-Agent", ua)
            if (ref.isNotBlank()) {
                reqBuilder.header("Referer", ref)
            }
            if (cookieHeader.isNotBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
            }
            chain.proceed(reqBuilder.build())
        })

        return builder.build()
    }

    suspend fun resolveRedirects(rawUrl: String, settings: UserSettings): String = withContext(Dispatchers.IO) {
        val cleaned = rawUrl.trim()
        if (!cleaned.startsWith("http", ignoreCase = true)) return@withContext cleaned
        val client = buildClient(settings)
        runCatching {
            val req = Request.Builder().url(cleaned).get().build()
            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    val snippet = resp.body?.string()?.take(16_384).orEmpty()
                    val metaRefresh = Regex(
                        """http-equiv\s*=\s*["']?refresh["']?[^>]*content\s*=\s*["'][^"']*url\s*=\s*([^"'\s>]+)""",
                        RegexOption.IGNORE_CASE
                    ).find(snippet)?.groupValues?.getOrNull(1)
                    if (!metaRefresh.isNullOrBlank() && metaRefresh.startsWith("http", ignoreCase = true)) {
                        return@use metaRefresh
                    }
                }
                finalUrl
            }
        }.getOrDefault(cleaned)
    }

    suspend fun downloadWithByteRangeResume(
        url: String,
        targetFile: File,
        settings: UserSettings,
        extraReferer: String = "",
        cookieHeader: String = "",
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> }
    ): ByteRangeDownloadResult = withContext(Dispatchers.IO) {
        val partFile = File(targetFile.parentFile ?: targetFile.absoluteFile.parentFile!!, "${targetFile.name}.part")
        var existingLen = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        val client = buildClient(settings, extraReferer = extraReferer, cookieHeader = cookieHeader)

        runCatching {
            val reqBuilder = Request.Builder().url(url)
            if (existingLen > 0L) {
                reqBuilder.header("Range", "bytes=$existingLen-")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val body = resp.body ?: return@withContext ByteRangeDownloadResult(
                    success = false,
                    file = targetFile,
                    totalBytes = 0L,
                    resumedFromBytes = existingLen,
                    errorMessage = "استجابة فارغة من الخادم (HTTP $code)"
                )

                val isPartial = code == 206
                if (!resp.isSuccessful && code != 416) {
                    return@withContext ByteRangeDownloadResult(
                        success = false,
                        file = targetFile,
                        totalBytes = 0L,
                        resumedFromBytes = existingLen,
                        errorMessage = "فشل الاتصال بالرابط (HTTP $code)"
                    )
                }

                // Parse expected total length for integrity verification
                val contentRange = resp.header("Content-Range")
                val expectedTotal = when {
                    contentRange != null && contentRange.contains('/') ->
                        contentRange.substringAfterLast('/').toLongOrNull() ?: -1L
                    isPartial && body.contentLength() > 0 ->
                        existingLen + body.contentLength()
                    body.contentLength() > 0 ->
                        body.contentLength()
                    else -> -1L
                }

                if (code == 416 && expectedTotal > 0L && existingLen >= expectedTotal) {
                    partFile.renameTo(targetFile)
                    return@withContext ByteRangeDownloadResult(true, targetFile, expectedTotal, existingLen)
                }

                if (!isPartial && existingLen > 0L) {
                    // Server ignored Range header -> restart cleanly from byte 0
                    existingLen = 0L
                }

                var downloaded = existingLen
                val buf = ByteArray(16 * 1024)
                val rawStream = body.byteStream()
                val throttled = if (settings.dlSpeedLimitKbps > 0) {
                    SpeedLimitedInputStream(rawStream, settings.dlSpeedLimitKbps * 1024L)
                } else {
                    rawStream
                }

                var lastReportMs = System.currentTimeMillis()
                var bytesSinceReport = 0L

                FileOutputStream(partFile, isPartial).use { fos ->
                    throttled.use { stream ->
                        while (true) {
                            if (isCancelled()) {
                                return@withContext ByteRangeDownloadResult(
                                    success = false,
                                    file = partFile,
                                    totalBytes = expectedTotal.coerceAtLeast(downloaded),
                                    resumedFromBytes = existingLen,
                                    errorMessage = "تم الإيقاف المؤقت / الإلغاء (يمكن الاستئناف)"
                                )
                            }
                            val read = stream.read(buf)
                            if (read == -1) break
                            fos.write(buf, 0, read)
                            downloaded += read
                            bytesSinceReport += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastReportMs
                            if (elapsed >= 350L) {
                                val bps = (bytesSinceReport * 1000L) / elapsed.coerceAtLeast(1L)
                                onProgress(downloaded, expectedTotal.coerceAtLeast(downloaded), bps)
                                lastReportMs = now
                                bytesSinceReport = 0L
                            }
                        }
                    }
                }

                // Size integrity verification
                if (expectedTotal > 0L && downloaded != expectedTotal) {
                    return@withContext ByteRangeDownloadResult(
                        success = false,
                        file = partFile,
                        totalBytes = expectedTotal,
                        resumedFromBytes = existingLen,
                        errorMessage = "عدم تطابق الحجم المتوقع ($downloaded / $expectedTotal بايت) — أعد الاستئناف"
                    )
                }

                if (targetFile.exists()) targetFile.delete()
                partFile.renameTo(targetFile)
                onProgress(downloaded, downloaded, 0L)
                ByteRangeDownloadResult(true, targetFile, downloaded, existingLen)
            }
        }.getOrElse { err ->
            ByteRangeDownloadResult(
                success = false,
                file = partFile,
                totalBytes = existingLen,
                resumedFromBytes = existingLen,
                errorMessage = err.localizedMessage ?: "انقطع الاتصال أثناء التحميل"
            )
        }
    }

    private class SpeedLimitedInputStream(
        input: InputStream,
        private val bytesPerSecond: Long
    ) : FilterInputStream(input) {
        private var windowStartMs = System.currentTimeMillis()
        private var bytesInWindow = 0L

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read <= 0 || bytesPerSecond <= 0L) return read
            bytesInWindow += read
            val elapsedMs = System.currentTimeMillis() - windowStartMs
            val expectedMs = (bytesInWindow * 1000L) / bytesPerSecond
            if (expectedMs > elapsedMs) {
                runCatching { Thread.sleep((expectedMs - elapsedMs).coerceAtMost(500L)) }
            }
            if (elapsedMs >= 1000L) {
                windowStartMs = System.currentTimeMillis()
                bytesInWindow = 0L
            }
            return read
        }
    }

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun parseProxySpec(rawProxy: String): Proxy? {
            val trimmed = rawProxy.trim()
            if (trimmed.isBlank()) return null
            return runCatching {
                val normalized = if ("://" in trimmed) trimmed else "http://$trimmed"
                val uri = URI(normalized)
                val host = uri.host ?: return null
                val port = if (uri.port > 0) uri.port else if (normalized.startsWith("socks", true)) 1080 else 8080
                val type = if (normalized.startsWith("socks", true)) Proxy.Type.SOCKS else Proxy.Type.HTTP
                Proxy(type, InetSocketAddress(host, port))
            }.getOrNull()
        }

        fun extractLinksFromText(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val regex = Regex("""https?://[^\s<>"'()\[\]{}]+""", RegexOption.IGNORE_CASE)
            return regex.findAll(text)
                .map { it.value.trimEnd('.', ',', ';', ')', ']', '،', '؛') }
                .filter { it.length > 10 }
                .distinct()
                .toList()
        }

        fun detectPlatformName(url: String): String {
            val host = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
            return when {
                host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
                host.contains("tiktok") -> "TikTok"
                host.contains("instagram") -> "Instagram"
                host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
                host.contains("twitter") || host.contains("x.com") -> "X (Twitter)"
                host.contains("vimeo") -> "Vimeo"
                host.contains("twitch") -> "Twitch"
                host.startsWith("rtsp") -> "RTSP Live"
                else -> host.removePrefix("www.").ifBlank { "Web" }
            }
        }
    }
}
