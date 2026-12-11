package com.example.ui.screens.dlna

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.LtrContent
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DlnaCasterScreen(
    viewModel: DlnaCasterViewModel,
    initialVideoUri: String,
    initialVideoTitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showManualDialog by remember { mutableStateOf(false) }

    LaunchedEffect(initialVideoUri) {
        viewModel.setInitialVideo(initialVideoUri, initialVideoTitle)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("البث اللاسلكي للتلفاز (DLNA)") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::scanForDevices,
                        modifier = Modifier.testTag("dlna_scan_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "إعادة البحث عن الشاشات")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("dlna_caster_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("بث مباشر للشاشات الذكية عبر SSDP", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "يبث مقاطع الفيديو المحلية من الهاتف مباشرة إلى التلفاز الذكي عبر بروتوكول UPnP AVTransport دون الحاجة لإنترنت.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.isScanning || state.isCasting) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = viewModel::scanForDevices,
                                enabled = !state.isScanning,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("بحث عن تلفاز")
                            }
                            OutlinedButton(
                                onClick = { showManualDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("إضافة يدوية")
                            }
                        }
                    }
                }
            }

            if (state.videos.isNotEmpty()) {
                item {
                    SectionHeader(title = "الفيديو المختار للبث")
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.videos.take(15), key = { it.uriString }) { video ->
                            FilterChip(
                                selected = state.selectedVideoUri == video.uriString,
                                onClick = { viewModel.selectVideo(video) },
                                label = {
                                    Text(
                                        text = video.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "الشاشات المكتشفة (${state.devices.size})",
                    subtitle = if (state.selectedVideoTitle.isNotBlank()) "المحدد: ${state.selectedVideoTitle}" else null
                )
            }

            if (state.devices.isEmpty() && !state.isScanning) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(38.dp))
                            Text("لم يتم اكتشاف أي شاشة DLNA", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "تأكد من اتصال الهاتف والتلفاز بنفس شبكة Wi-Fi وتفعيل ميزة DLNA/Screen Cast على التلفاز.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.devices, key = { it.avTransportControlUrl }) { device ->
                    val selected = state.selectedDevice?.avTransportControlUrl == device.avTransportControlUrl
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectDevice(device) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.Tv, contentDescription = null)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.friendlyName, style = MaterialTheme.typography.titleSmall)
                                LtrContent {
                                    Text(
                                        text = "${device.manufacturer} • ${device.locationUrl}",
                                        style = MonoMetricStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            if (state.selectedDevice != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("التحكم بالبث على ${state.selectedDevice!!.friendlyName}", style = MaterialTheme.typography.titleSmall)
                            Button(
                                onClick = viewModel::castSelectedVideo,
                                enabled = !state.isCasting && state.selectedVideoUri.isNotBlank(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dlna_start_cast_button")
                            ) {
                                Icon(Icons.Rounded.Cast, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("بدء البث على التلفاز الآن")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(onClick = viewModel::remotePlay, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "تشغيل")
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("تشغيل")
                                }
                                FilledTonalButton(onClick = viewModel::remotePause, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.Pause, contentDescription = "إيقاف مؤقت")
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("إيقاف")
                                }
                                OutlinedButton(onClick = viewModel::remoteStop, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.Stop, contentDescription = "إنهاء")
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("إنهاء")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        var urlInput by remember { mutableStateOf("http://192.168.1.") }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("إضافة جهاز DLNA يدوياً") },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("رابط وصف XML للجهاز") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addManualDescriptorUrl(urlInput)
                    showManualDialog = false
                }) {
                    Text("إضافة")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}
