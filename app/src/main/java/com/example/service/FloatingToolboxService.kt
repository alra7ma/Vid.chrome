package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.VidyohatekApp
import com.example.data.remote.downloader.NetworkClientProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FloatingToolboxService : Service() {

    private var windowManager: WindowManager? = null
    private var rootOverlayView: View? = null
    private var isExpanded: Boolean = true
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val notification = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (intent?.action == ACTION_STOP) {
            stopToolboxAndDisablePref()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            stopToolboxAndDisablePref()
            return START_NOT_STICKY
        }

        if (rootOverlayView == null) {
            attachFloatingView()
        }
        _isRunning.value = true
        return START_STICKY
    }

    private fun attachFloatingView() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        @Suppress("RtlHardcoded")
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Physical LEFT coordinates match rawX + dx even in RTL layouts
            gravity = Gravity.TOP or Gravity.LEFT
            x = dpToPx(16)
            y = dpToPx(180)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val bg = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_bg))
                cornerRadius = dpToPx(18).toFloat()
                setStroke(dpToPx(1), ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_border))
            }
            background = bg
            setPadding(dpToPx(10), dpToPx(8), dpToPx(10), dpToPx(8))
        }

        val actionsColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (isExpanded) View.VISIBLE else View.GONE
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val handleView = TextView(this).apply {
            text = "⚡ أدوات فيديوهاتك"
            setTextColor(ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_white))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dpToPx(6), dpToPx(6), dpToPx(6), dpToPx(6))
        }

        val toggleBtn = createIconPill("▾", "طي أو توسيع الأدوات العائمة") {
            isExpanded = !isExpanded
            actionsColumn.visibility = if (isExpanded) View.VISIBLE else View.GONE
            (it as? TextView)?.text = if (isExpanded) "▾" else "▸"
        }

        val closeBtn = createIconPill("✕", "إغلاق الأدوات العائمة") {
            stopToolboxAndDisablePref()
        }

        headerRow.addView(handleView)
        headerRow.addView(toggleBtn)
        headerRow.addView(closeBtn)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        handleView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    layoutParams.x = startX + dx
                    layoutParams.y = startY + dy
                    runCatching { wm.updateViewLayout(container, layoutParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isExpanded = !isExpanded
                        actionsColumn.visibility = if (isExpanded) View.VISIBLE else View.GONE
                    }
                    true
                }
                else -> false
            }
        }

        actionsColumn.addView(
            createActionButton("🎬 مسجل الشاشة") {
                launchMainAction(ACTION_OPEN_SCREEN_RECORDER)
            }
        )
        actionsColumn.addView(
            createActionButton("📷 الكاميرا واللقطة") {
                launchMainAction(ACTION_OPEN_TELEPROMPTER)
            }
        )
        actionsColumn.addView(
            createActionButton("⬇️ تحميل الرابط المنسوخ") {
                val clipUrl = readClipboardUrl()
                launchMainAction(ACTION_DOWNLOAD_CLIPBOARD, clipUrl)
            }
        )

        container.addView(headerRow)
        container.addView(actionsColumn)

        rootOverlayView = container
        runCatching { wm.addView(container, layoutParams) }
    }

    private fun createIconPill(label: String, description: String, onClick: (View) -> Unit): TextView {
        return TextView(this).apply {
            text = label
            contentDescription = description
            setTextColor(ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_pill_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            minWidth = dpToPx(48)
            minHeight = dpToPx(48)
            setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
            setOnClickListener(onClick)
        }
    }

    private fun createActionButton(title: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = title
            setTextColor(ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_white))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minHeight = dpToPx(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
            val bg = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@FloatingToolboxService, R.color.floating_toolbox_button_bg))
                cornerRadius = dpToPx(10).toFloat()
            }
            background = bg
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpToPx(6)
            }
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    private fun readClipboardUrl(): String? {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            NetworkClientProvider.extractLinksFromText(text).firstOrNull()
                ?: text.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }

    private fun launchMainAction(action: String, extraUrl: String? = null) {
        val intent = Intent(this, MainActivity::class.java).apply {
            this.action = action
            if (!extraUrl.isNullOrBlank()) {
                putExtra(EXTRA_CLIPBOARD_URL, extraUrl)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun stopToolboxAndDisablePref() {
        serviceScope.launch {
            runCatching {
                (application as? VidyohatekApp)?.container?.studioRepository
                    ?.updateStage11Preferences(floatingToolboxEnabled = false)
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "الأدوات العائمة السريعة",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "شريط وصول سريع اختياري فوق التطبيقات"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            902,
            Intent(this, FloatingToolboxService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("الأدوات العائمة السريعة نشطة")
            .setContentText("وصول سريع لمسجل الشاشة واللقطة وتحميل الروابط")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "إيقاف", stopIntent)
            .build()
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    override fun onDestroy() {
        _isRunning.value = false
        rootOverlayView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        rootOverlayView = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "vidyohatek_floating_toolbox"
        private const val NOTIFICATION_ID = 1107
        const val ACTION_STOP = "com.aistudio.vidyohatek.FLOATING_TOOLBOX_STOP"
        const val ACTION_OPEN_SCREEN_RECORDER = "com.aistudio.vidyohatek.TOOLBOX_SCREEN_RECORDER"
        const val ACTION_OPEN_TELEPROMPTER = "com.aistudio.vidyohatek.TOOLBOX_TELEPROMPTER"
        const val ACTION_DOWNLOAD_CLIPBOARD = "com.aistudio.vidyohatek.TOOLBOX_DOWNLOAD_CLIPBOARD"
        const val EXTRA_CLIPBOARD_URL = "extra_clipboard_url"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingToolboxService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingToolboxService::class.java))
        }
    }
}
