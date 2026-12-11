package com.example.ui.screens.downloader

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.local.db.DownloadHistoryEntity
import com.example.data.local.db.PlaylistWatchEntity
import com.example.data.local.prefs.UserSettings
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoMetricStyle

@Composable
fun QueueAndHistoryTab(
    downloads: List<DownloadHistoryEntity>,
    onResume: (DownloadHistoryEntity) -> Unit,
    onCancel: (DownloadHistoryEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onPlayLocal: (String, String) -> Unit
) {
    if (downloads.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("طابور وسجل التنزيلات فارغ", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "الصق رابطاً أو استخدم متصفح الاقتناص لبدء التحميل في الخلفية.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloader_queue_list")
    ) {
        items(downloads, key = { it.id }) { item ->
            DownloadQueueCard(
                item = item,
                onResume = { onResume(item) },
                onCancel = { onCancel(item) },
                onDelete = { onDelete(item.id) },
                onPlay = {
                    if (item.localUri.isNotBlank()) onPlayLocal(item.localUri, item.title)
                }
            )
        }
    }
}

@Composable
private fun DownloadQueueCard(
    item: DownloadHistoryEntity,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit
) {
    val isActive = item.status == "DOWNLOADING" || item.status == "QUEUED"
    val isCompleted = item.status == "COMPLETED"
    val isFailedOrCancelled = item.status == "FAILED" || item.status == "CANCELLED" || item.status == "PAUSED"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isCompleted && item.localUri.isNotBlank(), onClick = onPlay),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = when {
                            isCompleted -> Icons.Rounded.DownloadDone
                            isFailedOrCancelled -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.Speed
                        },
                        contentDescription = item.status,
                        tint = when {
                            isCompleted -> MaterialTheme.colorScheme.primary
                            isFailedOrCancelled -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.secondary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    LtrContent {
                        Text(
                            text = item.formatLabel,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (isActive) {
                LinearProgressIndicator(
                    progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LtrContent {
                        Text(
                            text = "${item.progressPercent}% • ${item.speedLabel.ifBlank { item.status }}",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (item.etaLabel.isNotBlank()) {
                        LtrContent {
                            Text(
                                text = "ETA ${item.etaLabel}",
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (isCompleted) {
                LtrContent {
                    Text(
                        text = "${FormatUtils.formatBytes(item.fileSizeBytes)} • ${item.platform.ifBlank { "محفوظ" }}",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else if (item.errorMessage.isNotBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isCompleted && item.localUri.isNotBlank()) {
                    Button(onClick = onPlay) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("تشغيل")
                    }
                }
                if (isActive) {
                    OutlinedButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إيقاف / إلغاء")
                    }
                }
                if (isFailedOrCancelled) {
                    FilledTonalButton(onClick = onResume) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("استئناف Byte-Range")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف من السجل")
                }
            }
        }
    }
}

@Composable
fun PlaylistWatcherTab(
    watches: List<PlaylistWatchEntity>,
    isBusy: Boolean,
    onAddWatch: (String) -> Unit,
    onToggleAuto: (Long, Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onDeleteWatch: (Long) -> Unit
) {
    var watchUrl by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("playlist_watcher_list")
    ) {
        item {
            SectionHeader(
                title = "متابعة القوائم والقنوات تلقائياً",
                subtitle = "فحص دوري في الخلفية على Wi-Fi لتنزيل الحلقات الجديدة فور صدورها",
                actionLabel = "فحص الآن",
                onActionClick = onCheckNow
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = watchUrl,
                        onValueChange = { watchUrl = it },
                        label = { Text("رابط قائمة التشغيل أو القناة") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playlist_watch_url_input")
                    )
                    Button(
                        onClick = {
                            onAddWatch(watchUrl)
                            watchUrl = ""
                        },
                        enabled = watchUrl.isNotBlank() && !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_playlist_watch_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إضافة للمتابعة التلقائية على Wi-Fi")
                    }
                }
            }
        }

        items(watches, key = { it.id }) { watch ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.PlaylistPlay, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = watch.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDeleteWatch(watch.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "إزالة المتابعة")
                        }
                    }
                    LtrContent {
                        Text(
                            text = watch.playlistUrl,
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = watch.lastStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("تنزيل تلقائي للجديد (Wi-Fi)", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = watch.autoDownloadNew,
                            onCheckedChange = { onToggleAuto(watch.id, it) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DownloaderNetworkSettingsTab(
    settings: UserSettings,
    onSave: (
        wifiOnly: Boolean?,
        maxConcurrent: Int?,
        speedLimitKbps: Int?,
        useDoh: Boolean?,
        proxyUrl: String?,
        userAgent: String?,
        referer: String?,
        editorReady: Boolean?,
        namingTemplate: String?,
        organizeFolders: Boolean?,
        scheduleDelayMin: Int?
    ) -> Unit,
    onSavedFeedback: () -> Unit
) {
    var proxyInput by remember(settings.dlProxyUrl) { mutableStateOf(settings.dlProxyUrl) }
    var uaInput by remember(settings.dlCustomUserAgent) { mutableStateOf(settings.dlCustomUserAgent) }
    var refInput by remember(settings.dlCustomReferer) { mutableStateOf(settings.dlCustomReferer) }
    var templateInput by remember(settings.dlNamingTemplate) { mutableStateOf(settings.dlNamingTemplate) }
    var speedLimitInput by remember(settings.dlSpeedLimitKbps) {
        mutableStateOf(if (settings.dlSpeedLimitKbps == 0) "" else settings.dlSpeedLimitKbps.toString())
    }
    var delayMinInput by remember(settings.dlScheduleDelayMinutes) {
        mutableStateOf(if (settings.dlScheduleDelayMinutes == 0) "" else settings.dlScheduleDelayMinutes.toString())
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("downloader_network_settings")
    ) {
        item {
            SectionHeader(
                title = "تحكم الشبكة والجدولة والتسمية",
                subtitle = "إعدادات التوازي والسرعة وDoH والبروكسي وتنظيم المجلدات"
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("التحميل على Wi-Fi فقط", style = MaterialTheme.typography.titleSmall)
                                Text("منع استهلاك بيانات الهاتف في الخلفية", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Switch(
                            checked = settings.dlWifiOnly,
                            onCheckedChange = { onSave(it, null, null, null, null, null, null, null, null, null, null) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفضيل صيغة المونتاج السريع (H.264 + AAC)", style = MaterialTheme.typography.titleSmall)
                            Text("تفادي بطء VP9/AV1 داخل المحرر", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = settings.dlEditorReadyMode,
                            onCheckedChange = { onSave(null, null, null, null, null, null, null, it, null, null, null) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("تفعيل DNS-over-HTTPS (Cloudflare DoH)", style = MaterialTheme.typography.titleSmall)
                                Text("استعلام أسماء النطاقات عبر اتصال مشفر", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Switch(
                            checked = settings.dlUseDoh,
                            onCheckedChange = { onSave(null, null, null, it, null, null, null, null, null, null, null) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تنظيم التنزيلات في مجلد لكل منصة", style = MaterialTheme.typography.titleSmall)
                            Text("Movies/Vidyohatek/<المنصة>", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = settings.dlOrganizeBySourceFolder,
                            onCheckedChange = { onSave(null, null, null, null, null, null, null, null, null, it, null) }
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "التحميل المتزامن (1 - 4): ${settings.dlMaxConcurrent}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = settings.dlMaxConcurrent.toFloat(),
                        onValueChange = {
                            onSave(null, it.toInt().coerceIn(1, 4), null, null, null, null, null, null, null, null, null)
                        },
                        valueRange = 1f..4f,
                        steps = 2
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = speedLimitInput,
                            onValueChange = { speedLimitInput = it.filter(Char::isDigit) },
                            label = { LtrContent { Text("الحد (KB/s) — 0 بلا حد") } },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = delayMinInput,
                            onValueChange = { delayMinInput = it.filter(Char::isDigit) },
                            label = { Text("تأجيل الجدولة (دقائق)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = proxyInput,
                        onValueChange = { proxyInput = it },
                        label = { LtrContent { Text("Proxy (http://host:port أو socks5://host:port)") } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = uaInput,
                        onValueChange = { uaInput = it },
                        label = { LtrContent { Text("Custom User-Agent (اختياري)") } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = refInput,
                        onValueChange = { refInput = it },
                        label = { LtrContent { Text("Custom Referer (اختياري)") } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = templateInput,
                        onValueChange = { templateInput = it },
                        label = { Text("قالب التسمية التلقائية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("{title}_{quality}", "{index}-{title}", "{uploader}_{title}").forEach { preset ->
                            FilterChip(
                                selected = templateInput == preset,
                                onClick = { templateInput = preset },
                                label = { LtrContent { Text(preset) } }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onSave(
                                null,
                                null,
                                speedLimitInput.toIntOrNull() ?: 0,
                                null,
                                proxyInput,
                                uaInput,
                                refInput,
                                null,
                                templateInput,
                                null,
                                delayMinInput.toIntOrNull() ?: 0
                            )
                            onSavedFeedback()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_downloader_network_settings")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حفظ إعدادات الشبكة والتسمية")
                    }
                }
            }
        }
    }
}

@Composable
fun DuplicateDownloadDialog(
    existing: DownloadHistoryEntity,
    onDismiss: () -> Unit,
    onConfirmRedownload: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("هذا التنزيل موجود مسبقاً") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("يوجد سجل مطابق لهذا الرابط بنفس الوضع لمنع التكرار:")
                Text(existing.title, fontWeight = FontWeight.Bold)
                Text("الحالة: ${existing.status}", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = onConfirmRedownload) {
                Text("إعادة التنزيل على أي حال")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("تخطي")
            }
        }
    )
}
