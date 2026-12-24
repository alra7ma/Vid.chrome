package com.example.core.util

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.util.LruCache
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class CacheMetrics(
    val hits: Long,
    val misses: Long,
    val currentKb: Int,
    val maxKb: Int,
    val pooledBitmaps: Int
)

/**
 * Shared byte-bounded LruCache + bounded Bitmap reuse pool for gallery thumbnails,
 * timeline filmstrips, and scrubbed color-lab frames.
 * Automatically trims under Android ComponentCallbacks2 memory pressure.
 */
class ThumbnailBitmapPoolAndCache(
    maxMemoryKb: Int = defaultCacheSizeKb(),
    private val maxPoolBytes: Int = 4 * 1024 * 1024
) {
    private val safeMaxKb = maxMemoryKb.coerceIn(512, 128 * 1024)
    private val poolLock = Any()
    private val reusePool = ArrayDeque<Bitmap>()
    private var currentPoolBytes = 0

    @Volatile private var hitsCount = 0L
    @Volatile private var missesCount = 0L

    private val lruCache = object : LruCache<String, Bitmap>(safeMaxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (evicted && oldValue !== newValue && !oldValue.isRecycled && oldValue.isMutable) {
                offerToPool(oldValue)
            }
        }
    }

    fun get(key: String): Bitmap? {
        val bmp = lruCache.get(key)
        if (bmp != null && !bmp.isRecycled) {
            hitsCount++
            return bmp
        }
        if (bmp != null && bmp.isRecycled) {
            lruCache.remove(key)
        }
        missesCount++
        return null
    }

    fun put(key: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        lruCache.put(key, bitmap)
    }

    fun scaleIntoPooledBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int, recycleSource: Boolean = true): Bitmap {
        val w = targetWidth.coerceAtLeast(1)
        val h = targetHeight.coerceAtLeast(1)
        if (!source.isRecycled && source.width == w && source.height == h && source.config == Bitmap.Config.ARGB_8888) {
            return source
        }
        val dest = acquireMutableBitmap(w, h, Bitmap.Config.ARGB_8888)
        dest.eraseColor(android.graphics.Color.TRANSPARENT)
        val canvas = Canvas(dest)
        canvas.drawBitmap(source, null, Rect(0, 0, w, h), null)
        if (recycleSource && source !== dest && !source.isRecycled) {
            source.recycle()
        }
        return dest
    }

    fun acquireMutableBitmap(width: Int, height: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        synchronized(poolLock) {
            val iter = reusePool.iterator()
            while (iter.hasNext()) {
                val candidate = iter.next()
                if (!candidate.isRecycled &&
                    candidate.isMutable &&
                    candidate.width == w &&
                    candidate.height == h &&
                    candidate.config == config
                ) {
                    iter.remove()
                    currentPoolBytes = (currentPoolBytes - candidate.allocationByteCount).coerceAtLeast(0)
                    return candidate
                }
            }
        }
        return Bitmap.createBitmap(w, h, config)
    }

    fun offerToPool(bitmap: Bitmap) {
        if (bitmap.isRecycled || !bitmap.isMutable) return
        val bytes = bitmap.allocationByteCount
        if (bytes <= 0 || bytes > maxPoolBytes / 2) return
        synchronized(poolLock) {
            if (reusePool.any { it === bitmap }) return
            while (currentPoolBytes + bytes > maxPoolBytes && reusePool.isNotEmpty()) {
                val oldest = reusePool.removeFirst()
                currentPoolBytes = (currentPoolBytes - oldest.allocationByteCount).coerceAtLeast(0)
            }
            reusePool.addLast(bitmap)
            currentPoolBytes += bytes
        }
    }

    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                clearAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                lruCache.trimToSize((safeMaxKb / 2).coerceAtLeast(256))
                clearPool()
            }
        }
    }

    fun clearPool() {
        synchronized(poolLock) {
            reusePool.clear()
            currentPoolBytes = 0
        }
    }

    fun clearAll() {
        lruCache.evictAll()
        clearPool()
    }

    fun metrics(): CacheMetrics {
        val pooled = synchronized(poolLock) { reusePool.size }
        return CacheMetrics(
            hits = hitsCount,
            misses = missesCount,
            currentKb = lruCache.size(),
            maxKb = lruCache.maxSize(),
            pooledBitmaps = pooled
        )
    }

    companion object {
        fun defaultCacheSizeKb(): Int {
            val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
            return (maxMemKb / 8).coerceIn(4096, 65536)
        }

        val shared: ThumbnailBitmapPoolAndCache by lazy { ThumbnailBitmapPoolAndCache() }
    }
}

sealed interface StorageCheckResult {
    val availableBytes: Long
    val requiredBytes: Long

    data class Sufficient(
        override val availableBytes: Long,
        override val requiredBytes: Long
    ) : StorageCheckResult

    data class Insufficient(
        override val availableBytes: Long,
        override val requiredBytes: Long,
        val messageAr: String
    ) : StorageCheckResult
}

/**
 * Pre-flight disk space validator run before heavy media exports, compressions,
 * batch splits, audio transcodes, or WorkManager downloads.
 */
object StoragePreflightGuard {

    fun interface AvailableSpaceProvider {
        fun availableBytes(directory: File): Long
    }

