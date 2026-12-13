package com.example.ui.screens.sniffer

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.LtrContent
import com.example.data.downloader.AdBlockFilter
import com.example.data.downloader.NetworkClientProvider
import com.example.data.downloader.SniffedMediaCandidate
import com.example.ui.theme.MonoMetricStyle
import org.json.JSONArray
import java.io.ByteArrayInputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebSnifferScreen(
    viewModel: WebSnifferViewModel,
    initialUrl: String,
    onSendToDownloader: (String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var urlInput by remember { mutableStateOf(initialUrl.ifBlank { state.currentUrl }) }
    var showDetectedSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            viewModel.setInitialUrl(initialUrl)
            urlInput = initialUrl
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
        }
    }

    fun loadTypedUrl(raw: String) {
        val normalized = WebSnifferViewModel.normalizeUrlInput(raw)
        if (!normalized.startsWith("https://", ignoreCase = true) &&
            !normalized.startsWith("http://", ignoreCase = true)
        ) {
            return
        }
        urlInput = normalized
        webViewRef?.loadUrl(normalized)
    }

    fun triggerManualDomScan() {
        val wv = webViewRef ?: return
        val pageUrl = wv.url ?: state.currentUrl
        val pageTitle = wv.title ?: state.pageTitle
        val cookies = runCatching { CookieManager.getInstance().getCookie(pageUrl).orEmpty() }.getOrDefault("")
        wv.evaluateJavascript(AdBlockFilter.mediaDomSnifferJavascript) { resultJson ->
            val list = runCatching {
                val decoded = resultJson.trim().removeSurrounding("\"").replace("\\\"", "\"")
                val arr = JSONArray(decoded)
                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            }.getOrElse {
                runCatching {
                    val arr = JSONArray(resultJson)
                    (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
                }.getOrDefault(emptyList())
            }
            viewModel.onDomSniffResult(list, pageTitle, pageUrl, cookies)
            showDetectedSheet = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "متصفح اقتناص الوسائط",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LtrContent {
                            Text(
                                text = "حجب: ${state.blockedAdsCount} إعلان • ${state.blockedPopupsCount} منبثقة",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("sniffer_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.toggleAdBlock() },
                        modifier = Modifier.testTag("sniffer_adblock_toggle")
                    ) {
                        Icon(
                            imageVector = if (state.adBlockEnabled) Icons.Rounded.Shield else Icons.Rounded.Block,
                            contentDescription = "تبديل مانع الإعلانات",
                            tint = if (state.adBlockEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "إعادة تحميل")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { triggerManualDomScan() },
                modifier = Modifier.testTag("sniffer_detected_fab")
            ) {
                BadgedBox(
                    badge = {
                        if (state.candidates.isNotEmpty()) {
                            Badge { Text(state.candidates.size.toString()) }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = "عرض الوسائط المكتشفة"
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Address Bar & Quick Navigation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "السابق")
                }
                IconButton(onClick = { if (webViewRef?.canGoForward() == true) webViewRef?.goForward() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "التالي")
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    placeholder = { LtrContent { Text("https://...") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { loadTypedUrl(urlInput) }),
                    trailingIcon = {
                        IconButton(onClick = { loadTypedUrl(urlInput) }) {
                            Icon(Icons.Rounded.TravelExplore, contentDescription = "انتقال")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sniffer_url_input")
                )
            }

            // Quick Site Bookmarks
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val presets = listOf(
                    "Vimeo" to "https://vimeo.com/watch",
                    "YouTube" to "https://m.youtube.com",
                    "Dailymotion" to "https://www.dailymotion.com",
                    "DuckDuckGo" to "https://duckduckgo.com"
                )
                items(presets) { (name, target) ->
                    AssistChip(
                        onClick = { loadTypedUrl(target) },
                        label = { LtrContent { Text(name) } }
                    )
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(
                    progress = { (state.loadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Embedded Android WebView with Ad & Popup Blocker + Request Sniffer
            Box(modifier = Modifier.weight(1f)) {
                SnifferWebView(
                    initialUrl = state.currentUrl,
                    customUserAgent = settings.dlCustomUserAgent.ifBlank { NetworkClientProvider.DEFAULT_USER_AGENT },
                    adBlockEnabled = state.adBlockEnabled,
                    onWebViewCreated = { webViewRef = it },
                    onProgressChanged = { url, title, loading, prog ->
                        if (!url.isNullOrBlank()) urlInput = url
                        viewModel.updateNavigationProgress(url, title, loading, prog)
                    },
                    onBlockedAd = { viewModel.recordBlockedAd() },
                    onBlockedPopup = { viewModel.recordBlockedPopup() },
                    onMediaDetected = { reqUrl, mime, pTitle, ref, cookies ->
                        viewModel.onInterceptedUrl(reqUrl, mime, pTitle, ref, cookies)
                    },
                    onDomExtracted = { urls, pTitle, ref, cookies ->
                        viewModel.onDomSniffResult(urls, pTitle, ref, cookies)
                    }
                )
            }
        }
    }

    if (showDetectedSheet) {
        ModalBottomSheet(onDismissRequest = { showDetectedSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "الوسائط المكتشفة (${state.candidates.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row {
                        IconButton(onClick = { viewModel.clearCandidates() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "مسح القائمة")
                        }
                        IconButton(onClick = { showDetectedSheet = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "إغلاق")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (state.candidates.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Text(
                            text = "لم يُلتقط بث فيديو بعد — شغّل الفيديو داخل الصفحة ثم اضغط زر الاقتناص.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.height(340.dp)
                    ) {
                        items(state.candidates, key = { it.url }) { candidate ->
                            SniffedCandidateCard(
                                candidate = candidate,
                                onDownloadDirect = {
                                    viewModel.queueCandidateDownload(candidate, asLiveRecord = false)
                                },
                                onRecordLive = {
                                    viewModel.queueCandidateDownload(candidate, asLiveRecord = true)
                                },
                                onOpenInDownloader = {
                                    viewModel.saveCandidateToHistory(candidate)
                                    showDetectedSheet = false
                                    onSendToDownloader(candidate.url)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SniffedCandidateCard(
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
private fun SnifferWebView(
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
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString = customUserAgent
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(view?.url, view?.title, newProgress < 100, newProgress)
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

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        onProgressChanged(url, view?.title, true, 10)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        onProgressChanged(url, view?.title, false, 100)
                        val pageUrl = url.orEmpty()
                        val pageTitle = view?.title.orEmpty()
                        val cookies = runCatching { CookieManager.getInstance().getCookie(pageUrl).orEmpty() }.getOrDefault("")
                        view?.evaluateJavascript(AdBlockFilter.mediaDomSnifferJavascript) { result ->
                            val list = runCatching {
                                val decoded = result.trim().removeSurrounding("\"").replace("\\\"", "\"")
                                val arr = JSONArray(decoded)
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
                            onBlockedAd()
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }

                        val acceptHint = request?.requestHeaders?.get("Accept").orEmpty()
                        if (AdBlockFilter.detectMediaCandidateLabel(reqUrl, acceptHint) != null) {
                            val pageUrl = view?.url ?: reqUrl
                            val pageTitle = view?.title.orEmpty()
                            val cookies = runCatching {
                                CookieManager.getInstance().getCookie(pageUrl).orEmpty()
                            }.getOrDefault("")
                            val referer = request?.requestHeaders?.get("Referer").orEmpty().ifBlank { pageUrl }
                            onMediaDetected(reqUrl, acceptHint, pageTitle, referer, cookies)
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
