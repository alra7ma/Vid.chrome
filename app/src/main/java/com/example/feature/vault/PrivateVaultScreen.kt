package com.example.feature.vault

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.BiometricPromptHelper
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.local.db.VaultItemEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateVaultScreen(
    viewModel: PrivateVaultViewModel,
    onPlayDecryptedVideo: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val fragmentActivity = context as? FragmentActivity
    val snackbarHostState = remember { SnackbarHostState() }

    var pinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var zipTargetVaultItem by remember { mutableStateOf<VaultItemEntity?>(null) }
    var zipTargetGalleryUri by remember { mutableStateOf<Uri?>(null) }
    var zipPasswordInput by remember { mutableStateOf("") }
    var zipAlsoSaveDownloads by remember { mutableStateOf(true) }
    var deleteConfirmItem by remember { mutableStateOf<VaultItemEntity?>(null) }

    val vaultVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris -> viewModel.importVideosToVault(uris) }

    val galleryZipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            zipTargetVaultItem = null
            zipTargetGalleryUri = uri
            zipPasswordInput = ""
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    LaunchedEffect(viewModel, fragmentActivity) {
        viewModel.events.collect { event ->
            when (event) {
                VaultEvent.LaunchBiometricPrompt -> {
                    if (fragmentActivity != null) {
                        BiometricPromptHelper.launchPrompt(
                            activity = fragmentActivity,
                            onSucceeded = viewModel::onBiometricUnlocked,
                            onFailedOrCancelled = viewModel::onBiometricError
                        )
                    } else {
                        viewModel.onBiometricError("المصادقة الحيوية غير متاحة في هذه الشاشة")
                    }
                }
                is VaultEvent.LaunchShareIntent -> runCatching {
                    context.startActivity(Intent.createChooser(event.intent, "مشاركة فيديو مشفر (AES-256 ZIP)"))
                }
                is VaultEvent.OpenDecryptedPlayer -> onPlayDecryptedVideo(event.fileUri, event.title)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الخزنة الخاصة المشفرة") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("vault_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    if (state.isUnlocked) {
                        IconButton(
                            onClick = viewModel::lockVaultNow,
                            modifier = Modifier.testTag("vault_lock_now_button")
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = "قفل الخزنة")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                if (!state.isUnlocked) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().widthIn(max = 560.dp).testTag("vault_lock_screen"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            VaultLockCard(
                                state = state,
                                pinInput = pinInput,
                                onPinInputChange = { if (it.length <= 12) pinInput = it },
                                confirmPinInput = confirmPinInput,
                                onConfirmPinChange = { if (it.length <= 12) confirmPinInput = it },
                                canUseBiometric = state.settings.vaultUseBiometric && state.biometricAvailability.isAvailable && fragmentActivity != null,
                                onSetupPin = {
                                    viewModel.setupOrUpdatePin(pinInput, confirmPinInput)
                                    pinInput = ""
                                    confirmPinInput = ""
                                },
                                onUnlockWithPin = {
                                    viewModel.unlockWithPin(pinInput)
                                    pinInput = ""
                                },
                                onRequestBiometric = viewModel::requestBiometricUnlock
                            )
                        }
                        item {
                            EncryptedZipShareToolCard {
                                galleryZipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().widthIn(max = 640.dp).testTag("vault_unlocked_list"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            VaultUnlockedHeaderCard(
                                state = state,
                                onToggleBiometric = viewModel::toggleBiometricSetting,
                                onImportVideos = {
                                    vaultVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                },
                                onChangePin = { showChangePinDialog = true }
                            )
                        }
                        item {
                            EncryptedZipShareToolCard {
                                galleryZipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            }
                        }
                        if (state.vaultItems.isEmpty()) {
                            item { VaultEmptyCard() }
                        } else {
                            items(state.vaultItems, key = { it.id }) { item ->
                                VaultItemCard(
                                    item = item,
                                    onPlay = { viewModel.openVaultItemForSecurePlayback(item) },
                                    onShareEncryptedZip = {
                                        zipTargetVaultItem = item
                                        zipTargetGalleryUri = null
                                        zipPasswordInput = ""
                                    },
                                    onRestore = { viewModel.restoreVaultItem(item) },
                                    onDelete = { deleteConfirmItem = item }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChangePinDialog) {
        ChangeVaultPinDialog(
            onDismiss = { showChangePinDialog = false },
            onSave = { newPin, confirm ->
                viewModel.setupOrUpdatePin(newPin, confirm)
                showChangePinDialog = false
            }
        )
    }

    if (zipTargetVaultItem != null || zipTargetGalleryUri != null) {
        EncryptedZipPasswordDialog(
            password = zipPasswordInput,
            onPasswordChange = { zipPasswordInput = it },
            alsoSaveDownloads = zipAlsoSaveDownloads,
            onAlsoSaveChange = { zipAlsoSaveDownloads = it },
            onDismiss = {
                zipTargetVaultItem = null
                zipTargetGalleryUri = null
            },
            onConfirm = {
                val vItem = zipTargetVaultItem
                val gUri = zipTargetGalleryUri
                val pass = zipPasswordInput
                val saveDl = zipAlsoSaveDownloads
                zipTargetVaultItem = null
                zipTargetGalleryUri = null
                if (vItem != null) {
                    viewModel.shareVaultItemAsEncryptedZip(vItem, pass, saveDl)
                } else if (gUri != null) {
                    viewModel.shareGalleryVideoAsEncryptedZip(gUri, pass, saveDl)
                }
            }
        )
    }

    deleteConfirmItem?.let { item ->
        DeleteVaultItemDialog(
            displayName = item.displayName,
            onDismiss = { deleteConfirmItem = null },
            onConfirmDelete = {
                viewModel.deleteVaultItem(item)
                deleteConfirmItem = null
            }
        )
    }
}
