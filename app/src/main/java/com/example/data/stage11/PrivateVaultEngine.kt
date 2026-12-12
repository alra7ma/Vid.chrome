package com.example.data.stage11

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.local.db.VaultItemDao
import com.example.data.local.db.VaultItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class BiometricAvailability(val labelAr: String, val isAvailable: Boolean) {
    AVAILABLE("البصمة / المصادقة الحيوية مفعّلة وجاهزة", true),
    NONE_ENROLLED("لم يتم تسجيل بصمة أو قفل حيوي على الجهاز", false),
    UNAVAILABLE("المصادقة الحيوية غير متاحة على هذا الجهاز", false)
}

data class VaultPinHashResult(
    val saltBase64: String,
    val hashBase64: String
)

class PrivateVaultEngine(
    private val context: Context,
    private val vaultItemDao: VaultItemDao
) {
    private val appContext = context.applicationContext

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
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        prompt.authenticate(info)
    }

    fun hashPin(pin: String, existingSaltBase64: String? = null): VaultPinHashResult {
        val cleanPin = pin.trim()
        require(cleanPin.length >= 4) { "يجب أن يتكون رمز القفل من 4 أرقام على الأقل" }
        val salt = if (!existingSaltBase64.isNullOrBlank()) {
            Base64.decode(existingSaltBase64, Base64.NO_WRAP)
        } else {
            ByteArray(16).also { SecureRandom().nextBytes(it) }
        }
        val spec = PBEKeySpec(cleanPin.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return VaultPinHashResult(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            hashBase64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        )
    }

    fun verifyPin(pin: String, saltBase64: String, expectedHashBase64: String): Boolean {
        if (pin.isBlank() || saltBase64.isBlank() || expectedHashBase64.isBlank()) return false
        return runCatching {
            val computed = hashPin(pin, saltBase64)
            val a = Base64.decode(computed.hashBase64, Base64.NO_WRAP)
            val b = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            MessageDigest.isEqual(a, b)
        }.getOrDefault(false)
    }

    suspend fun importVideoUriToVault(
        sourceUri: Uri,
        displayNameOverride: String? = null
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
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

            val plainSizeBytes: Long = resolver.openInputStream(sourceUri)?.use { input ->
                encryptStreamChunked(input, destFile)
            } ?: error("تعذر قراءة ملف الفيديو المختار")

            val entity = VaultItemEntity(
                displayName = resolvedName,
                encryptedFileName = encFileName,
                originalMimeType = mimeType,
                sizeBytes = plainSizeBytes,
                durationMs = durationMs
            )
            val rowId = vaultItemDao.insert(entity)
            entity.copy(id = rowId)
        }
    }

    suspend fun importFileToVault(
        sourceFile: File,
        displayNameOverride: String? = null
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists() && sourceFile.isFile) { "الملف المصدر غير موجود" }
            val vaultDir = getVaultDir()
            val resolvedName = sanitizeFileName(displayNameOverride ?: sourceFile.name)
            val encFileName = "vault_${UUID.randomUUID().toString().replace("-", "")}.vhv"
            val destFile = resolveConfinedFile(vaultDir, encFileName)
            val plainSizeBytes = FileInputStream(sourceFile).use { input ->
                encryptStreamChunked(input, destFile)
            }
            val entity = VaultItemEntity(
                displayName = resolvedName,
                encryptedFileName = encFileName,
                originalMimeType = "video/mp4",
                sizeBytes = plainSizeBytes,
                durationMs = 0L
            )
            val rowId = vaultItemDao.insert(entity)
            entity.copy(id = rowId)
        }
    }

    suspend fun decryptToTempPlaybackFile(item: VaultItemEntity): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val vaultDir = getVaultDir()
                val encFile = resolveConfinedFile(vaultDir, item.encryptedFileName)
                require(encFile.exists()) { "الملف المشفر غير موجود داخل الخزنة" }

                val tempDir = getTempPlaybackDir()
                val baseName = sanitizeFileName(item.displayName).ifBlank { "vault_video.mp4" }
                val safeName = if (baseName.endsWith(".mp4", true)) baseName else "$baseName.mp4"
                val outFile = resolveConfinedFile(tempDir, "tmp_${item.id}_$safeName")
                decryptStreamChunked(encFile, outFile)
                outFile
            }
        }

    suspend fun restoreVaultItemToGallery(
        item: VaultItemEntity,
        deleteFromVaultAfterRestore: Boolean = true
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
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
            runCatching {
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

    private fun encryptStreamChunked(input: InputStream, destFile: File): Long {
        val key = getOrCreateMasterSecretKey()
        val buffer = ByteArray(CHUNK_SIZE_BYTES)
        var totalPlainBytes = 0L
        DataOutputStream(FileOutputStream(destFile).buffered()).use { out ->
            out.write(FILE_MAGIC)
            out.writeInt(CHUNK_SIZE_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                totalPlainBytes += read
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val encrypted = cipher.doFinal(buffer, 0, read)
                out.writeInt(iv.size)
                out.write(iv)
                out.writeInt(encrypted.size)
                out.write(encrypted)
            }
            out.writeInt(-1) // EOF marker
        }
        return totalPlainBytes
    }

    private fun decryptStreamChunked(encFile: File, destFile: File) {
        val key = getOrCreateMasterSecretKey()
        DataInputStream(FileInputStream(encFile).buffered()).use { input ->
            val magic = ByteArray(FILE_MAGIC.size)
            input.readFully(magic)
            require(magic.contentEquals(FILE_MAGIC)) { "صيغة ملف الخزنة غير صالحة" }
            input.readInt() // chunk size hint

            FileOutputStream(destFile).buffered().use { out ->
                while (true) {
                    val ivLen = input.readInt()
                    if (ivLen == -1) break
                    require(ivLen in 8..32) { "طول IV غير صالح" }
                    val iv = ByteArray(ivLen)
                    input.readFully(iv)
                    val encLen = input.readInt()
                    require(encLen in 1..(CHUNK_SIZE_BYTES + 1024)) { "طول كتلة التشفير غير صالح" }
                    val encBytes = ByteArray(encLen)
                    input.readFully(encBytes)

                    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    val plain = cipher.doFinal(encBytes)
                    out.write(plain)
                }
            }
        }
    }

    @Synchronized
    private fun getOrCreateMasterSecretKey(): SecretKey {
        // Primary hardware/OS-backed AndroidKeyStore
        val ksResult = runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return@runCatching existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }
        if (ksResult.isSuccess) return ksResult.getOrThrow()

        // Local JVM / Robolectric fallback when AndroidKeyStore provider is unavailable in unit tests
        val fallbackKeyFile = File(appContext.filesDir, ".vault_local_master_key")
        if (fallbackKeyFile.exists()) {
            val raw = fallbackKeyFile.readBytes()
            if (raw.size == 32) return SecretKeySpec(raw, "AES")
        }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        fallbackKeyFile.writeBytes(bytes)
        return SecretKeySpec(bytes, "AES")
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
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } else {
            val baseDir = File(
                appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir,
                "Vidyohatek/Restored"
            ).apply { mkdirs() }
            val dest = resolveConfinedFile(baseDir, "${System.currentTimeMillis()}_$cleanName")
            sourceFile.copyTo(dest, overwrite = true)
            return Uri.fromFile(dest)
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
        val candidate = File(baseDir, safeLeaf)
        val baseCanonical = baseDir.canonicalFile.toPath()
        val candidateCanonical = candidate.canonicalFile.toPath()
        require(candidateCanonical.startsWith(baseCanonical)) { "مسار غير مسموح خارج مجلد الخزنة" }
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
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "vidyohatek_vault_aes256_master_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val CHUNK_SIZE_BYTES = 64 * 1024
        private const val PBKDF2_ITERATIONS = 12_000
        private val FILE_MAGIC = byteArrayOf('V'.code.toByte(), 'H'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
        private const val ALLOWED_AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
}
