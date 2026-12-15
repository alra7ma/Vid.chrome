package com.example.feature.videodoctor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.BadgeSuccessGreen
import com.example.core.theme.InspectorCriticalBg
import com.example.core.theme.InspectorWarningBg
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.ui.SectionHeader
import com.example.core.util.FormatUtils
import com.example.data.model.TargetSocialPlatform
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.videoDoctorInspectTab(
    state: VideoDoctorUiState,
    onRepairContainer: () -> Unit,
    onStripMetadata: () -> Unit,
    onSelectPlatform: (TargetSocialPlatform) -> Unit,
    onToggleSafeZone: (Boolean) -> Unit,
    onAutoFixCompliance: () -> Unit
) {
    val report = state.healthReport ?: return
    item {
        SectionHeader(title = "فاحص المواصفات وسلامة الملف", subtitle = "بصمة SHA-256 وحالة ذرات التغليف")
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("نتيجة سلامة الملف", style = MaterialTheme.typography.titleSmall)
                    LtrContent {
                        Text(
                            text = "${report.healthScore}%",
                            style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                            color = if (report.healthScore >= 85) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
                LtrContent {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Resolution: ${report.effectiveWidth}x${report.effectiveHeight} (${report.rotationDegrees}°)", style = MonoMetricStyle)
                        Text("FPS: ${String.format(Locale.US, "%.2f", report.fps)} | Duration: ${FormatUtils.formatDuration(report.durationMs)}", style = MonoMetricStyle)
                        Text("Video: ${report.videoCodec} (${report.videoBitrateBps / 1000} kbps)", style = MonoMetricStyle)
                        Text("Audio: ${report.audioCodec} (${report.audioSampleRateHz}Hz • ${report.audioChannels}ch)", style = MonoMetricStyle)
                        Text("Size: ${FormatUtils.formatBytes(report.sizeBytes)} | Fast-Start moov: ${if (report.hasMoovFirst) "YES" else "NO"}", style = MonoMetricStyle)
                        Text("SHA-256: ${report.sha256Hex}", style = MonoMetricStyle, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                report.healthNotes.forEach { note ->
                    Text("• $note", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRepairContainer,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f).testTag("repair_container_btn")
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إصلاح التغليف")
                    }
                    OutlinedButton(
                        onClick = onStripMetadata,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f).testTag("strip_metadata_btn")
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("مسح GPS والبيانات")
                    }
                }
                if (report.metadataTagsFound.isNotEmpty()) {
                    Text(
                        text = "بيانات مرصودة: ${report.metadataTagsFound.joinToString(" • ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }

    item {
        SectionHeader(title = "مدقق توافق المنصات قبل النشر", subtitle = "فحص شورتس وتيك توك وريلز وواتساب وتيليجرام + Safe-Zone")
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TargetSocialPlatform.entries.forEach { platform ->
                FilterChip(
                    selected = state.selectedPlatform == platform,
                    onClick = { onSelectPlatform(platform) },
                    label = { Text(platform.labelAr) }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        state.complianceResult?.let { comp ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (comp.isCompliant) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (comp.isCompliant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = if (comp.isCompliant) "متوافق تماماً للنشر على ${comp.platform.labelAr}" else "تم رصد ${comp.issues.size} ملاحظات قبل الرفع",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    comp.issues.forEach { issue ->
                        Text(
                            text = "• ${issue.messageAr}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (issue.isBlocker) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("معاينة حدود الأمان (Safe-Zone Toggle)", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.safeZoneEnabled,
                            onCheckedChange = onToggleSafeZone,
                            modifier = Modifier.testTag("safe_zone_toggle")
                        )
                    }
                    state.previewFrame?.let { bmp ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "معاينة مناطق الأمان",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                            if (state.safeZoneEnabled) {
                                val p = state.selectedPlatform
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawRect(
                                        color = InspectorCriticalBg,
                                        topLeft = Offset.Zero,
                                        size = Size(size.width, size.height * p.safeTopPct)
                                    )
                                    drawRect(
                                        color = InspectorCriticalBg,
                                        topLeft = Offset(0f, size.height * (1f - p.safeBottomPct)),
                                        size = Size(size.width, size.height * p.safeBottomPct)
                                    )
                                    drawRect(
                                        color = InspectorWarningBg,
                                        topLeft = Offset(size.width * (1f - p.safeRightPct), size.height * p.safeTopPct),
                                        size = Size(size.width * p.safeRightPct, size.height * (1f - p.safeTopPct - p.safeBottomPct))
                                    )
                                    drawRect(
                                        color = BadgeSuccessGreen,
                                        topLeft = Offset(12f, size.height * p.safeTopPct),
                                        size = Size(
                                            size.width * (1f - p.safeRightPct) - 16f,
                                            size.height * (1f - p.safeTopPct - p.safeBottomPct)
                                        ),
                                        style = Stroke(width = 3f)
                                    )
                                }
                            }
                        }
                    }
                    Button(
                        onClick = onAutoFixCompliance,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth().testTag("platform_autofix_btn")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إصلاح وتجهيز تلقائي لـ ${comp.platform.labelAr}")
                    }
                }
            }
        }
    }
}
