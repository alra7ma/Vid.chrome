package com.example.ui.screens.stage11

import android.content.Intent
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.VaultItemEntity
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.StudioRepository
import com.example.data.stage11.AesZipShareEngine
import com.example.data.stage11.BiometricAvailability
import com.example.data.stage11.PrivateVaultEngine
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PrivateVaultUiState(
    val isUnlocked: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val biometricAvailability: BiometricAvailability = BiometricAvailability.UNAVAILABLE,
    val hasNoMediaProtection: Boolean = true,
    val vaultItems: List<VaultItemEntity> = emptyList(),
    val totalVaultDiskBytes: Long = 0L,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val pendingShareIntent: Intent? = null,
    val pendingPlayFileUri: String? = null,
    val pendingPlayTitle: String? = null
) {
    val hasPinConfigured: Boolean get() = settings.vaultPinHash.isNotBlank() && settings.vaultPinSalt.isNotBlank()
}

class PrivateVaultViewModel(
    private val studioRepository: StudioRepository,
    private val vaultEngine: PrivateVaultEngine,
    private val aesZipEngine: AesZipShareEngine,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val isUnlocked = MutableStateFlow(false)
    private val isBusy = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val pendingShareIntent = MutableStateFlow<Intent?>(null)
    private val pendingPlayback = MutableStateFlow<Pair<String, String>?>(null)
    private val diskBytes = MutableStateFlow(vaultEngine.totalVaultDiskBytes())

    val uiState: StateFlow<PrivateVaultUiState> = combine(
        isUnlocked,
        studioRepository.settings,
        studioRepository.vaultItems,
        isBusy,
        statusMessage
    ) { unlocked, settings, items, busy, msg ->
        PrivateVaultUiState(
            isUnlocked = unlocked,
            settings = settings,
            biometricAvailability = vaultEngine.checkBiometricAvailability(),
            hasNoMediaProtection = vaultEngine.hasNoMediaProtection(),
            vaultItems = items,
            totalVaultDiskBytes = diskBytes.value,
            isBusy = busy,
            statusMessage = msg
        )
    }.combine(pendingShareIntent) { st, share ->
        st.copy(pendingShareIntent = share)
    }.combine(pendingPlayback) { st, play ->
        st.copy(pendingPlayFileUri = play?.first, pendingPlayTitle = play?.second)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PrivateVaultUiState(
            biometricAvailability = vaultEngine.checkBiometricAvailability(),
            hasNoMediaProtection = vaultEngine.hasNoMediaProtection()
        )
    )

    fun triggerBiometricUnlock(activity: FragmentActivity) {
        val availability = vaultEngine.checkBiometricAvailability()
        if (!availability.isAvailable) {
            statusMessage.value = availability.labelAr
            return
        }
        vaultEngine.authenticateWithBiometric(
            activity = activity,
            onAuthenticated = {
                isUnlocked.value = true
                refreshDiskStats()
                statusMessage.value = "تم فتح الخزنة الخاصة بنجاح"
            },
            onUseFallbackOrError = { err ->
                if (!err.isNullOrBlank()) {
                    statusMessage.value = err
                }
            }
        )
    }

    fun unlockWithPin(pin: String) {
        viewModelScope.launch {
            val settings = studioRepository.settings.first()
            if (settings.vaultPinHash.isBlank() || settings.vaultPinSalt.isBlank()) {
                statusMessage.value = "أنشئ رمز قفل PIN أولاً لحماية الخزنة"
                return@launch
            }
            val ok = vaultEngine.verifyPin(pin, settings.vaultPinSalt, settings.vaultPinHash)
            if (ok) {
                isUnlocked.value = true
                refreshDiskStats()
                statusMessage.value = "تم التحقق من الرمز وفتح الخزنة"
            } else {
                statusMessage.value = "رمز القفل غير صحيح"
            }
        }
    }

    fun setupOrUpdatePin(pin: String, confirmPin: String) {
        val clean = pin.trim()
        if (clean.length < 4) {
            statusMessage.value = "يجب أن يتكون رمز القفل من 4 أرقام على الأقل"
            return
        }
        if (clean != confirmPin.trim()) {
            statusMessage.value = "الرمزان غير متطابقين"
            return
        }
        viewModelScope.launch {
            val hashed = vaultEngine.hashPin(clean)
            studioRepository.setVaultPinCredential(hashed.saltBase64, hashed.hashBase64)
            isUnlocked.value = true
            refreshDiskStats()
            studioRepository.logTask("VAULT_SECURITY", "تعيين رمز قفل الخزنة", "تم تشفير رمز PIN عبر PBKDF2-SHA256")
            statusMessage.value = "تم حفظ رمز قفل الخزنة المشفر وفتح الخزنة"
        }
    }

    fun lockVaultNow() {
        vaultEngine.wipeTempPlaybackCache()
        isUnlocked.value = false
        statusMessage.value = "تم قفل الخزنة الخاصة وتنظيف الملفات المؤقتة"
    }

    fun toggleBiometricSetting(enabled: Boolean) {
        viewModelScope.launch {
            studioRepository.updateStage11Preferences(vaultUseBiometric = enabled)
        }
    }

    fun importVideosToVault(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            val taskId = "vault_enc_${System.currentTimeMillis()}"
            taskCenterManager.startTask(taskId, "تشفير إلى الخزنة الخاصة", "${uris.size} فيديو", TaskCategory.SECURITY_VAULT)
            var successCount = 0
            uris.forEach { uri ->
                val res = vaultEngine.importVideoUriToVault(uri)
                if (res.isSuccess) successCount++
            }
            refreshDiskStats()
            isBusy.value = false
            taskCenterManager.finishTask(
                taskId,
                "VAULT_IMPORT",
                "تشفير إلى الخزنة",
                "تم تشفير $successCount من ${uris.size} ملفات مع حماية .nomedia",
                successCount > 0
            )
            statusMessage.value = if (successCount > 0) {
                "تم تشفير وعزل $successCount فيديو داخل الخزنة الخاصة"
            } else {
                "تعذر استيراد الفيديوهات إلى الخزنة"
            }
        }
    }

    fun openVaultItemForSecurePlayback(item: VaultItemEntity) {
        viewModelScope.launch {
            isBusy.value = true
            val res = vaultEngine.decryptToTempPlaybackFile(item)
            isBusy.value = false
            res.fold(
                onSuccess = { file ->
                    pendingPlayback.value = Uri.fromFile(file).toString() to item.displayName
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "تعذر فك تشفير المقطع للتشغيل"
                }
            )
        }
    }

    fun restoreVaultItem(item: VaultItemEntity) {
        viewModelScope.launch {
            isBusy.value = true
            val res = vaultEngine.restoreVaultItemToGallery(item, deleteFromVaultAfterRestore = true)
            refreshDiskStats()
            isBusy.value = false
            res.fold(
                onSuccess = {
                    studioRepository.logTask("VAULT_RESTORE", "استعادة من الخزنة", "تمت استعادة ${item.displayName} للمعرض")
                    statusMessage.value = "تمت استعادة ${item.displayName} إلى Movies/Vidyohatek/Restored"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "تعذرت الاستعادة"
                }
            )
        }
    }

    fun deleteVaultItem(item: VaultItemEntity) {
        viewModelScope.launch {
            isBusy.value = true
            val res = vaultEngine.deleteVaultItemPermanently(item)
            refreshDiskStats()
            isBusy.value = false
            statusMessage.value = if (res.isSuccess) "تم حذف الملف المشفر نهائياً" else "تعذر الحذف"
        }
    }

    fun shareVaultItemAsEncryptedZip(item: VaultItemEntity, password: String, alsoSaveDownloads: Boolean) {
        viewModelScope.launch {
            isBusy.value = true
            val res = aesZipEngine.createPasswordProtectedZipFromVaultItem(item, password, alsoSaveDownloads)
            isBusy.value = false
            res.fold(
                onSuccess = { out ->
                    studioRepository.logTask("AES_ZIP", "تشفير ZIP بكلمة مرور", "${out.zipFile.name} (AES-256)")
                    pendingShareIntent.value = aesZipEngine.buildShareIntent(out.shareUri, item.displayName)
                    statusMessage.value = "تم إنشاء أرشيف AES-256 مشفر بنجاح"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "فشل إنشاء ملف ZIP المشفر"
                }
            )
        }
    }

    fun shareGalleryVideoAsEncryptedZip(uri: Uri, password: String, alsoSaveDownloads: Boolean) {
        viewModelScope.launch {
            isBusy.value = true
            val res = aesZipEngine.createPasswordProtectedZipFromUris(
                sourceUris = listOf(uri),
                password = password,
                alsoSaveToDownloads = alsoSaveDownloads
            )
            isBusy.value = false
            res.fold(
                onSuccess = { out ->
                    studioRepository.logTask("AES_ZIP", "مشاركة فيديو مشفر AES-256", out.zipFile.name)
                    pendingShareIntent.value = aesZipEngine.buildShareIntent(out.shareUri)
                    statusMessage.value = if (out.savedDownloadsUri != null) {
                        "تم حفظ الأرشيف المشفر في Downloads وفتح المشاركة"
                    } else {
                        "تم تغليف الفيديو بكلمة مرور AES-256"
                    }
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "فشل التشفير في ZIP"
                }
            )
        }
    }

    fun consumePendingShareIntent() {
        pendingShareIntent.value = null
    }

    fun consumePendingPlayback() {
        pendingPlayback.value = null
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    private fun refreshDiskStats() {
        diskBytes.value = vaultEngine.totalVaultDiskBytes()
    }

    override fun onCleared() {
        vaultEngine.wipeTempPlaybackCache()
        super.onCleared()
    }

    class Factory(
        private val studioRepository: StudioRepository,
        private val vaultEngine: PrivateVaultEngine,
        private val aesZipEngine: AesZipShareEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PrivateVaultViewModel(
                studioRepository = studioRepository,
                vaultEngine = vaultEngine,
                aesZipEngine = aesZipEngine,
                taskCenterManager = taskCenterManager
            ) as T
        }
    }
}
