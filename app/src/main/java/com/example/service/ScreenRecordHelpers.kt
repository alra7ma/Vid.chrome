package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.ScreenRecordResolution
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

internal object ScreenRecordHelpers {
    const val CHANNEL_ID = "vidyohatek_screen_recorder"
    const val NOTIFICATION_ID = 2010

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "مسجل الشاشة الاحترافي",
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(ch)
        }
    }

    fun buildNotification(context: Context, isPaused: Boolean, elapsedMs: Long): Notification {
        val sec = (elapsedMs / 1000L).toInt()
        val mm = sec / 60
        val ss = sec % 60
        val clock = String.format(Locale.US, "%02d:%02d", mm, ss)

        val openAppIntent = PendingIntent.getActivity(
            context,
            30,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            context,
            31,
            Intent(context, ScreenRecordService::class.java).apply {
                action = if (isPaused) ScreenRecordService.ACTION_RESUME else ScreenRecordService.ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            context,
            32,
            Intent(context, ScreenRecordService::class.java).apply { action = ScreenRecordService.ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shortcut_gallery)
            .setContentTitle(if (isPaused) "تسجيل الشاشة متوقف مؤقتاً ($clock)" else "جاري تسجيل الشاشة ($clock)")
            .setContentText("انقر لإدارة التسجيل أو الحفظ مباشرة في المحرر")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (isPaused) "استئناف" else "إيقاف مؤقت", toggleIntent)
            .addAction(0, "إنهاء وحفظ", stopIntent)
            .build()
    }

    fun resolveCaptureGeometry(context: Context, res: ScreenRecordResolution): Triple<Int, Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val density = context.resources.displayMetrics.densityDpi
        val (screenW, screenH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(480) to bounds.height().coerceAtLeast(640)
        } else {
            context.resources.displayMetrics.widthPixels.coerceAtLeast(480) to
                context.resources.displayMetrics.heightPixels.coerceAtLeast(640)
        }
        val aspect = screenH.toFloat() / screenW.toFloat()
        val wRaw = when (res) {
            ScreenRecordResolution.HD_720 -> 720
            ScreenRecordResolution.FHD_1080 -> 1080
            ScreenRecordResolution.NATIVE -> screenW.coerceAtMost(1440)
        }
        val w = (wRaw / 16) * 16
        val h = (((w * aspect).roundToInt()) / 16) * 16
        return Triple(w.coerceAtLeast(360), h.coerceAtLeast(480), density)
    }

    fun publishToMediaStore(context: Context, file: File): Uri? {
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidyohatek/ScreenRecords")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { inp -> inp.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            uri
        }.getOrNull()
    }
}
