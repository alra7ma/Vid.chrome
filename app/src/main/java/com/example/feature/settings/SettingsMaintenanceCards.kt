package com.example.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.RestorePage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.data.local.prefs.UserSettings
import com.example.data.model.StorageCleanerBreakdown

@Composable
internal fun SmartCacheCleanerCard(
    breakdown: StorageCleanerBreakdown,
    isBusy: Boolean,
    clearGeneral: Boolean,
    onClearGeneralChange: (Boolean) -> Unit,
    clearProxies: Boolean,
    onClearProxiesChange: (Boolean) -> Unit,
    clearStaging: Boolean,
    onClearStagingChange: (Boolean) -> Unit,
    onClean: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                Text("منظف التخزين المؤقت الذكي", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "يحذف الكاش وملفات البروكسي المؤقتة بأمان تام دون المساس بالمشاريع أو قاعدة البيانات أو الخزنة.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = clearGeneral, onCheckedChange = onClearGeneralChange)
                Text("الكاش العام للتطبيق (\u2066${FormatUtils.formatBytes(breakdown.generalCacheBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = clearProxies, onCheckedChange = onClearProxiesChange)
                Text("ملفات بروكسي 720p للمحرر (\u2066${FormatUtils.formatBytes(breakdown.proxyVideosBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = clearStaging, onCheckedChange = onClearStagingChange)
                Text("المؤقتات وأرشيفات ZIP المرحلية (\u2066${FormatUtils.formatBytes(breakdown.stagingAndZipBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = onClean,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_smart_clean_button")
            ) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("تنظيف المحدد الآن (\u2066${FormatUtils.formatBytes(breakdown.totalCleanableBytes)}\u2069)")
            }
        }
    }
}

@Composable
internal fun BackupAndDiagnosticsCard(
    isBusy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onExportDiagnostics: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Archive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("النسخ الاحتياطي الشامل وسجل التشخيص", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "صدّر أو استورد جميع المشاريع والقوالب والوصفات وسكريبتات الملقن والإشارات والإعدادات في ملف ZIP واحد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExportBackup,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_export_backup_button")
                ) {
                    Icon(Icons.Rounded.Archive, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("تصدير ZIP")
                }
                OutlinedButton(
                    onClick = onImportBackup,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_import_backup_button")
                ) {
                    Icon(Icons.Rounded.RestorePage, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("استيراد ZIP")
                }
            }
            FilledTonalButton(
                onClick = onExportDiagnostics,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_export_diagnostics_button")
            ) {
                Icon(Icons.Rounded.BugReport, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("تصدير ومشاركة سجل التشخيص والأخطاء (.txt)")
            }
        }
    }
}

@Composable
internal fun PermissionsAndSafCard(
    permissionStateTitle: String,
    saveFolderLabel: String,
    onRequestPermission: () -> Unit,
    onSelectSafFolder: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("أذونات الوسائط ومجلد الحفظ (SAF)", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "الحالة الحالية: $permissionStateTitle",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
            Text(
                text = "مجلد الحفظ: $saveFolderLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRequestPermission) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null)
                    Spacer(modifier = Modifier.padding(3.dp))
                    Text("إدارة الإذن")
                }
                OutlinedButton(onClick = onSelectSafFolder) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.padding(3.dp))
                    Text("مجلد الحفظ")
                }
            }
        }
    }
}

@Composable
internal fun ScanningThresholdsCard(
    settings: UserSettings,
    onLargeThresholdChange: (Int) -> Unit,
    onDHashSensitivityChange: (Int) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("حساسية الفحص الذكي", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "حد الملفات الضخمة: \u2066${settings.largeFileThresholdMb} MB\u2069",
                style = MaterialTheme.typography.bodyMedium
            )
            Slider(
                value = settings.largeFileThresholdMb.toFloat(),
                onValueChange = { onLargeThresholdChange(it.toInt()) },
                valueRange = 25f..1000f
            )
            Text(
                text = "حساسية البصمة البصرية dHash (مسافة هامنج): \u2066${settings.dHashSensitivity}/64\u2069",
                style = MaterialTheme.typography.bodyMedium
            )
            Slider(
                value = settings.dHashSensitivity.toFloat(),
                onValueChange = { onDHashSensitivityChange(it.toInt()) },
                valueRange = 2f..18f,
                steps = 15
            )
        }
    }
}
