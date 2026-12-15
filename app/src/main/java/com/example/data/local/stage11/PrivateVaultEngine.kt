package com.example.data.local.stage11

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.suspendRunCatching
import com.example.data.local.db.VaultItemDao
import com.example.data.local.db.VaultItemEntity
import com.example.data.model.BiometricAvailability
import com.example.data.model.VaultPinHashResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

class PrivateVaultEngine(
    private val context: Context,
    private val vaultItemDao: VaultItemDao
) {
    private val appContext = context.applicationContext
    private val cryptoHelper = VaultCryptoAndPinHelper(appContext)

    fun getVaultDir(): File {
        val dir = File(appContext.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        ensureNoMediaFile(dir)
        return dir
    }

    fun getTempPlaybackDir(): File {
        val dir = File(appContext.cacheDir, TEMP_PLAYBACK_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        ensureNoMediaFile(dir)
        return dir
    }

    fun ensureNoMediaFile(dir: File): File {
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
        return nomedia
    }

    fun hasNoMediaProtection(): Boolean {
        val vaultDir = getVaultDir()
        return File(vaultDir, ".nomedia").exists()
    }

    fun checkBiometricAvailability(): BiometricAvailability {
        val manager = BiometricManager.from(appContext)
        return when (manager.canAuthenticate(ALLOWED_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }
    }

    fun authenticateWithBiometric(
        activity: FragmentActivity,
        title: String = "فتح الخزنة الخاصة",
        subtitle: String = "تحقق بالبصمة أو قفل الجهاز للوصول إلى الفيديوهات المحمية",
        negativeButtonText: String = "استخدام رمز PIN",
        onAuthenticated: () -> Unit,
        onUseFallbackOrError: (String?) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    val msg = if (
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        null
                    } else {
                        errString.toString()
                    }
                    onUseFallbackOrError(msg)
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()
        prompt.authenticate(info)
    }

    fun hashPin(pin: String, existingSaltBase64: String? = null): VaultPinHashResult =
        cryptoHelper.hashPin(pin, existingSaltBase64)

    fun verifyPin(pin: String, saltBase64: String, expectedHashBase64: String): Boolean =
        cryptoHelper.verifyPin(pin, saltBase64, expectedHashBase64)

    suspend fun importVideoUriToVault(
        sourceUri: Uri,
        displayNameOverride: String? = null
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val vaultDir = getVaultDir()
            val resolver = appContext.contentResolver
            val resolvedName = sanitizeFileName(
                displayNameOverride
                    ?: queryDisplayName(sourceUri)
                    ?: "video_${System.currentTimeMillis()}.mp4"
            )
            val mimeType = resolver.getType(sourceUri) ?: "video/mp4"
            val durationMs = queryDurationMs(sourceUri)
            val encFileName = "vault_${UUID.randomUUID().toString().replace("-", "")}.vhv"
            val destFile = resolveConfinedFile(vaultDir, encFileName)

            val plainSizeBytes: Long = try {
                resolver.openInputStream(sourceUri)?.use { input ->
                    cryptoHelper.encryptStreamChunked(input, destFile)
                } ?: error("تعذر قراءة ملف الفيديو المختار")
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }

            val entity = VaultItemEntity(
                displayName = resolvedName,
                encryptedFileName = encFileName,
                originalMimeType = mimeType,
                sizeBytes = plainSizeBytes,
                durationMs = durationMs
            )
            val rowId = try {
                vaultItemDao.insert(entity)
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }
            entity.copy(id = rowId)
        }
    }

    suspend fun importFileToVault(
        sourceFile: File,
        displayNameOverride: String? = null
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "الملف المصدر غير موجود" }
            val vaultDir = getVaultDir()
            val resolvedName = sanitizeFileName(displayNameOverride ?: sourceFile.name)
            val encFileName = "vault_${UUID.randomUUID().toString().replace("-", "")}.vhv"
            val destFile = resolveConfinedFile(vaultDir, encFileName)
            val plainSizeBytes = try {
                FileInputStream(sourceFile).use { input ->
                    cryptoHelper.encryptStreamChunked(input, destFile)
                }
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }
            val entity = VaultItemEntity(
                displayName = resolvedName,
                encryptedFileName = encFileName,
                originalMimeType = "video/mp4",
                sizeBytes = plainSizeBytes,
                durationMs = 0L
            )
            val rowId = try {
                vaultItemDao.insert(entity)
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }
            entity.copy(id = rowId)
        }
    }

    suspend fun decryptToTempPlaybackFile(item: VaultItemEntity): Result<File> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val vaultDir = getVaultDir()
                val encFile = resolveConfinedFile(vaultDir, item.encryptedFileName)
                require(encFile.exists()) { "الملف المشفر غير موجود داخل الخزنة" }

                val tempDir = getTempPlaybackDir()
                val baseName = sanitizeFileName(item.displayName).ifBlank { "vault_video.mp4" }
                val safeName = if (baseName.endsWith(".mp4", true)) baseName else "$baseName.mp4"
                val outFile = resolveConfinedFile(tempDir, "tmp_${item.id}_$safeName")
                cryptoHelper.decryptStreamChunked(encFile, outFile)
                outFile
            }
        }

    suspend fun restoreVaultItemToGallery(
        item: VaultItemEntity,
        deleteFromVaultAfterRestore: Boolean = true
    ): Result<Uri> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val decryptedFile = decryptToTempPlaybackFile(item).getOrThrow()
            try {
                val restoredUri = writeRestoredVideoToGallery(
                    sourceFile = decryptedFile,
                    displayName = sanitizeFileName(item.displayName),
                    mimeType = item.originalMimeType.ifBlank { "video/mp4" }
                )
                if (deleteFromVaultAfterRestore) {
                    val encFile = resolveConfinedFile(getVaultDir(), item.encryptedFileName)
                    if (encFile.exists()) encFile.delete()
                    vaultItemDao.deleteById(item.id)
                }
                restoredUri
            } finally {
                runCatching { decryptedFile.delete() }
            }
        }
    }

    suspend fun deleteVaultItemPermanently(item: VaultItemEntity): Result<Unit> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val encFile = resolveConfinedFile(getVaultDir(), item.encryptedFileName)
                if (encFile.exists()) encFile.delete()
                vaultItemDao.deleteById(item.id)
            }
        }

    fun wipeTempPlaybackCache(): Int {
        val tempDir = getTempPlaybackDir()
        var deleted = 0
        tempDir.listFiles()?.forEach { file ->
            if (file.name != ".nomedia" && file.delete()) {
                deleted++
            }
        }
        return deleted
    }

    fun totalVaultDiskBytes(): Long {
        val vaultDir = getVaultDir()
        return vaultDir.listFiles()
            ?.filter { it.isFile && it.name != ".nomedia" }
            ?.sumOf { it.length() }
            ?: 0L
    }

    private fun writeRestoredVideoToGallery(
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri {
        val cleanName = if (displayName.contains('.')) displayName else "$displayName.mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, cleanName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/Restored")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("تعذر إنشاء سجل الاستعادة في المعرض")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                } ?: error("تعذر فتح مخرج المعرض")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        } else {
            val extMovies = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            val baseDir = if (extMovies != null) {
                File(extMovies, "Vidyohatek/Restored")
            } else {
                File(appContext.filesDir, "exports/Restored")
            }.apply { mkdirs() }
            val dest = resolveConfinedFile(baseDir, "${System.currentTimeMillis()}_$cleanName")
            sourceFile.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(appContext, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            return FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", dest)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun queryDurationMs(uri: Uri): Long {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                retriever.release()
            }
        }.getOrDefault(0L)
    }

    private fun resolveConfinedFile(baseDir: File, untrustedName: String): File {
        val safeLeaf = File(untrustedName).name
        val candidate = File(baseDir, safeLeaf).canonicalFile
        require(MediaCodecCompatUtils.isCanonicalChildOf(candidate, baseDir)) {
            "مسار غير مسموح خارج مجلد الخزنة"
        }
        return candidate
    }

    private fun sanitizeFileName(raw: String): String {
        val leaf = File(raw).name.trim()
        val cleaned = leaf.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
        return cleaned.ifBlank { "vault_video.mp4" }.take(96)
    }

    companion object {
        private const val VAULT_DIR_NAME = "private_vault"
        private const val TEMP_PLAYBACK_DIR_NAME = "vault_playback"
        private const val ALLOWED_AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
}
