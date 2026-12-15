package com.example.feature.vault

import android.content.Intent
import androidx.compose.runtime.Immutable
import com.example.data.local.db.VaultItemEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.model.BiometricAvailability

@Immutable
data class PrivateVaultUiState(
    val isUnlocked: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val biometricAvailability: BiometricAvailability = BiometricAvailability.UNAVAILABLE,
    val hasNoMediaProtection: Boolean = true,
    val vaultItems: List<VaultItemEntity> = emptyList(),
    val totalVaultDiskBytes: Long = 0L,
    val isBusy: Boolean = false,
    val statusMessage: String? = null
) {
    val hasPinConfigured: Boolean
        get() = settings.vaultPinHash.isNotBlank() && settings.vaultPinSalt.isNotBlank()
}

sealed interface VaultEvent {
    data object LaunchBiometricPrompt : VaultEvent
    data class LaunchShareIntent(val intent: Intent) : VaultEvent
    data class OpenDecryptedPlayer(val fileUri: String, val title: String) : VaultEvent
}
