package com.example.feature.sniffer

import android.webkit.CookieManager
import android.webkit.WebView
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ui.LtrContent
import com.example.data.remote.downloader.AdBlockFilter
import com.example.data.remote.downloader.NetworkClientProvider
import java.util.concurrent.atomic.AtomicBoolean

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

    var urlInput by remember { mutableStateOf(initialUrl.ifBlank { state.currentUrl }) }
    var showDetectedSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isUrlFocused by remember { mutableStateOf(false) }
    val isWebViewAlive = remember { AtomicBoolean(true) }
    val isWebViewDestroyed = remember { AtomicBoolean(false) }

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
            isWebViewAlive.set(false)
            val wv = webViewRef
            webViewRef = null
            if (wv != null && isWebViewDestroyed.compareAndSet(false, true)) {
                safeDestroyWebView(wv)
            }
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
        if (!isWebViewAlive.get() || isWebViewDestroyed.get()) return
        val pageUrl = wv.url ?: state.currentUrl
        val pageTitle = wv.title ?: state.pageTitle
        val cookies = runCatching { CookieManager.getInstance().getCookie(pageUrl).orEmpty() }.getOrDefault("")
        wv.evaluateJavascript(AdBlockFilter.mediaDomSnifferJavascript) { resultJson ->
            if (!isWebViewAlive.get() || isWebViewDestroyed.get()) return@evaluateJavascript
            val list = parseDomSnifferResultJson(resultJson)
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
                        .onFocusChanged { isUrlFocused = it.isFocused }
                        .testTag("sniffer_url_input")
                )
            }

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

            Box(modifier = Modifier.weight(1f)) {
                SnifferWebView(
                    initialUrl = state.currentUrl,
                    customUserAgent = settings.dlCustomUserAgent.ifBlank { NetworkClientProvider.DEFAULT_USER_AGENT },
                    adBlockEnabled = state.adBlockEnabled,
                    onWebViewCreated = { webViewRef = it },
                    isWebViewAlive = isWebViewAlive,
                    isWebViewDestroyed = isWebViewDestroyed,
                    onWebViewTerminated = {
                        isWebViewAlive.set(false)
                    },
                    onProgressChanged = { url, title, loading, prog ->
                        if (!isWebViewAlive.get()) return@SnifferWebView
                        if (!url.isNullOrBlank() && !loading && !isUrlFocused) urlInput = url
                        viewModel.updateNavigationProgress(url, title, loading, prog)
                    },
                    onBlockedAd = { if (isWebViewAlive.get()) viewModel.recordBlockedAd() },
                    onBlockedPopup = { if (isWebViewAlive.get()) viewModel.recordBlockedPopup() },
                    onMediaDetected = { reqUrl, mime, pTitle, ref, cookies ->
                        if (isWebViewAlive.get()) {
                            viewModel.onInterceptedUrl(reqUrl, mime, pTitle, ref, cookies)
                        }
                    },
                    onDomExtracted = { urls, pTitle, ref, cookies ->
                        if (isWebViewAlive.get()) {
                            viewModel.onDomSniffResult(urls, pTitle, ref, cookies)
                        }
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
