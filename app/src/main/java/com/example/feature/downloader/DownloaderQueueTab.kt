package com.example.feature.downloader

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
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.local.db.DownloadHistoryEntity

@Composable
internal fun QueueAndHistoryTab(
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
internal fun DuplicateDownloadDialog(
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
