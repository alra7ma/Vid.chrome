package com.example.di

import android.content.Context
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.AudiogramVideoGenerator
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.repository.AudioStudioGateway
import com.example.data.repository.AudioStudioPlaybackGateway
import com.example.data.repository.AutoCreationGateway
import com.example.data.repository.CaptureAndTeleprompterGateway
import com.example.data.repository.DownloaderGateway
import com.example.data.repository.EditorMediaGateway
import com.example.data.repository.PlayerMediaGateway
import com.example.data.repository.SystemServiceGateway
import kotlinx.coroutines.CoroutineScope

class GatewayContainer(
    context: Context,
    appScope: CoroutineScope,
    audioCodecAndTagEngine: AudioCodecAndTagEngine,
    audiogramVideoGenerator: AudiogramVideoGenerator,
    videoAnalyzerEngine: VideoAnalyzerEngine
) {
    private val appContext = context.applicationContext

    val systemServiceGateway: SystemServiceGateway by lazy {
        SystemServiceGateway(appContext)
    }

    val downloaderGateway: DownloaderGateway by lazy {
        DownloaderGateway(appContext)
    }

    val audioStudioGateway: AudioStudioGateway by lazy {
        AudioStudioGateway(appContext, audioCodecAndTagEngine, audiogramVideoGenerator)
    }

    fun createAudioStudioPlaybackGateway(): AudioStudioPlaybackGateway =
        AudioStudioPlaybackGateway(appContext)

    val autoCreationGateway: AutoCreationGateway by lazy {
        AutoCreationGateway(appContext)
    }

    fun createCaptureAndTeleprompterGateway(): CaptureAndTeleprompterGateway =
        CaptureAndTeleprompterGateway(appContext)

    val playerMediaGateway: PlayerMediaGateway by lazy {
        PlayerMediaGateway(appContext, appScope)
    }

    val editorMediaGateway: EditorMediaGateway by lazy {
        EditorMediaGateway(appContext, videoAnalyzerEngine)
    }
}
