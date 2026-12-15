package com.example.feature.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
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
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.SectionHeader
import com.example.core.ui.LtrContent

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
    ) { uri -> if (uri != null) viewModel.exportFullBackup(uri) }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importFullBackup(uri) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.LaunchShareIntent -> runCatching {
                    context.startActivity(Intent.createChooser(event.intent, "مشاركة ملف فيديوهاتك"))
                }
                SettingsEvent.RequestOverlayPermission -> runCatching {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    overlayPermissionLauncher.launch(intent)
                }
            }
        }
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

            item {
                VaultQuickAccessCard(
                    protectedVaultBytes = state.cleanerBreakdown.protectedVaultBytes,
                    onOpenVault = onOpenVault
                )
            }

            item {
                ThermalBatteryGuardCard(
                    state = state,
                    onRefresh = viewModel::refreshStorageAndThermal,
                    onThermalGuardToggle = viewModel::setThermalSafeGuardEnabled,
                    onChargingOnlyToggle = viewModel::setHeavyExportChargingOnly
                )
            }

            item {
                FloatingToolboxSettingsCard(
                    state = state,
                    onToggleToolbox = viewModel::toggleFloatingToolbox
                )
            }

            item {
                AppearanceAndPresetsCard(
                    settings = state.settings,
                    onThemeMode = viewModel::setThemeMode,
                    onDynamicColors = viewModel::setDynamicColors,
                    onLanguage = { code -> viewModel.setLanguageAndNumbers(languageCode = code) },
                    onExportCodec = { codec -> viewModel.setDefaultExportPreset(codec = codec) },
                    onExportResolution = { res -> viewModel.setDefaultExportPreset(resolution = res) },
                    onExportFps = { fps -> viewModel.setDefaultExportPreset(fps = fps) }
                )
            }

            item {
                NetworkProxySettingsCard(
                    settings = state.settings,
                    proxyField = proxyField,
                    onProxyChange = { proxyField = it },
                    userAgentField = userAgentField,
                    onUserAgentChange = { userAgentField = it },
                    refererField = refererField,
                    onRefererChange = { refererField = it },
                    onWifiOnlyChange = { viewModel.updateDownloaderNetworkSettings(wifiOnly = it) },
                    onUseDohChange = { viewModel.updateDownloaderNetworkSettings(useDoh = it) },
                    onMaxConcurrentChange = { viewModel.updateDownloaderNetworkSettings(maxConcurrent = it) },
                    onSaveCustomNetwork = {
                        viewModel.updateDownloaderNetworkSettings(
                            proxyUrl = proxyField,
                            customUserAgent = userAgentField,
                            customReferer = refererField
                        )
                    }
                )
            }

            item {
                SmartCacheCleanerCard(
                    breakdown = state.cleanerBreakdown,
                    isBusy = state.isBusy,
                    clearGeneral = clearGeneral,
                    onClearGeneralChange = { clearGeneral = it },
                    clearProxies = clearProxies,
                    onClearProxiesChange = { clearProxies = it },
                    clearStaging = clearStaging,
                    onClearStagingChange = { clearStaging = it },
                    onClean = { viewModel.cleanCaches(clearGeneral, clearProxies, clearStaging) }
                )
            }

            item {
                BackupAndDiagnosticsCard(
                    isBusy = state.isBusy,
                    onExportBackup = { createBackupLauncher.launch("Vidyohatek_Backup.zip") },
                    onImportBackup = {
                        importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    onExportDiagnostics = viewModel::exportDiagnosticReport
                )
            }

            item {
                PermissionsAndSafCard(
                    permissionStateTitle = state.permissionState.titleAr,
                    saveFolderLabel = state.settings.saveFolderLabel,
                    onRequestPermission = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                    onSelectSafFolder = { safFolderLauncher.launch(null) }
                )
            }

            item {
                ScanningThresholdsCard(
                    settings = state.settings,
                    onLargeThresholdChange = viewModel::setLargeFileThresholdMb,
                    onDHashSensitivityChange = viewModel::setDHashSensitivity
                )
            }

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
