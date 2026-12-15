package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.core.util.MediaEdgeCaseGuards
import com.example.data.local.db.PlaybackProgressDao
import com.example.data.local.db.PlaybackProgressEntity
import com.example.data.local.player.SubtitleParser
import com.example.data.model.SubtitleCue
import com.example.service.VidyohatekPlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class PlayerMediaGateway(
    context: Context,
    private val appScope: CoroutineScope
) {
    private val appContext = context.applicationContext

    fun validateReadableMediaUri(uriString: String): Result<Uri> =
        MediaEdgeCaseGuards.validateReadableMediaUri(appContext, uriString)

    suspend fun loadSubtitleFromUri(uri: Uri): List<SubtitleCue> =
        SubtitleParser.loadFromUri(appContext, uri)

    fun startBackgroundPlaybackService() {
        val intent = Intent(appContext, VidyohatekPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
    }

    fun stopBackgroundPlaybackService() {
        appContext.stopService(Intent(appContext, VidyohatekPlaybackService::class.java))
    }

    fun persistProgressInAppScope(
        dao: PlaybackProgressDao,
        videoUri: String,
        videoTitle: String,
        positionMs: Long,
        durationMs: Long,
        playbackSpeed: Float,
        skipSilenceEnabled: Boolean,
        nightDialogueBoost: Boolean,
        subtitleOffsetMs: Long
    ) {
        if (videoUri.isBlank()) return
        appScope.launch {
            val existing = dao.getByUri(videoUri)
            dao.upsert(
                (existing ?: PlaybackProgressEntity(
                    videoUri = videoUri,
                    videoTitle = videoTitle
                )).copy(
                    videoTitle = videoTitle,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    playbackSpeed = playbackSpeed,
                    skipSilenceEnabled = skipSilenceEnabled,
                    nightDialogueBoost = nightDialogueBoost,
                    subtitleOffsetMs = subtitleOffsetMs,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }
}