    private val defaultProvider = AvailableSpaceProvider { dir ->
        val existing = generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() }
        if (existing == null) return@AvailableSpaceProvider 0L
        runCatching {
            StatFs(existing.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    fun checkSpace(
        targetDir: File,
        estimatedOutputBytes: Long = 0L,
        minSafetyMarginMb: Int = 48,
        safetyMultiplier: Float = 1.25f,
        provider: AvailableSpaceProvider = defaultProvider
    ): StorageCheckResult {
        val available = provider.availableBytes(targetDir).coerceAtLeast(0L)
        val floorBytes = minSafetyMarginMb.coerceAtLeast(1).toLong() * 1024L * 1024L
        val estimatedWithOverhead = (estimatedOutputBytes.coerceAtLeast(0L) * safetyMultiplier.coerceAtLeast(1f)).toLong()
        val required = maxOf(floorBytes, estimatedWithOverhead)

        if (available >= required) {
            return StorageCheckResult.Sufficient(available, required)
        }
        val availStr = ltrIsolate(FormatUtils.formatBytes(available))
        val reqStr = ltrIsolate(FormatUtils.formatBytes(required))
        val msg = "المساحة التخزينية المتاحة غير كافية: المتاح $availStr، والمطلوب بأمان $reqStr على الأقل. حرّر بعض المساحة ثم أعد المحاولة."
        return StorageCheckResult.Insufficient(available, required, msg)
    }

    fun estimateInputSizeBytes(context: Context, uriString: String): Long {
        if (uriString.isBlank()) return 0L
        return runCatching {
            val uri = Uri.parse(uriString)
            val path = uri.path
            if (uri.scheme == "file" && !path.isNullOrBlank()) {
                File(path).length().coerceAtLeast(0L)
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
            }
        }.getOrDefault(0L)
    }
}

/**
 * Thread-safe debouncer preventing duplicate rapid taps or identical WorkManager enqueue bursts.
 */
class ActionDebouncer(
    private val defaultWindowMs: Long = 900L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lastTimestamps = ConcurrentHashMap<String, Long>()

    fun shouldAllow(key: String, windowMs: Long = defaultWindowMs): Boolean {
        val now = clockMs()
        if (lastTimestamps.size > 128) {
            lastTimestamps.entries.removeIf { now - it.value > 60_000L }
        }
        var allowed = false
        lastTimestamps.compute(key) { _, prev ->
            if (prev == null || (now - prev) >= windowMs) {
                allowed = true
                now
            } else {
                allowed = false
                prev
            }
        }
        return allowed
    }

    fun clear(key: String) {
        lastTimestamps.remove(key)
    }
}

/**
 * Edge-case validators for corrupted/missing media URIs and network connectivity.
 */
object MediaEdgeCaseGuards {

    fun validateReadableMediaUri(context: Context, uriString: String): Result<Uri> {
        val trimmed = uriString.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("لم يتم تحديد أي ملف وسائط للمعالجة"))
        }
        val uri = runCatching { Uri.parse(trimmed) }.getOrElse {
            return Result.failure(IllegalArgumentException("مسار الملف غير صالح"))
        }
        val scheme = uri.scheme.orEmpty().lowercase()
        return when {
            scheme == "file" || scheme.isEmpty() -> {
                val path = uri.path ?: trimmed
                val file = File(path)
                when {
                    !file.exists() -> Result.failure(IllegalStateException("الملف غير موجود أو تم نقله/حذفه من الجهاز"))
                    file.length() <= 0L -> Result.failure(IllegalStateException("الملف فارغ أو تالف (0 بايت)"))
                    !file.canRead() -> Result.failure(IllegalStateException("لا توجد صلاحية لقراءة هذا الملف"))
                    else -> Result.success(Uri.fromFile(file))
                }
            }
            scheme == "content" || scheme == "android.resource" -> {
                val readable = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length != 0L
                    } ?: (context.contentResolver.openInputStream(uri)?.use { true } ?: false)
                }.getOrDefault(false)
                if (readable) {
                    Result.success(uri)
                } else {
                    Result.failure(IllegalStateException("تعذر فتح ملف الوسائط — قد يكون حُذف أو انتهت صلاحية الوصول إليه"))
                }
            }
            else -> Result.failure(IllegalArgumentException("نوع المسار غير مدعوم للمعالجة المحلية"))
        }
    }

    fun isNetworkAvailable(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }
}

object MediaCodecCompatUtils {
    fun extractorSampleFlagsToCodecFlags(sampleFlags: Int): Int {
        var codecFlags = 0
        if ((sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            codecFlags = codecFlags or android.media.MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return codecFlags
    }

    fun getIntOrDefault(format: android.media.MediaFormat, key: String, defaultValue: Int): Int {
        return if (format.containsKey(key)) format.getInteger(key) else defaultValue
    }

    fun waitForProcessCompat(process: Process, timeoutMs: Long): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val finished = process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                return false
            }
            return process.exitValue() == 0
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val exited = runCatching {
                process.exitValue()
                true
            }.getOrDefault(false)
            if (exited) return process.exitValue() == 0
            runCatching { Thread.sleep(50L) }
        }
        process.destroy()
        return false
    }

    fun isCanonicalChildOf(candidate: java.io.File, baseDir: java.io.File): Boolean {
        val basePath = baseDir.canonicalPath.let {
            if (it.endsWith(java.io.File.separator)) it else "$it${java.io.File.separator}"
        }
        val candPath = candidate.canonicalPath
        return candPath == baseDir.canonicalPath || candPath.startsWith(basePath)
    }

    fun sanitizeSafeFileName(
        raw: String,
        fallback: String,
        trimDots: Boolean = false,
        maxLength: Int = 96
    ): String {
        val leaf = java.io.File(raw).name.trim()
        val cleaned = leaf.replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF ]"), "_")
        val normalized = if (trimDots) cleaned.trim('.') else cleaned
        return normalized.ifBlank { fallback }.take(maxLength)
    }
}
