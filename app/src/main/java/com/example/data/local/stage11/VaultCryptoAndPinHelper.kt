package com.example.data.local.stage11

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.VaultPinHashResult
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class VaultCryptoAndPinHelper(context: Context) {
    private val appContext = context.applicationContext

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

    fun encryptStreamChunked(input: InputStream, destFile: File): Long {
        val key = getOrCreateMasterSecretKey()
        val buffer = ByteArray(CHUNK_SIZE_BYTES)
        var totalPlainBytes = 0L
        var chunkIndex = 0L
        DataOutputStream(FileOutputStream(destFile).buffered()).use { out ->
            out.write(FILE_MAGIC_V2)
            out.writeInt(CHUNK_SIZE_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                totalPlainBytes += read
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                cipher.updateAAD(buildChunkAad(chunkIndex++, isEof = false))
                val iv = cipher.iv
                val encrypted = cipher.doFinal(buffer, 0, read)
                out.writeInt(iv.size)
                out.write(iv)
                out.writeInt(encrypted.size)
                out.write(encrypted)
            }
            // Write authenticated EOF sentinel binding final chunk count and exact plaintext byte size
            val eofCipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            eofCipher.init(Cipher.ENCRYPT_MODE, key)
            eofCipher.updateAAD(buildChunkAad(chunkIndex, isEof = true))
            val eofPayload = ByteBuffer.allocate(8).putLong(totalPlainBytes).array()
            val eofEnc = eofCipher.doFinal(eofPayload)
            out.writeInt(-2)
            out.writeInt(eofCipher.iv.size)
            out.write(eofCipher.iv)
            out.writeInt(eofEnc.size)
            out.write(eofEnc)
        }
        return totalPlainBytes
    }

    fun decryptStreamChunked(encFile: File, destFile: File) {
        val key = getOrCreateMasterSecretKey()
        DataInputStream(FileInputStream(encFile).buffered()).use { input ->
            val magic = ByteArray(FILE_MAGIC_V2.size)
            input.readFully(magic)
            val isV2 = magic.contentEquals(FILE_MAGIC_V2)
            val isV1 = magic.contentEquals(FILE_MAGIC_V1)
            require(isV2 || isV1) { "صيغة ملف الخزنة غير صالحة" }
            input.readInt()

            var chunkIndex = 0L
            var actualPlainBytes = 0L
            var sawEofSentinel = false

            FileOutputStream(destFile).buffered().use { out ->
                while (true) {
                    val ivLen = input.readInt()
                    if (ivLen == -1) {
                        require(isV1) { "علامة نهاية ملف غير صالحة" }
                        sawEofSentinel = true
                        break
                    }
                    if (ivLen == -2) {
                        require(isV2) { "علامة نهاية ملف غير صالحة" }
                        val eofIvLen = input.readInt()
                        require(eofIvLen in 8..32) { "طول IV غير صالح" }
                        val eofIv = ByteArray(eofIvLen)
                        input.readFully(eofIv)
                        val eofEncLen = input.readInt()
                        require(eofEncLen in 1..256) { "طول نهاية الملف غير صالح" }
                        val eofEnc = ByteArray(eofEncLen)
                        input.readFully(eofEnc)

                        val eofCipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                        eofCipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, eofIv))
                        eofCipher.updateAAD(buildChunkAad(chunkIndex, isEof = true))
                        val expectedTotalBytes = ByteBuffer.wrap(eofCipher.doFinal(eofEnc)).long
                        require(expectedTotalBytes == actualPlainBytes) { "تم اكتشاف تلف أو اقتطاع في ملف الخزنة" }
                        sawEofSentinel = true
                        break
                    }
                    require(ivLen in 8..32) { "طول IV غير صالح" }
                    val iv = ByteArray(ivLen)
                    input.readFully(iv)
                    val encLen = input.readInt()
                    require(encLen in 1..(CHUNK_SIZE_BYTES + 1024)) { "طول كتلة التشفير غير صالح" }
                    val encBytes = ByteArray(encLen)
                    input.readFully(encBytes)

                    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    if (isV2) {
                        cipher.updateAAD(buildChunkAad(chunkIndex++, isEof = false))
                    }
                    val plain = cipher.doFinal(encBytes)
                    actualPlainBytes += plain.size
                    out.write(plain)
                }
            }
            require(sawEofSentinel) { "نهاية ملف الخزنة مفقودة" }
        }
    }

    private fun buildChunkAad(chunkIndex: Long, isEof: Boolean): ByteArray {
        return ByteBuffer.allocate(9)
            .putLong(chunkIndex)
            .put(if (isEof) 1.toByte() else 0.toByte())
            .array()
    }

    @Synchronized
    private fun getOrCreateMasterSecretKey(): SecretKey {
        // Delete any legacy plaintext key file if present on disk
        runCatching {
            val legacyKeyFile = File(appContext.filesDir, ".vault_local_master_key")
            if (legacyKeyFile.exists()) legacyKeyFile.delete()
        }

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

        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return robolectricEphemeralKey ?: ByteArray(32).also {
                SecureRandom().nextBytes(it)
            }.let { SecretKeySpec(it, "AES") }.also { robolectricEphemeralKey = it }
        }

        throw IllegalStateException(
            "تعذر الوصول إلى AndroidKeyStore لتأمين مفتاح الخزنة",
            ksResult.exceptionOrNull()
        )
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "vidyohatek_vault_aes256_master_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val CHUNK_SIZE_BYTES = 64 * 1024
        private const val PBKDF2_ITERATIONS = 210_000
        private val FILE_MAGIC_V1 = byteArrayOf('V'.code.toByte(), 'H'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
        private val FILE_MAGIC_V2 = byteArrayOf('V'.code.toByte(), 'H'.code.toByte(), 'V'.code.toByte(), '2'.code.toByte())

        @Volatile
        private var robolectricEphemeralKey: SecretKey? = null
    }
}
