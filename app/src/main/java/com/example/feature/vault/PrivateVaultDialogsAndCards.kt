package com.example.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.local.db.VaultItemEntity

@Composable
internal fun VaultLockCard(
    state: PrivateVaultUiState,
    pinInput: String,
    onPinInputChange: (String) -> Unit,
    confirmPinInput: String,
    onConfirmPinChange: (String) -> Unit,
    canUseBiometric: Boolean,
    onSetupPin: () -> Unit,
    onUnlockWithPin: () -> Unit,
    onRequestBiometric: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                }
            }
            Text(
                text = if (state.hasPinConfigured) "الخزنة الخاصة مقفلة" else "إعداد حماية الخزنة الخاصة",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = if (state.hasPinConfigured) {
                    "تحفظ الخزنة مقاطعك الحساسة بتشفير AES-256-GCM معزولة عن تطبيقات المعرض بملف .nomedia."
                } else {
                    "أنشئ رمز قفل سري (PIN) لأول مرة — ويمكنك بعدها الفتح ببصمة الإصبع."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = pinInput,
                onValueChange = onPinInputChange,
                label = { Text(if (state.hasPinConfigured) "أدخل رمز القفل PIN" else "رمز القفل الجديد (4 أرقام فأكثر)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("vault_pin_input")
            )
            if (!state.hasPinConfigured) {
                OutlinedTextField(
                    value = confirmPinInput,
                    onValueChange = onConfirmPinChange,
                    label = { Text("تأكيد رمز القفل PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = onSetupPin,
                    modifier = Modifier.fillMaxWidth().testTag("vault_setup_pin_button")
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("تفعيل وحفظ رمز الخزنة")
                }
            } else {
                Button(
                    onClick = onUnlockWithPin,
                    modifier = Modifier.fillMaxWidth().testTag("vault_unlock_pin_button")
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("فتح بالرمز السري")
                }
                if (canUseBiometric) {
                    FilledTonalButton(
                        onClick = onRequestBiometric,
                        modifier = Modifier.fillMaxWidth().testTag("vault_biometric_button")
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("فتح ببصمة الإصبع / قفل الجهاز")
                    }
                }
            }
            Text(
                text = state.biometricAvailability.labelAr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun VaultUnlockedHeaderCard(
    state: PrivateVaultUiState,
    onToggleBiometric: (Boolean) -> Unit,
    onImportVideos: () -> Unit,
    onChangePin: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = if (state.hasNoMediaProtection) "معزولة عن المعرض (.nomedia نشط)" else "مجلد الخزنة محلي خاص",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                LtrContent {
                    Text(
                        text = "${state.vaultItems.size} • ${FormatUtils.formatBytes(state.totalVaultDiskBytes)}",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("تفعيل فتح الخزنة ببصمة الإصبع", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = state.settings.vaultUseBiometric, onCheckedChange = onToggleBiometric)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onImportVideos,
                    modifier = Modifier.weight(1f).testTag("vault_import_video_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("تشفير فيديو")
                }
                OutlinedButton(onClick = onChangePin, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Lock, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("تغيير PIN")
                }
            }
        }
    }
}

@Composable
internal fun VaultEmptyCard() {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
            Text("الخزنة فارغة حالياً", style = MaterialTheme.typography.titleSmall)
            Text(
                "اضغط على (تشفير فيديو) لعزل وتشفير مقاطعك الخاصة داخل التطبيق بعيداً عن المعرض.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun VaultItemCard(
    item: VaultItemEntity,
    onPlay: () -> Unit,
    onShareEncryptedZip: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.testTag("vault_item_${item.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.displayName, style = MaterialTheme.typography.titleSmall)
                    LtrContent {
                        Text(
                            text = "${FormatUtils.formatBytes(item.sizeBytes)} • ${FormatUtils.formatDuration(item.durationMs)} • AES-256-GCM",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = "حذف نهائي", tint = MaterialTheme.colorScheme.error)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPlay, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تشغيل")
                }
                OutlinedButton(onClick = onShareEncryptedZip, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ZIP مشفر")
                }
                OutlinedButton(onClick = onRestore, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استعادة")
                }
            }
        }
    }
}

@Composable
internal fun EncryptedZipShareToolCard(onPickVideoForAesZip: () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.FolderZip, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("مشاركة فيديو مشفر بكلمة مرور (AES-256 ZIP)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "احمِ أي فيديو قبل إرساله عبر تيليجرام أو البريد داخل أرشيف AES-256 قياسي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(onClick = onPickVideoForAesZip, modifier = Modifier.testTag("vault_aes_zip_pick_button")) {
                Text("اختيار")
            }
        }
    }
}

@Composable
internal fun ChangeVaultPinDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var newPin by remember { mutableStateOf("") }
    var newConfirm by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تحديث رمز الخزنة PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 12) newPin = it },
                    label = { Text("الرمز الجديد") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
                OutlinedTextField(
                    value = newConfirm,
                    onValueChange = { if (it.length <= 12) newConfirm = it },
                    label = { Text("تأكيد الرمز") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
            }
        },
        confirmButton = { Button(onClick = { onSave(newPin, newConfirm) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
internal fun EncryptedZipPasswordDialog(
    password: String,
    onPasswordChange: (String) -> Unit,
    alsoSaveDownloads: Boolean,
    onAlsoSaveChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مشاركة فيديو مشفر (AES-256 ZIP)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("سيتم تغليف الفيديو داخل ملف ZIP محمي بتشفير AES-256 القياسي بحيث لا يُفتح إلا بكلمة المرور.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    label = { Text("كلمة مرور الأرشيف (4 أحرف فأكثر)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alsoSaveDownloads, onCheckedChange = onAlsoSaveChange)
                    Text("حفظ نسخة في مجلد التنزيلات Downloads أيضاً", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(enabled = password.length >= 4, onClick = onConfirm) { Text("تشفير ومشاركة") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
internal fun DeleteVaultItemDialog(displayName: String, onDismiss: () -> Unit, onConfirmDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حذف نهائي من الخزنة") },
        text = { Text("هل تريد حذف «$displayName» نهائياً؟ لا يمكن التراجع بعد الحذف.") },
        confirmButton = { Button(onClick = onConfirmDelete) { Text("حذف") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("تراجع") } }
    )
}
