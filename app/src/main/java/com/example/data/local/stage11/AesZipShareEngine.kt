package com.example.data.local.stage11

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.core.util.MediaCodecCompatUtils
import com.example.core.util.suspendRunCatching
import com.example.data.local.db.VaultItemEntity
import com.example.data.model.EncryptedZipOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File

class AesZipShareEngine(
    private val context: Context,
    private val vaultEngine: PrivateVaultEngine
) {
    private val appContext = context.applicationContext

    fun getEncryptedZipCacheDir(): File {
        val dir = File(appContext.cacheDir, "encrypted_zips")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun createPasswordProtectedZipFromUris(
        sourceUris: List<Uri>,
        password: String,
        archiveBaseName: String = "Vidyohatek_Protected_${System.currentTimeMillis()}",
        alsoSaveToDownloads: Boolean = true
    ): Result<EncryptedZipOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(sourceUris.isNotEmpty()) { "اختر فيديو واحداً على الأقل" }
            require(password.length >= 4) { "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل" }

            val stagingDir = File(appContext.cacheDir, "zip_staging_${System.currentTimeMillis()}").apply { mkdirs() }
            val stagedFiles = mutableListOf<File>()
            try {
                sourceUris.forEachIndexed { idx, uri ->
                    val name = sanitizeFileName(queryDisplayName(uri) ?: "video_${idx + 1}.mp4")
                    val target = resolveConfinedFile(stagingDir, "${idx + 1}_$name")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("تعذر قراءة الملف المختار")
                    stagedFiles.add(target)
                }
                packageFilesAsAes256Zip(
                    files = stagedFiles,
                    password = password,
                    archiveBaseName = archiveBaseName,
                    alsoSaveToDownloads = alsoSaveToDownloads
                )
            } finally {
                stagingDir.deleteRecursively()
            }
        }
    }

    suspend fun createPasswordProtectedZipFromVaultItem(
        item: VaultItemEntity,
        password: String,
        alsoSaveToDownloads: Boolean = false
    ): Result<EncryptedZipOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(password.length >= 4) { "كلمة المرور يجب أن تكون 4 أحرف/أرقام على الأقل" }
            val tempDecrypted = vaultEngine.decryptToTempPlaybackFile(item).getOrThrow()
            try {
                val baseName = sanitizeFileName(item.displayName).substringBeforeLast('.')
                packageFilesAsAes256Zip(
                    files = listOf(tempDecrypted),
                    password = password,
                    archiveBaseName = "Vault_${baseName}_${System.currentTimeMillis()}",
                    alsoSaveToDownloads = alsoSaveToDownloads
                )
            } finally {
                runCatching { tempDecrypted.delete() }
            }
        }
    }

    suspend fun createPasswordProtectedZipFromFiles(
        files: List<File>,
        password: String,
        archiveBaseName: String = "Vidyohatek_AES256_${System.currentTimeMillis()}",
        alsoSaveToDownloads: Boolean = false
    ): Result<EncryptedZipOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            require(files.isNotEmpty()) { "لا توجد ملفات للتغليف" }
            require(password.length >= 4) { "كلمة المرور قصيرة جداً" }
            packageFilesAsAes256Zip(files, password, archiveBaseName, alsoSaveToDownloads)
        }
    }

    fun verifyAndExtractEncryptedZip(
        zipFile: File,
        password: String,
        outputDir: File
    ): Result<List<File>> = runCatching {
        if (!outputDir.exists()) outputDir.mkdirs()
        val zf = ZipFile(zipFile, password.toCharArray())
        val headers = zf.fileHeaders
        var totalExtractedBytes = 0L
        val extractedFiles = mutableListOf<File>()
        val buffer = ByteArray(16 * 1024)

        try {
            headers.forEach { header ->
                val rawName = header.fileName.replace('\\', '/')
                require(
                    rawName.isNotBlank() &&
                        !rawName.startsWith("/") &&
                        !rawName.contains("..")
                ) {
                    "مسار إدخال غير مسموح داخل الأرشيف"
                }
                val target = File(outputDir, rawName).canonicalFile
                require(MediaCodecCompatUtils.isCanonicalChildOf(target, outputDir)) {
                    "مسار إدخال غير مسموح داخل الأرشيف"
                }
                if (header.isDirectory) {
                    target.mkdirs()
                    return@forEach
                }
                target.parentFile?.mkdirs()
                zf.getInputStream(header).use { input ->
                    target.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalExtractedBytes += read
                            require(totalExtractedBytes <= MAX_ZIP_EXTRACT_BYTES) {
                                "حجم الأرشيف المفكوك يتجاوز الحد الآمن المسموح"
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                extractedFiles.add(target)
            }
        } catch (t: Throwable) {
            extractedFiles.forEach { runCatching { it.delete() } }
            throw t
        }
        extractedFiles
    }

    fun buildShareIntent(shareUri: Uri, archiveTitle: String = "ملف فيديو مشفر بكلمة مرور"): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, archiveTitle)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun getFileProviderUri(file: File): Uri {
        return FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
    }

    private fun packageFilesAsAes256Zip(
        files: List<File>,
        password: String,
        archiveBaseName: String,
        alsoSaveToDownloads: Boolean
    ): EncryptedZipOutput {
        val cleanZipName = sanitizeFileName(archiveBaseName).let {
            if (it.endsWith(".zip", true)) it else "$it.zip"
        }
        val outFile = resolveConfinedFile(getEncryptedZipCacheDir(), cleanZipName)
        if (outFile.exists()) outFile.delete()

        val zipFile = ZipFile(outFile, password.toCharArray())
        val params = ZipParameters().apply {
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            compressionMethod = CompressionMethod.STORE
        }
        files.forEach { file ->
            val perFileParams = ZipParameters(params).apply {
                fileNameInZip = sanitizeFileName(file.name)
            }
            zipFile.addFile(file, perFileParams)
        }

        val shareUri = getFileProviderUri(outFile)
        val downloadsUri = if (alsoSaveToDownloads) saveZipToDownloads(outFile, cleanZipName) else null
        return EncryptedZipOutput(
            zipFile = outFile,
            shareUri = shareUri,
            savedDownloadsUri = downloadsUri,
            entryCount = files.size,
            zipSizeBytes = outFile.length()
        )
    }

    private fun saveZipToDownloads(sourceZip: File, zipName: String): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, zipName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek/EncryptedZips")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = appContext.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceZip.inputStream().use { it.copyTo(out) }
                    } ?: error("تعذر فتح مخرج التنزيلات")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    uri
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                val extDownloads = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                val dir = if (extDownloads != null) {
                    File(extDownloads, "Vidyohatek/EncryptedZips")
                } else {
                    File(appContext.filesDir, "exports/EncryptedZips")
                }.apply { mkdirs() }
                val dest = resolveConfinedFile(dir, zipName)
                sourceZip.copyTo(dest, overwrite = true)
                getFileProviderUri(dest)
            }
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
    }

    private fun resolveConfinedFile(baseDir: File, name: String): File {
        val candidate = File(baseDir, File(name).name).canonicalFile
        require(MediaCodecCompatUtils.isCanonicalChildOf(candidate, baseDir)) { "مسار غير صالح" }
        return candidate
    }

    private fun sanitizeFileName(raw: String): String {
        val leaf = File(raw).name.trim()
        return leaf.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
            .ifBlank { "encrypted_video" }
            .take(96)
    }

    companion object {
        private const val MAX_ZIP_EXTRACT_BYTES = 512L * 1024L * 1024L
    }
}
