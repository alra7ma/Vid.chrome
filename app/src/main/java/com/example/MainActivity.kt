package com.example

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.example.core.theme.VidyohatekTheme
import com.example.core.ui.AppRoute
import com.example.core.ui.DeepLinkAndIntentParser
import com.example.core.ui.VidyohatekAppRoot
import com.example.data.local.prefs.UserSettings
import com.example.di.AppContainer

class MainActivity : FragmentActivity() {

    private val pendingShortcutRoute = mutableStateOf<AppRoute?>(null)
    private val isInPipMode = mutableStateOf(false)
    private val isPlayerRouteActive = mutableStateOf(false)
    private val isTeleprompterActive = mutableStateOf(false)
    private var teleprompterVolumeScrollHandler: ((Float) -> Unit)? = null

    private lateinit var appContainer: AppContainer

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_MEDIA_CONTROL) return
            val player = appContainer.sharedExoPlayer
            when (intent.getIntExtra(EXTRA_PIP_CONTROL_TYPE, -1)) {
                CONTROL_REWIND -> player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                CONTROL_PLAY_PAUSE -> {
                    if (player.isPlaying) player.pause() else player.play()
                    updatePictureInPictureActions()
                }
                CONTROL_NEXT -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()
            }
        }
    }

    private val pipPlayerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isInPipMode.value) updatePictureInPictureActions()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShortcutIntent(intent)

        appContainer = (application as VidyohatekApp).container
        appContainer.sharedExoPlayer.addListener(pipPlayerListener)

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_MEDIA_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            val settings by appContainer.studioRepository.settings
                .collectAsStateWithLifecycle(initialValue = UserSettings())

            VidyohatekTheme(
                themeMode = settings.themeMode,
                useDynamicColor = settings.useDynamicColors
            ) {
                VidyohatekAppRoot(
                    container = appContainer,
                    shortcutRoute = pendingShortcutRoute.value,
                    isInPictureInPicture = isInPipMode.value,
                    onPlayerRouteChanged = { isPlayerRouteActive.value = it },
                    onTeleprompterRouteChanged = { isTeleprompterActive.value = it },
                    onRegisterVolumeScroll = { teleprompterVolumeScrollHandler = it },
                    onEnterPip = { enterPlayerPictureInPicture() },
                    onShortcutConsumed = { pendingShortcutRoute.value = null }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isTeleprompterActive.value) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    teleprompterVolumeScrollHandler?.invoke(160f)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    teleprompterVolumeScrollHandler?.invoke(-160f)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isPlayerRouteActive.value && appContainer.sharedExoPlayer.isPlaying) {
            enterPlayerPictureInPicture()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode.value = isInPictureInPictureMode
    }

    private fun enterPlayerPictureInPicture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { enterPictureInPictureMode(buildPipParams()) }
        }
    }

    private fun updatePictureInPictureActions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { setPictureInPictureParams(buildPipParams()) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(): PictureInPictureParams {
        val isPlaying = appContainer.sharedExoPlayer.isPlaying
        val rewindAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_rew),
            "ترجيع 10ث",
            "ترجيع 10 ثوانٍ",
            pipPendingIntent(CONTROL_REWIND)
        )
        val playPauseAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) "إيقاف" else "تشغيل",
            if (isPlaying) "إيقاف مؤقت" else "تشغيل الفيديو",
            pipPendingIntent(CONTROL_PLAY_PAUSE)
        )
        val nextAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "التالي",
            "الفيديو التالي",
            pipPendingIntent(CONTROL_NEXT)
        )

        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(rewindAction, playPauseAction, nextAction))
            .build()
    }

    private fun pipPendingIntent(controlType: Int): PendingIntent {
        val intent = Intent(ACTION_PIP_MEDIA_CONTROL)
            .setPackage(packageName)
            .putExtra(EXTRA_PIP_CONTROL_TYPE, controlType)
        return PendingIntent.getBroadcast(
            this,
            controlType,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onDestroy() {
        appContainer.sharedExoPlayer.removeListener(pipPlayerListener)
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        pendingShortcutRoute.value = DeepLinkAndIntentParser.parseLaunchIntent(intent)
    }

    companion object {
        const val ACTION_SHORTCUT_GALLERY = "com.aistudio.vidyohatek.ACTION_GALLERY"
        const val ACTION_SHORTCUT_DUPLICATES = "com.aistudio.vidyohatek.ACTION_DUPLICATES"
        const val ACTION_SHORTCUT_STORAGE = "com.aistudio.vidyohatek.ACTION_STORAGE"
        const val ACTION_SHORTCUT_CODECS = "com.aistudio.vidyohatek.ACTION_CODECS"

        private const val ACTION_PIP_MEDIA_CONTROL = "com.aistudio.vidyohatek.PIP_MEDIA_CONTROL"
        private const val EXTRA_PIP_CONTROL_TYPE = "control_type"
        private const val CONTROL_REWIND = 1
        private const val CONTROL_PLAY_PAUSE = 2
        private const val CONTROL_NEXT = 3
    }
}
