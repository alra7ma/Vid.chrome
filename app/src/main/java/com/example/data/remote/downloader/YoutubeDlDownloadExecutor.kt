package com.example.data.remote.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.prefs.UserSettings
import com.example.data.model.DownloadMode
import com.example.data.model.DownloadRequestSpec
import com.example.data.model.ExecutedDownloadOutput
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.Locale

internal class YoutubeDlDownloadExecutor(
    private val context: Context,
    private val networkClientProvider: NetworkClientProvider,
    private val hlsDashMuxerEngine: HlsDashMuxerEngine,
    private val parser: YoutubeDlInspectionParser
) {
    suspend fun executeLiveRecord(
        resolvedUrl: String,
        workDir: File,
        templatedBase: String,
        spec: DownloadRequestSpec,
        settings: UserSettings,
        targetFolderName: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): ExecutedDownloadOutput {
        val outMp4 = File(workDir, "$templatedBase.mp4")
        val recResult = hlsDashMuxerEngine.recordLiveStreamToMp4(
            streamUrl = resolvedUrl,
            outputMp4 = outMp4,
            maxDurationSec = spec.liveDurationLimitSec,
            settings = settings,
            extraReferer = spec.customReferer,
            cookieHeader = spec.cookieHeader,
            isStopped = isCancelled,
            onTick = { elapsedSec, capturedBytes ->
                val pct = ((elapsedSec * 100) / spec.liveDurationLimitSec.coerceAtLeast(1)).coerceIn(1, 99)
                val mb = String.format(Locale.US, "%.2f MB", capturedBytes / 1_048_576.0)
                onProgress(pct, capturedBytes, 0L, mb, "${elapsedSec}s")
            }
        ).getOrThrow()
        val uri = saveOutputFile(recResult, outMp4.name, "video/mp4", false, targetFolderName, settings)
            ?: throw IllegalStateException("فشل حفظ تسجيل البث المباشر")
        return ExecutedDownloadOutput(
            primaryLocalUri = uri,
            totalBytes = recResult.length(),
            finalFileName = outMp4.name
        )
    }

    suspend fun executeDirectByteRange(
        resolvedUrl: String,
        templatedBase: String,
        spec: DownloadRequestSpec,
        settings: UserSettings,
        targetFolderName: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): ExecutedDownloadOutput {
        val lowerUrl = resolvedUrl.lowercase(Locale.ROOT)
        val ext = lowerUrl.substringBefore('?').substringAfterLast('.', "mp4")
        val resumeDir = File(context.filesDir, "dl_resume").apply { mkdirs() }
        val cacheTarget = File(resumeDir, "$templatedBase.$ext")
        val res = networkClientProvider.downloadWithByteRangeResume(
            url = resolvedUrl,
            targetFile = cacheTarget,
            settings = settings,
            extraReferer = spec.customReferer,
            cookieHeader = spec.cookieHeader,
            isCancelled = isCancelled,
            onProgress = { dl, total, bps ->
                val pct = if (total > 0L) ((dl * 100) / total).toInt().coerceIn(0, 99) else 0
                val speed = "${bps / 1024} KB/s"
                val eta = if (bps > 0L && total > dl) "${(total - dl) / bps}s" else ""
                onProgress(pct, dl, total, speed, eta)
            }
        )
        if (!res.success) {
            throw IllegalStateException(res.errorMessage ?: "فشل التحميل المباشر")
        }
        val isAudio = ext in listOf("mp3", "m4a", "opus", "aac", "ogg", "wav")
        val mime = if (isAudio) "audio/$ext" else "video/$ext"
        val uri = saveOutputFile(res.file, res.file.name, mime, isAudio, targetFolderName, settings)
            ?: throw IllegalStateException("فشل حفظ الملف في المعرض")
        res.file.delete()
        return ExecutedDownloadOutput(
            primaryLocalUri = uri,
            totalBytes = res.totalBytes,
            finalFileName = res.file.name
        )
    }

    suspend fun executeDashMux(
        workDir: File,
        templatedBase: String,
        spec: DownloadRequestSpec,
        settings: UserSettings,
        targetFolderName: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): ExecutedDownloadOutput? {
        val parts = spec.selectedFormatId.split("|")
        val vUrl = parts.getOrNull(1).orEmpty()
        val aUrl = parts.getOrNull(2).orEmpty()
        if (vUrl.isBlank() || aUrl.isBlank()) return null

        val vTmp = File(workDir, "dash_v.mp4")
        val aTmp = File(workDir, "dash_a.m4a")
        val outMp4 = File(workDir, "$templatedBase.mp4")
        val vRes = networkClientProvider.downloadWithByteRangeResume(
            url = vUrl,
            targetFile = vTmp,
            settings = settings,
            extraReferer = spec.customReferer,
            cookieHeader = spec.cookieHeader,
            isCancelled = isCancelled,
            onProgress = { dl, total, bps ->
                val pct = if (total > 0) ((dl * 60) / total).toInt() else 30
                onProgress(pct.coerceIn(1, 60), dl, total, "${bps / 1024} KB/s", "")
            }
        )
        if (!vRes.success) throw IllegalStateException(vRes.errorMessage ?: "فشل تنزيل مسار الفيديو")
        val aRes = networkClientProvider.downloadWithByteRangeResume(
            url = aUrl,
            targetFile = aTmp,
            settings = settings,
            extraReferer = spec.customReferer,
            cookieHeader = spec.cookieHeader,
            isCancelled = isCancelled,
            onProgress = { dl, total, bps ->
                val pct = 60 + if (total > 0) ((dl * 30) / total).toInt() else 15
                onProgress(pct.coerceIn(60, 90), vRes.totalBytes + dl, vRes.totalBytes + total, "${bps / 1024} KB/s", "")
            }
        )
        if (!aRes.success) throw IllegalStateException(aRes.errorMessage ?: "فشل تنزيل مسار الصوت")
        onProgress(95, vRes.totalBytes + aRes.totalBytes, vRes.totalBytes + aRes.totalBytes, "MediaMuxer", "دمج")
        val muxOk = hlsDashMuxerEngine.muxDashTracksToMp4(vTmp, aTmp, outMp4)
        if (!muxOk || !outMp4.exists() || outMp4.length() <= 0L) return null

        val uri = saveOutputFile(outMp4, outMp4.name, "video/mp4", false, targetFolderName, settings)
            ?: throw IllegalStateException("تعذر حفظ ملف MP4 المدمج")
        return ExecutedDownloadOutput(
            primaryLocalUri = uri,
            totalBytes = outMp4.length(),
            finalFileName = outMp4.name
        )
    }

    suspend fun executeHlsVod(
        resolvedUrl: String,
        workDir: File,
        templatedBase: String,
        spec: DownloadRequestSpec,
        settings: UserSettings,
        targetFolderName: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): ExecutedDownloadOutput? {
        val outMp4 = File(workDir, "$templatedBase.mp4")
        val hlsRes = hlsDashMuxerEngine.downloadHlsToMp4(
            m3u8Url = resolvedUrl,
            outputMp4 = outMp4,
            settings = settings,
            extraReferer = spec.customReferer,
            cookieHeader = spec.cookieHeader,
            isCancelled = isCancelled,
            onProgress = { pct, bytes -> onProgress(pct, bytes, 0L, "HLS", "") }
        )
        if (hlsRes.isFailure) return null
        val file = hlsRes.getOrThrow()
        val uri = saveOutputFile(file, file.name, "video/mp4", false, targetFolderName, settings)
            ?: throw IllegalStateException("فشل حفظ ملف HLS")
        return ExecutedDownloadOutput(
            primaryLocalUri = uri,
            totalBytes = file.length(),
            finalFileName = file.name
        )
    }

    fun executeYtDlpAndSave(
        resolvedUrl: String,
        workDir: File,
        templatedBase: String,
        spec: DownloadRequestSpec,
        settings: UserSettings,
        targetFolderName: String,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long, speedLabel: String, etaLabel: String) -> Unit
    ): ExecutedDownloadOutput {
        val outPattern = if (spec.splitByChapters) {
            File(workDir, "${templatedBase}_ch%(section_number)02d_%(section_title).40s.%(ext)s").absolutePath
        } else {
            File(workDir, "$templatedBase.%(ext)s").absolutePath
        }

        val req = YoutubeDLRequest(resolvedUrl).apply {
            addOption("-o", outPattern)
            addOption("--no-playlist")
            addOption("--no-mtime")
            parser.applyNetworkOptions(this, settings, spec.cookieHeader, spec.customReferer)

            if (settings.dlSpeedLimitKbps > 0) {
                addOption("-r", "${settings.dlSpeedLimitKbps}K")
            }

            when (spec.mode) {
                DownloadMode.AUDIO_ONLY -> {
                    addOption("-x")
                    addOption("--audio-format", spec.audioFormat.ext)
                    addOption("--audio-quality", "0")
                }
                DownloadMode.EDITOR_READY -> {
                    if (spec.selectedFormatId.isNotBlank() && spec.selectedFormatId != "editor_ready_auto") {
                        addOption("-f", "${spec.selectedFormatId}+bestaudio[acodec^=mp4a]/best[ext=mp4]/best")
                    } else {
                        addOption("-f", "bestvideo[vcodec^=avc1][ext=mp4]+bestaudio[acodec^=mp4a][ext=m4a]/best[vcodec^=avc1][ext=mp4]/best[ext=mp4]/best")
                        addOption("-S", "vcodec:h264,acodec:aac,ext:mp4")
                    }
                    addOption("--merge-output-format", "mp4")
                }
                DownloadMode.BEST_VIDEO -> {
                    if (spec.selectedFormatId.isNotBlank() && spec.selectedFormatId != "best_auto") {
                        addOption("-f", "${spec.selectedFormatId}+bestaudio/best")
                    } else {
                        addOption("-f", "bestvideo+bestaudio/best")
                    }
                    addOption("--merge-output-format", "mp4")
                }
                else -> Unit
            }

            if (spec.clipStartSec != null && spec.clipEndSec != null && spec.clipEndSec > spec.clipStartSec) {
                addOption("--download-sections", "*${spec.clipStartSec}-${spec.clipEndSec}")
                addOption("--force-keyframes-at-cuts")
            }
            if (spec.splitByChapters) {
                addOption("--split-chapters")
            }
            if (spec.downloadAllSubtitles) {
                addOption("--write-subs")
                addOption("--write-auto-subs")
                addOption("--sub-langs", "all")
                addOption("--sub-format", "vtt/srt/best")
            } else if (spec.selectedSubtitleLangs.isNotEmpty()) {
                addOption("--write-subs")
                addOption("--write-auto-subs")
                addOption("--sub-langs", spec.selectedSubtitleLangs.joinToString(","))
                addOption("--sub-format", "vtt/srt/best")
            }
        }

        YoutubeDL.getInstance().execute(req, processId) { progress, etaInSeconds, line ->
            if (isCancelled()) {
                runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
            } else {
                val pct = progress.toInt().coerceIn(0, 99)
                val etaText = if (etaInSeconds > 0L) "${etaInSeconds}s" else ""
                val speedGuess = Regex("""at\s+([0-9.]+\s*[KMG]i?B/s)""").find(line)?.groupValues?.getOrNull(1).orEmpty()
                onProgress(pct, 0L, 0L, speedGuess, etaText)
            }
        }

        if (isCancelled()) throw IllegalStateException("تم إلغاء التحميل")

        val generatedFiles = workDir.listFiles()?.filter { it.isFile && it.length() > 0L } ?: emptyList()
        val subtitleUris = mutableListOf<String>()
        val mediaUris = mutableListOf<String>()
        var totalBytes = 0L
        var primaryName = templatedBase

        generatedFiles.filter { it.extension.equals("vtt", true) || it.extension.equals("srt", true) }
            .forEach { subFile ->
                val finalSrtFile = if (subFile.extension.equals("vtt", true)) {
                    val cleanSrt = SubtitleConverter.convertVttToSrt(subFile.readText(Charsets.UTF_8))
                    val srtDest = File(workDir, "${subFile.nameWithoutExtension}.srt")
                    srtDest.writeText(cleanSrt, Charsets.UTF_8)
                    srtDest
                } else subFile
                if (finalSrtFile.length() > 0L) {
                    saveOutputFile(finalSrtFile, finalSrtFile.name, "application/x-subrip", false, targetFolderName, settings)
                        ?.let { subtitleUris += it }
                }
            }

        val mediaFiles = generatedFiles.filter {
            val ext = it.extension.lowercase(Locale.ROOT)
            ext in listOf("mp4", "mkv", "webm", "mov", "m4a", "mp3", "opus", "aac", "ogg")
        }.sortedBy { it.name }

        if (mediaFiles.isEmpty()) throw IllegalStateException("لم يُنتج المحرك ملف وسائط صالحاً")

        mediaFiles.forEachIndexed { index, file ->
            val ext = file.extension.lowercase(Locale.ROOT)
            val isAudio = ext in listOf("m4a", "mp3", "opus", "aac", "ogg")
            val mime = when (ext) {
                "mp3" -> "audio/mpeg"
                "m4a", "aac" -> "audio/mp4"
                "opus", "ogg" -> "audio/ogg"
                "webm" -> "video/webm"
                "mkv" -> "video/x-matroska"
                else -> "video/mp4"
            }
            totalBytes += file.length()
            if (index == 0) primaryName = file.name
            saveOutputFile(file, file.name, mime, isAudio, targetFolderName, settings)?.let { mediaUris += it }
        }

        if (mediaUris.isEmpty()) throw IllegalStateException("تعذر حفظ الملفات الناتجة في وحدة التخزين")

        onProgress(100, totalBytes, totalBytes, "", "")
        return ExecutedDownloadOutput(
            primaryLocalUri = mediaUris.first(),
            subtitleUris = subtitleUris,
            extraPartUris = mediaUris.drop(1),
            totalBytes = totalBytes,
            finalFileName = primaryName
        )
    }

    fun saveOutputFile(
        sourceFile: File,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
        subFolderName: String,
        settings: UserSettings
    ): String? {
        if (settings.saveFolderUri.isNotBlank()) {
            val savedSaf = runCatching {
                val rootTree = DocumentFile.fromTreeUri(context, Uri.parse(settings.saveFolderUri))
                val targetDir = if (subFolderName.isNotBlank() && rootTree != null) {
                    val safeSub = YoutubeDlEngine.sanitizeFileName(subFolderName)
                    rootTree.findFile(safeSub)?.takeIf { it.isDirectory }
                        ?: rootTree.createDirectory(safeSub)
                        ?: rootTree
                } else rootTree
                val created = targetDir?.createFile(mimeType, fileName)
                if (created != null) {
                    context.contentResolver.openOutputStream(created.uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    created.uri.toString()
                } else null
            }.getOrNull()
            if (savedSaf != null) return savedSaf
        }

        val isSubtitle = mimeType.contains("subrip", true) || fileName.endsWith(".srt", true)
        val subPathSuffix = if (subFolderName.isNotBlank()) "/${YoutubeDlEngine.sanitizeFileName(subFolderName)}" else ""

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, baseDir) = when {
                isSubtitle -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/Vidyohatek/Subtitles$subPathSuffix"
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/Vidyohatek$subPathSuffix"
                else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Vidyohatek$subPathSuffix"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, baseDir)
            }
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            uri.toString()
        } else {
            val legacyRoot = when {
                isSubtitle -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                isAudio -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            }
            val dir = File(legacyRoot, "Vidyohatek$subPathSuffix").apply { mkdirs() }
            val dest = File(dir, fileName)
            sourceFile.copyTo(dest, overwrite = true)
            Uri.fromFile(dest).toString()
        }
    }
}
