package com.example.feature.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.AppThemeMode
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.local.prefs.UserSettings
import com.example.data.model.ExportGuardLevel
import java.util.Locale

@Composable
internal fun VaultQuickAccessCard(
    protectedVaultBytes: Long,
    onOpenVault: () -> Unit
) {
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
                    text = "حجم الخزنة المحمية: ${FormatUtils.formatBytes(protectedVaultBytes)}",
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

@Composable
internal fun ThermalBatteryGuardCard(
    state: SettingsUiState,
    onRefresh: () -> Unit,
    onThermalGuardToggle: (Boolean) -> Unit,
    onChargingOnlyToggle: (Boolean) -> Unit
) {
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
                IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "تحديث حالة الحرارة والبطارية")
                }
            }

            LtrContent {
                val t = state.thermalState
                Text(
                    text = "${t.batteryPercent}% • ${String.format(Locale.US, "%.1f", t.batteryTempCelsius)}°C • ${t.thermalLabelAr}" +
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
                Text(
                    "حماية التصدير الطويل عند الحرارة أو انخفاض البطارية",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.settings.thermalSafeGuardEnabled,
                    onCheckedChange = onThermalGuardToggle,
                    modifier = Modifier.testTag("settings_thermal_guard_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "التصدير الثقيل أثناء الشحن فقط",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.settings.heavyExportChargingOnly,
                    onCheckedChange = onChargingOnlyToggle,
                    modifier = Modifier.testTag("settings_charging_only_switch")
                )
            }
        }
    }
}

@Composable
internal fun FloatingToolboxSettingsCard(
    state: SettingsUiState,
    onToggleToolbox: (Boolean) -> Unit
) {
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
                    onCheckedChange = onToggleToolbox,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceAndPresetsCard(
    settings: UserSettings,
    onThemeMode: (AppThemeMode) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
    onLanguage: (String) -> Unit,
    onExportCodec: (String) -> Unit,
    onExportResolution: (String) -> Unit,
    onExportFps: (Int) -> Unit
) {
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
                        selected = settings.themeMode == mode,
                        onClick = { onThemeMode(mode) },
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
                    Switch(checked = settings.useDynamicColors, onCheckedChange = onDynamicColors)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text("اللغة واتجاه الأرقام", style = MaterialTheme.typography.titleSmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.appLanguageCode == "ar",
                    onClick = { onLanguage("ar") },
                    label = { Text("العربية (أساسي RTL)") }
                )
                FilterChip(
                    selected = settings.appLanguageCode == "system",
                    onClick = { onLanguage("system") },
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
                        selected = settings.defaultExportCodec == key,
                        onClick = { onExportCodec(key) },
                        label = { LtrContent { Text(label) } }
                    )
                }
                listOf("720p", "1080p", "4K").forEach { res ->
                    FilterChip(
                        selected = settings.defaultExportResolution == res,
                        onClick = { onExportResolution(res) },
                        label = { LtrContent { Text(res) } }
                    )
                }
                listOf(24, 30, 60).forEach { fps ->
                    FilterChip(
                        selected = settings.defaultExportFps == fps,
                        onClick = { onExportFps(fps) },
                        label = { LtrContent { Text("$fps FPS") } }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetworkProxySettingsCard(
    settings: UserSettings,
    proxyField: String,
    onProxyChange: (String) -> Unit,
    userAgentField: String,
    onUserAgentChange: (String) -> Unit,
    refererField: String,
    onRefererChange: (String) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onUseDohChange: (Boolean) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    onSaveCustomNetwork: () -> Unit
) {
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
                Switch(checked = settings.dlWifiOnly, onCheckedChange = onWifiOnlyChange)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تفعيل DNS-over-HTTPS (Cloudflare DoH)", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = settings.dlUseDoh, onCheckedChange = onUseDohChange)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text("التزامن: \u2066${settings.dlMaxConcurrent}\u2069 مهام", style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { n ->
                    FilterChip(
                        selected = settings.dlMaxConcurrent == n,
                        onClick = { onMaxConcurrentChange(n) },
                        label = { Text("$n") }
                    )
                }
            }
            OutlinedTextField(
                value = proxyField,
                onValueChange = onProxyChange,
                label = { Text("بروكسي HTTP / SOCKS5 (اختياري)") },
                placeholder = { LtrContent { Text("http://127.0.0.1:8080") } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = userAgentField,
                onValueChange = onUserAgentChange,
                label = { Text("User-Agent مخصص") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = refererField,
                onValueChange = onRefererChange,
                label = { Text("Referer مخصص") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FilledTonalButton(onClick = onSaveCustomNetwork, modifier = Modifier.fillMaxWidth()) {
                Text("حفظ إعدادات الشبكة والبروكسي")
            }
        }
    }
}
