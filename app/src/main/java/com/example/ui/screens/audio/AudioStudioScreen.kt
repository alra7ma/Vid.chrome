package com.example.ui.screens.audio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioStudioScreen(
    viewModel: AudioStudioViewModel,
    initialMediaUri: String = "",
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
    }

    val openMainMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.loadMediaUri(uri.toString())
    }

    val openQueueFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.addFileUriToJoinQueue(uri.toString())
    }

    val pickCoverArtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.updateMetadataTags { it.copy(coverArtUri = uri.toString()) }
        }
    }

    val pickVoiceoverVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.selectVoiceoverVideo(uri.toString())
        }
    }

    LaunchedEffect(initialMediaUri) {
        viewModel.loadInitialUriIfEmpty(initialMediaUri)
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("audio_studio_screen"),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("هندسة الصوت والإنتاج الإبداعي") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("audio_studio_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = { openMainMediaLauncher.launch(arrayOf("audio/*", "video/*")) },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("audio_pick_media_btn")
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("فتح ملف")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.busyMessage != null) {
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(state.busyMessage!!, style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                // Live 32-Band FFT Spectrum + Waveform + Transport + Clipping Warning
                item {
                    SpectrumAndTransportCard(
                        sourceLabel = state.sourceLabel,
                        hasAudio = state.hasActiveAudio,
                        isPlaying = state.isPlaying,
                        positionMs = state.playbackPositionMs,
                        durationMs = state.playbackDurationMs,
                        liveDbfs = state.liveDbfs,
                        spectrum32 = state.liveSpectrum32,
                        analysis = state.analysis,
                        onTogglePlay = viewModel::togglePlayPause,
                        onSeek = viewModel::seekTo
                    )
                }

                // Last exported summary banner
                if (state.lastExportedName.isNotBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "آخر تصدير: ${state.lastExportedName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }

                // Studio Tabs Strip
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AudioStudioTab.entries) { tab ->
                            FilterChip(
                                selected = state.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                label = { Text(tab.titleAr) },
                                modifier = Modifier.testTag("audio_tab_${tab.name}")
                            )
                        }
                    }
                }

                // Active Tab Content
                item {
                    when (state.selectedTab) {
                        AudioStudioTab.EXTRACT_CONVERT -> {
                            ExtractConvertAndTagsSection(
                                hasAudio = state.hasActiveAudio,
                                durationMs = state.playbackDurationMs,
                                exportFormat = state.exportFormat,
                                bitrateOption = state.bitrateOption,
                                sampleRateOption = state.sampleRateOption,
                                metadataTags = state.metadataTags,
                                ringtoneStartMs = state.ringtoneStartMs,
                                onSelectFormat = viewModel::setExportFormat,
                                onSelectBitrate = viewModel::setBitrate,
                                onSelectSampleRate = viewModel::setSampleRate,
                                onUpdateTags = viewModel::updateMetadataTags,
                                onPickCoverArt = {
                                    pickCoverArtLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onRingtoneStartChange = viewModel::updateRingtoneStartMs,
                                onExportAudio = viewModel::exportProcessedAudio,
                                onExportRingtone30s = viewModel::exportRingtone30s
                            )
                        }

                        AudioStudioTab.CLEAN_MASTER -> {
                            CleanAndMasteringDspSection(
                                hasAudio = state.hasActiveAudio,
                                dspConfig = state.dspConfig,
                                onUpdateDsp = viewModel::updateDspConfig,
                                onPodcastPreset = viewModel::applyOneTapPodcastMastering,
                                onResetDsp = viewModel::resetDspConfig,
                                onApplyDsp = { viewModel.applyDspChain() }
                            )
                        }

                        AudioStudioTab.CUT_JOIN_BUMPER -> {
                            CutJoinAndBumperSection(
                                hasAudio = state.hasActiveAudio,
                                durationMs = state.playbackDurationMs,
                                trimStartMs = state.trimStartMs,
                                trimEndMs = state.trimEndMs,
                                joinQueue = state.joinQueue,
                                autoCrossfadeMs = state.autoCrossfadeMs,
                                loopTargetSec = state.loopTargetSec,
                                bumperSfx = state.bumperIntroSfx,
                                bumperBg = state.bumperBgType,
                                bumperDuckDb = state.bumperDuckDb,
                                onTrimChange = viewModel::updateTrimRange,
                                onApplyTrim = viewModel::applyTrimCutToActiveBuffer,
                                onAddCurrentToQueue = viewModel::addCurrentBufferToJoinQueue,
                                onPickFileForQueue = { openQueueFileLauncher.launch(arrayOf("audio/*", "video/*")) },
                                onRemoveFromQueue = viewModel::removeTrackFromJoinQueue,
                                onCrossfadeChange = viewModel::setAutoCrossfadeMs,
                                onJoinQueue = viewModel::joinQueueWithAutoCrossfade,
                                onLoopSecChange = viewModel::setLoopTargetSec,
                                onExtendLoop = viewModel::extendActiveBufferLoop,
                                onUpdateBumper = viewModel::updateBumperConfig,
                                onBuildBumperMix = viewModel::buildRadioBumperMix
                            )
                        }

                        AudioStudioTab.RECORDER_TTS -> {
                            RecorderDubbingTtsSection(
                                hasMicPermission = hasMicPermission,
                                telemetry = state.recorderTelemetry,
                                voiceoverVideoUri = state.voiceoverVideoUri,
                                voiceoverVideoTitle = state.voiceoverVideoTitle,
                                voiceoverPlayer = viewModel.voiceoverPlayer,
                                isDubbingRecording = state.isDubbingRecording,
                                muteVideoDuringDubbing = state.muteVideoDuringDubbing,
                                mixVideoOriginalAudio = state.mixVideoOriginalAudio,
                                ttsText = state.ttsText,
                                ttsRate = state.ttsRate,
                                ttsPitch = state.ttsPitch,
                                onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onToggleLiveClean = viewModel::setRecorderLiveClean,
                                onStartRecording = viewModel::startStandaloneRecording,
                                onTogglePauseRecording = viewModel::toggleRecorderPause,
                                onStopAndLoadRecording = viewModel::stopRecordingAndLoadToStudio,
                                onPickVoiceoverVideo = {
                                    pickVoiceoverVideoLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onDubbingOptionsChange = viewModel::updateDubbingOptions,
                                onStartDubbing = viewModel::startSyncedVideoDubbing,
                                onStopDubbing = viewModel::stopSyncedVideoDubbing,
                                onTtsChange = viewModel::updateTtsInput,
                                onPreviewTts = viewModel::previewArabicTts,
                                onSynthesizeTts = viewModel::synthesizeTtsToStudio
                            )
                        }

                        AudioStudioTab.GENERATE_AUDIOGRAM -> {
                            GeneratorsSfxAudiogramSection(
                                hasAudio = state.hasActiveAudio,
                                proceduralType = state.proceduralType,
                                proceduralDurationSec = state.proceduralDurationSec,
                                proceduralBpm = state.proceduralBpm,
                                audiogramTitle = state.audiogramTitle,
                                audiogramSubtitle = state.audiogramSubtitle,
                                audiogramStyle = state.audiogramStyle,
                                audiogramAccentHex = state.audiogramAccentHex,
                                onProceduralConfigChange = viewModel::updateProceduralConfig,
                                onGenerateProcedural = viewModel::generateProceduralAndLoad,
                                onTriggerSfx = viewModel::triggerBuiltInSfx,
                                onAudiogramConfigChange = viewModel::updateAudiogramConfig,
                                onGenerateAudiogram = viewModel::generateAudiogramMp4
                            )
                        }
                    }
                }
            }
        }
    }
}
