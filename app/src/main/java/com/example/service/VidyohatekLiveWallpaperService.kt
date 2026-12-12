package com.example.service

import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.VidyohatekApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Genuine Android WallpaperService powered by Media3 ExoPlayer.
 * Reads the persisted user video URI and mute preference from SettingsDataStore,
 * loops seamlessly onto the Wallpaper SurfaceHolder, and automatically pauses when hidden
 * to save battery.
 */
class VidyohatekLiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VideoWallpaperEngine()

    inner class VideoWallpaperEngine : Engine() {

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var exoPlayer: ExoPlayer? = null
        private var observerJob: Job? = null
        private var currentUri: String = ""
        private var currentMuted: Boolean = true
        private var isSurfaceCreated = false

        @OptIn(UnstableApi::class)
        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            isSurfaceCreated = true
            ensurePlayerInitialized(holder)
            observeSettings()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            exoPlayer?.setVideoSurface(holder.surface)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            val player = exoPlayer ?: return
            if (visible && isSurfaceCreated && currentUri.isNotBlank()) {
                player.playWhenReady = true
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
            } else {
                player.playWhenReady = false
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceCreated = false
            exoPlayer?.clearVideoSurface(holder.surface)
            releasePlayer()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            observerJob?.cancel()
            releasePlayer()
            scope.cancel()
            super.onDestroy()
        }

        private fun ensurePlayerInitialized(holder: SurfaceHolder) {
            if (exoPlayer != null) return
            val player = ExoPlayer.Builder(applicationContext).build().apply {
                repeatMode = Player.REPEAT_MODE_ALL
                volume = 0f
                setVideoSurface(holder.surface)
            }
            exoPlayer = player
        }

        private fun observeSettings() {
            observerJob?.cancel()
            val container = (applicationContext as? VidyohatekApp)?.container ?: return
            observerJob = scope.launch {
                container.settingsDataStore.settingsFlow
                    .map { it.liveWallpaperUri to it.liveWallpaperMuted }
                    .distinctUntilChanged()
                    .collect { (uri, muted) ->
                        currentMuted = muted
                        exoPlayer?.volume = if (muted) 0f else 0.7f
                        if (uri != currentUri) {
                            currentUri = uri
                            if (uri.isNotBlank()) {
                                exoPlayer?.apply {
                                    setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
                                    prepare()
                                    playWhenReady = isVisible
                                }
                            } else {
                                exoPlayer?.stop()
                                exoPlayer?.clearMediaItems()
                            }
                        }
                    }
            }
        }

        private fun releasePlayer() {
            exoPlayer?.release()
            exoPlayer = null
        }
    }
}
