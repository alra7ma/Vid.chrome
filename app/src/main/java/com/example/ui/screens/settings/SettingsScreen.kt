package com.example.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestorePage
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.stage11.ExportGuardLevel
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenVault: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var clearGeneral by remember { mutableStateOf(true) }
    var clearProxies by remember { mutableStateOf(false) }
    var clearStaging by remember { mutableStateOf(true) }
    var proxyField by remember(state.settings.dlProxyUrl) { mutableStateOf(state.settings.dlProxyUrl) }
    var userAgentField by remember(state.settings.dlCustomUserAgent) { mutableStateOf(state.settings.dlCustomUserAgent) }
    var refererField by remember(state.settings.dlCustomReferer) { mutableStateOf(state.settings.dlCustomReferer) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshPermissions() }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> viewModel.onSafFolderSelected(uri) }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { viewModel.onOverlayPermissionReturned() }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportFullBackup(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importFullBackup(uri)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    LaunchedEffect(state.pendingShareIntent) {
        val shareIntent = state.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "مشاركة ملف فيديوهاتك"))
        }
        viewModel.consumePendingShareIntent()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("settings_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        item {
            SectionHeader(
                title = "الإعدادات الشاملة والأمان والحماية",
                subtitle = "الخزنة، الحماية الحرارية، الأدوات العائمة، التنظيف الذكي والنسخ الاحتياطي"
            )
            if (state.isBusy) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // 1. Private Vault & Privacy Protection Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("الأمان والخزنة الخاصة", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "عزل المقاطع الحساسة بتشفير AES-256-GCM وحماية .nomedia وبصمة الإصبع، أو مشاركتها كأرشيف ZIP مشفر.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LtrContent {
                        Text(
                            text = "حجم الخزنة المحمية: ${FormatUtils.formatBytes(state.cleanerBreakdown.protectedVaultBytes)}",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Button(
                        onClick = onOpenVault,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_open_vault_button")
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("فتح الخزنة الخاصة ومشاركة ZIP مشفر")
                    }
                }
            }
        }

        // 2. Battery / Thermal Safe Export Guard
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text("الحماية الحرارية والبطارية للتصدير", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(
                            onClick = viewModel::refreshStorageAndThermal,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "تحديث حالة الحرارة والبطارية")
                        }
                    }

                    LtrContent {
                        val t = state.thermalState
                        Text(
                            text = "${t.batteryPercent}% • ${String.format(java.util.Locale.US, "%.1f", t.batteryTempCelsius)}°C • ${t.thermalLabelAr}" +
                                if (t.isCharging) " • ⚡ جاري الشحن" else "",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    state.exportGuardDecision?.let { guard ->
                        val color = when (guard.level) {
                            ExportGuardLevel.OK -> MaterialTheme.colorScheme.secondary
                            ExportGuardLevel.WARNING -> MaterialTheme.colorScheme.tertiary
                            ExportGuardLevel.BLOCKED -> MaterialTheme.colorScheme.error
                        }
                        Text(guard.messageAr, style = MaterialTheme.typography.bodySmall, color = color)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("حماية التصدير الطويل عند الحرارة أو انخفاض البطارية", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.settings.thermalSafeGuardEnabled,
                            onCheckedChange = viewModel::setThermalSafeGuardEnabled,
                            modifier = Modifier.testTag("settings_thermal_guard_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("التصدير الثقيل أثناء الشحن فقط", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(
                            checked = state.settings.heavyExportChargingOnly,
                            onCheckedChange = viewModel::setHeavyExportChargingOnly,
                            modifier = Modifier.testTag("settings_charging_only_switch")
                        )
                    }
                }
            }
        }

        // 3. Optional Floating Mini-Toolbox Overlay
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Text("الأدوات العائمة السريعة (اختياري)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "شريط عائم خفيف للوصول لمسجل الشاشة والكاميرا وتحميل الروابط المنسوخة فوق التطبيقات.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.isFloatingToolboxRunning) "نشط الآن على الشاشة" else "تفعيل الوضع العائم",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = state.settings.floatingToolboxEnabled && state.isFloatingToolboxRunning,
                            onCheckedChange = { enable ->
                                viewModel.toggleFloatingToolbox(enable) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    overlayPermissionLauncher.launch(intent)
                                }
                            },
                            modifier = Modifier.testTag("settings_floating_toolbox_switch")
                        )
                    }
                    if (!state.hasOverlayPermission) {
                        Text(
                            "ملاحظة: يتطلب التفعيل منح إذن العرض فوق التطبيقات عند الطلب.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 4. Theme, Language & Export Defaults
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("المظهر واللغة وإعدادات التصدير الافتراضية", style = MaterialTheme.typography.titleMedium)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.labelAr) },
                                modifier = Modifier.testTag("theme_mode_${mode.name}")
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ألوان النظام الديناميكية (Material You)", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = state.settings.useDynamicColors,
                                onCheckedChange = viewModel::setDynamicColors
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("اللغة واتجاه الأرقام", style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.settings.appLanguageCode == "ar",
                            onClick = { viewModel.setLanguageAndNumbers(languageCode = "ar") },
                            label = { Text("العربية (أساسي RTL)") }
                        )
                        FilterChip(
                            selected = state.settings.appLanguageCode == "system",
                            onClick = { viewModel.setLanguageAndNumbers(languageCode = "system") },
                            label = { Text("لغة النظام") }
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.SettingsApplications, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("إعدادات التصدير الافتراضية", style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("H264" to "H.264 AVC", "HEVC" to "HEVC H.265").forEach { (key, label) ->
                            FilterChip(
                                selected = state.settings.defaultExportCodec == key,
                                onClick = { viewModel.setDefaultExportPreset(codec = key) },
                                label = { LtrContent { Text(label) } }
                            )
                        }
                        listOf("720p", "1080p", "4K").forEach { res ->
                            FilterChip(
                                selected = state.settings.defaultExportResolution == res,
                                onClick = { viewModel.setDefaultExportPreset(resolution = res) },
                                label = { LtrContent { Text(res) } }
                            )
                        }
                        listOf(24, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = state.settings.defaultExportFps == fps,
                                onClick = { viewModel.setDefaultExportPreset(fps = fps) },
                                label = { LtrContent { Text("$fps FPS") } }
                            )
                        }
                    }
                }
            }
        }

        // 5. Network, DoH & Proxy Settings
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("إعدادات الشبكة والتحميل والبروكسي", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("التحميل عبر Wi-Fi فقط", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.settings.dlWifiOnly,
                            onCheckedChange = { viewModel.updateDownloaderNetworkSettings(wifiOnly = it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("تفعيل DNS-over-HTTPS (Cloudflare DoH)", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.settings.dlUseDoh,
                            onCheckedChange = { viewModel.updateDownloaderNetworkSettings(useDoh = it) }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("التزامن: \u2066${state.settings.dlMaxConcurrent}\u2069 مهام", style = MaterialTheme.typography.bodyMedium)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..4).forEach { n ->
                            FilterChip(
                                selected = state.settings.dlMaxConcurrent == n,
                                onClick = { viewModel.updateDownloaderNetworkSettings(maxConcurrent = n) },
                                label = { Text("$n") }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = proxyField,
                        onValueChange = { proxyField = it },
                        label = { Text("بروكسي HTTP / SOCKS5 (اختياري)") },
                        placeholder = { LtrContent { Text("http://127.0.0.1:8080") } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = userAgentField,
                        onValueChange = { userAgentField = it },
                        label = { Text("User-Agent مخصص") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = refererField,
                        onValueChange = { refererField = it },
                        label = { Text("Referer مخصص") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            viewModel.updateDownloaderNetworkSettings(
                                proxyUrl = proxyField,
                                customUserAgent = userAgentField,
                                customReferer = refererField
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("حفظ إعدادات الشبكة والبروكسي")
                    }
                }
            }
        }

        // 6. Smart Storage Cleaner (Preserving Room DB & Private Vault)
        item {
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
                    val b = state.cleanerBreakdown
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clearGeneral, onCheckedChange = { clearGeneral = it })
                        Text("الكاش العام للتطبيق (\u2066${FormatUtils.formatBytes(b.generalCacheBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clearProxies, onCheckedChange = { clearProxies = it })
                        Text("ملفات بروكسي 720p للمحرر (\u2066${FormatUtils.formatBytes(b.proxyVideosBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = clearStaging, onCheckedChange = { clearStaging = it })
                        Text("المؤقتات وأرشيفات ZIP المرحلية (\u2066${FormatUtils.formatBytes(b.stagingAndZipBytes)}\u2069)", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = { viewModel.cleanCaches(clearGeneral, clearProxies, clearStaging) },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_smart_clean_button")
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تنظيف المحدد الآن (\u2066${FormatUtils.formatBytes(b.totalCleanableBytes)}\u2069)")
                    }
                }
            }
        }

        // 7. Diagnostic Report & Full Backup ZIP (Export / Import)
        item {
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
                            onClick = { createBackupLauncher.launch("Vidyohatek_Backup.zip") },
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_export_backup_button")
                        ) {
                            Icon(Icons.Rounded.Archive, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("تصدير ZIP")
                        }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                            enabled = !state.isBusy,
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
                        onClick = viewModel::exportDiagnosticReport,
                        enabled = !state.isBusy,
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

        // 8. Permissions & SAF Folder Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("أذونات الوسائط ومجلد الحفظ (SAF)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "الحالة الحالية: ${state.permissionState.titleAr}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "مجلد الحفظ: ${state.settings.saveFolderLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { permissionLauncher.launch(viewModel.requiredPermissions()) }) {
                            Icon(Icons.Rounded.LockOpen, contentDescription = null)
                            Spacer(modifier = Modifier.padding(3.dp))
                            Text("إدارة الإذن")
                        }
                        OutlinedButton(onClick = { safFolderLauncher.launch(null) }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                            Spacer(modifier = Modifier.padding(3.dp))
                            Text("مجلد الحفظ")
                        }
                    }
                }
            }
        }

        // 9. Scanning Thresholds
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("حساسية الفحص الذكي", style = MaterialTheme.typography.titleMedium)

                    Text(
                        text = "حد الملفات الضخمة: \u2066${state.settings.largeFileThresholdMb} MB\u2069",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = state.settings.largeFileThresholdMb.toFloat(),
                        onValueChange = { viewModel.setLargeFileThresholdMb(it.toInt()) },
                        valueRange = 25f..1000f
                    )

                    Text(
                        text = "حساسية البصمة البصرية dHash (مسافة هامنج): \u2066${state.settings.dHashSensitivity}/64\u2069",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = state.settings.dHashSensitivity.toFloat(),
                        onValueChange = { viewModel.setDHashSensitivity(it.toInt()) },
                        valueRange = 2f..18f,
                        steps = 15
                    )
                }
            }
        }

        // 10. Task Logs (Room DB)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("سجل المهام والأحداث (Room)", style = MaterialTheme.typography.titleMedium)
                if (state.taskLogs.isNotEmpty()) {
                    TextButton(onClick = viewModel::clearTaskLogs) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                        Spacer(modifier = Modifier.padding(2.dp))
                        Text("مسح")
                    }
                }
            }
        }

        if (state.taskLogs.isEmpty()) {
            item {
                Text(
                    text = "لا توجد مهام مسجلة بعد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(state.taskLogs.take(15), key = { it.id }) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(log.title, style = MaterialTheme.typography.titleSmall)
                            LtrContent {
                                Text(
                                    log.status,
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            log.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    }

    state.diagnosticPreviewText?.let { report ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDiagnosticPreview,
            title = { Text("تقرير التشخيص الفني") },
            text = {
                LtrContent {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(report, style = MonoMetricStyle)
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::dismissDiagnosticPreview) {
                    Text("إغلاق")
                }
            }
        )
    }
}
