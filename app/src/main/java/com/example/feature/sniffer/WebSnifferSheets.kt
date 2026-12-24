package com.example.feature.sniffer

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.SniffedMediaCandidate
import com.example.data.remote.downloader.AdBlockFilter
import org.json.JSONArray
import java.io.ByteArrayInputStream

@Composable
internal fun SniffedCandidateCard(
    candidate: SniffedMediaCandidate,
    onDownloadDirect: () -> Unit,
    onRecordLive: () -> Unit,
    onOpenInDownloader: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    LtrContent {
                        Text(
                            text = candidate.mimeOrExt,
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = candidate.pageTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
            }
            LtrContent {
                Text(
                    text = candidate.url,
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onDownloadDirect,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تحميل مباشر")
                }
                if (candidate.mimeOrExt.contains("HLS", true) || candidate.url.contains(".m3u8", true)) {
                    FilledTonalButton(onClick = onRecordLive) {
                        Icon(Icons.Rounded.FiberManualRecord, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تسجيل بث")
                    }
                }
                OutlinedButton(onClick = onOpenInDownloader) {
                    Text("خيارات")
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SnifferWebView(
    initialUrl: String,
    customUserAgent: String,
    adBlockEnabled: Boolean,
    onWebViewCreated: (WebView) -> Unit,
    onProgressChanged: (url: String?, title: String?, isLoading: Boolean, progress: Int) -> Unit,
    onBlockedAd: () -> Unit,
    onBlockedPopup: () -> Unit,
    onMediaDetected: (reqUrl: String, mime: String, pageTitle: String, referer: String, cookies: String) -> Unit,
    onDomExtracted: (urls: List<String>, pageTitle: String, referer: String, cookies: String) -> Unit
) {
    val currentAdBlock by rememberUpdatedState(adBlockEnabled)

    val lastPageUrlRef = remember { java.util.concurrent.atomic.AtomicReference(initialUrl) }
    val lastPageTitleRef = remember { java.util.concurrent.atomic.AtomicReference("") }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = true
                    }
                    userAgentString = customUserAgent
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        val curUrl = view?.url
                        val curTitle = view?.title
                        if (!curUrl.isNullOrBlank()) lastPageUrlRef.set(curUrl)
                        if (!curTitle.isNullOrBlank()) lastPageTitleRef.set(curTitle)
                        onProgressChanged(curUrl, curTitle, newProgress < 100, newProgress)
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?
                    ): Boolean {
                        onBlockedPopup()
                        return false
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: android.webkit.SslErrorHandler?,
                        error: android.net.http.SslError?
                    ) {
                        handler?.cancel()
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (!url.isNullOrBlank()) lastPageUrlRef.set(url)
                        val curTitle = view?.title
                        if (!curTitle.isNullOrBlank()) lastPageTitleRef.set(curTitle)
                        onProgressChanged(url, curTitle, true, 10)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        val pageUrl = url.orEmpty()
                        val pageTitle = view?.title.orEmpty()
                        if (pageUrl.isNotBlank()) lastPageUrlRef.set(pageUrl)
                        if (pageTitle.isNotBlank()) lastPageTitleRef.set(pageTitle)
                        onProgressChanged(url, pageTitle, false, 100)
                        val cookies = runCatching { CookieManager.getInstance().getCookie(pageUrl).orEmpty() }.getOrDefault("")
                        view?.evaluateJavascript(AdBlockFilter.mediaDomSnifferJavascript) { result ->
                            val list = runCatching {
                                val parsed = org.json.JSONTokener(result).nextValue()
                                val jsonStr = (parsed as? String) ?: result
                                val arr = JSONArray(jsonStr)
                                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
                            }.getOrDefault(emptyList())
                            if (list.isNotEmpty()) {
                                onDomExtracted(list, pageTitle, pageUrl, cookies)
                            }
                        }
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString().orEmpty()
                        if (reqUrl.isBlank()) return super.shouldInterceptRequest(view, request)

                        if (currentAdBlock && AdBlockFilter.isAdOrTrackerUrl(reqUrl)) {
                            mainHandler.post { onBlockedAd() }
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }

                        val acceptHint = request?.requestHeaders?.get("Accept").orEmpty()
                        if (AdBlockFilter.detectMediaCandidateLabel(reqUrl, acceptHint) != null) {
                            val pageUrl = lastPageUrlRef.get().ifBlank { reqUrl }
                            val pageTitle = lastPageTitleRef.get()
                            val cookies = runCatching {
                                CookieManager.getInstance().getCookie(pageUrl).orEmpty()
                            }.getOrDefault("")
                            val referer = request?.requestHeaders?.get("Referer").orEmpty().ifBlank { pageUrl }
                            mainHandler.post {
                                onMediaDetected(reqUrl, acceptHint, pageTitle, referer, cookies)
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }
                }

                onWebViewCreated(this)
                loadUrl(initialUrl)
            }
        }
    )
}
