package com.example.data.local.stage9

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.core.util.suspendRunCatching
import com.example.data.local.stage8.LosslessVideoToolsEngine
import com.example.data.model.LosslessOperationOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal class SocialPublishKitOps(
    private val context: Context,
    private val losslessTools: LosslessVideoToolsEngine
) {

    suspend fun generateSocialPublishKit(
        kitTitle: String,
        videoUriString: String,
        coverBitmap: Bitmap?,
        chaptersText: String,
        srtText: String,
        saveFolderUri: String = ""
    ): Result<LosslessOperationOutput> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val safeTitle = kitTitle.trim().replace(Regex("""[^\w\u0600-\u06FF_-]+"""), "_").ifBlank { "PublishKit" }
            val folderName = "${safeTitle}_${System.currentTimeMillis() % 100000}"

            val cleanChapters = chaptersText.trim().ifBlank {
                "00:00 المقدمة\n00:15 النقطة الرئيسية\n00:45 الخلاصة"
            }
            val cleanSrt = srtText.trim().ifBlank {
                "1\n00:00:00,000 --> 00:00:04,000\n$kitTitle\n"
            }

            val exportedUris = mutableListOf<String>()
            val exportedNames = mutableListOf<String>()
            var totalBytes = 0L

            if (saveFolderUri.isNotBlank()) {
                val rootTree = DocumentFile.fromTreeUri(context, Uri.parse(saveFolderUri))
                    ?: throw IllegalStateException("تعذر الوصول للمجلد المحدد")
                val kitDir = rootTree.createDirectory(folderName)
                    ?: throw IllegalStateException("تعذر إنشاء مجلد حزمة النشر")

                kitDir.createFile("video/mp4", "$safeTitle.mp4")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        context.contentResolver.openInputStream(Uri.parse(videoUriString))?.use { inp ->
                            totalBytes += inp.copyTo(out)
                        }
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "$safeTitle.mp4"
                }

                if (coverBitmap != null) {
                    kitDir.createFile("image/png", "${safeTitle}_Cover.png")?.let { f ->
                        context.contentResolver.openOutputStream(f.uri)?.use { out ->
                            coverBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        }
                        exportedUris += f.uri.toString()
                        exportedNames += "${safeTitle}_Cover.png"
                    }
                }

                kitDir.createFile("text/plain", "${safeTitle}_Chapters.txt")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        out.write(cleanChapters.toByteArray(Charsets.UTF_8))
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "${safeTitle}_Chapters.txt"
                }

                kitDir.createFile("application/x-subrip", "$safeTitle.srt")?.let { f ->
                    context.contentResolver.openOutputStream(f.uri)?.use { out ->
                        out.write(cleanSrt.toByteArray(Charsets.UTF_8))
                    }
                    exportedUris += f.uri.toString()
                    exportedNames += "$safeTitle.srt"
                }

                LosslessOperationOutput(
                    outputUris = exportedUris,
                    outputNames = exportedNames,
                    totalOutputBytes = totalBytes,
                    note = "تم تصدير حزمة النشر الكاملة داخل مجلد: $folderName"
                )
            } else {
                val relSub = "${Environment.DIRECTORY_DOCUMENTS}/Vidyohatek/PublishKits/$folderName"
                saveTextToMediaStore(relSub, "${safeTitle}_Chapters.txt", "text/plain", cleanChapters)?.let {
                    exportedUris += it; exportedNames += "${safeTitle}_Chapters.txt"
                }
                saveTextToMediaStore(relSub, "$safeTitle.srt", "text/plain", cleanSrt)?.let {
                    exportedUris += it; exportedNames += "$safeTitle.srt"
                }
                if (coverBitmap != null) {
                    saveCoverPng(relSub, "${safeTitle}_Cover.png", coverBitmap)?.let {
                        exportedUris += it; exportedNames += "${safeTitle}_Cover.png"
                    }
                }
                saveVideoToDocumentsOrMovies("$safeTitle.mp4", videoUriString)?.let { (uri, bytes) ->
                    exportedUris += uri; exportedNames += "$safeTitle.mp4"; totalBytes += bytes
                }

                LosslessOperationOutput(
                    outputUris = exportedUris,
                    outputNames = exportedNames,
                    totalOutputBytes = totalBytes,
                    note = "تم حفظ حزمة النشر الكاملة في Documents/Vidyohatek/PublishKits/$folderName (${exportedNames.size} ملفات)"
                )
            }
        }
    }

    private fun saveTextToMediaStore(relPath: String, name: String, mime: String, text: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), relPath.substringAfter("Documents/")).apply { mkdirs() }
            val f = File(dir, name).apply { writeText(text) }
            Uri.fromFile(f).toString()
        }
    }

    private fun saveCoverPng(relPath: String, name: String, bmp: Bitmap): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vidyohatek/PublishKits")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            uri.toString()
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), relPath.substringAfter("Documents/")).apply { mkdirs() }
            val f = File(dir, name)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(f).toString()
        }
    }

    private fun saveVideoToDocumentsOrMovies(name: String, srcUri: String): Pair<String, Long>? {
        val temp = File(context.cacheDir, "kit_$name")
        var copied = 0L
        context.contentResolver.openInputStream(Uri.parse(srcUri))?.use { inp ->
            temp.outputStream().use { out -> copied = inp.copyTo(out) }
        }
        val uri = losslessTools.saveVideoOrContainerToStorage(temp, name, "video/mp4", "")
        temp.delete()
        return uri?.let { it to copied }
    }
}
