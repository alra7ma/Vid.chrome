package com.example.feature.audio

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioMetadataTags
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.AudiogramVisualStyle
import com.example.data.model.BuiltInSfxType
import com.example.data.model.DspChainConfig
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.ProceduralSoundType
import com.example.data.model.TaskCategory
import com.example.data.repository.AudioStudioGateway
import com.example.data.repository.AudioStudioPlaybackGateway
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.max

class AudioStudioViewModel(
    private val studioRepository: StudioRepository,
    private val audioGateway: AudioStudioGateway,
    playbackGateway: AudioStudioPlaybackGateway,
    private val codecEngine: AudioCodecAndTagEngine,
    private val taskCenterManager: TaskCenterManager,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(restoreState(savedStateHandle))
    val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

    private val dspOps = AudioDspOperationsHelper()
    private val playbackDelegate = AudioStudioPlaybackDelegate(
        audioGateway = audioGateway,
        playbackGateway = playbackGateway,
        dspOps = dspOps,
        uiState = _uiState,
        scope = viewModelScope,
        onBufferLoaded = { pcm, label, uri, reset -> setRawBufferAndAnalyze(pcm, label, uri, reset) }
    )

    val previewPlayer: ExoPlayer get() = playbackDelegate.previewPlayer
    val voiceoverPlayer: ExoPlayer get() = playbackDelegate.voiceoverPlayer

    init {
        val restoredUri = _uiState.value.sourceUriString
        if (restoredUri.isNotBlank()) loadMediaUri(restoredUri)
    }

    fun selectTab(tab: AudioStudioTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        savedStateHandle[KEY_TAB] = tab.name
    }

    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    fun loadInitialUriIfEmpty(uriStr: String) {
        if (uriStr.isNotBlank() && _uiState.value.sourceUriString.isBlank() && dspOps.rawPcmBuffer == null) {
            loadMediaUri(uriStr)
        }
    }

    fun loadMediaUri(uriString: String) {
        if (uriString.isBlank()) return
        savedStateHandle[KEY_SOURCE_URI] = uriString
        val displayTitle = audioGateway.resolveDisplayName(uriString)
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري استخراج وفك ترميز الصوت بدقة PCM...") }
            audioGateway.decodeUriToPcm(uriString, maxDurationMs = 300_000L).onSuccess { pcm ->
                setRawBufferAndAnalyze(pcm, displayTitle, uriString, resetDsp = true)
                _uiState.update { it.copy(busyMessage = null, statusMessage = "تم تحميل واستخراج الصوت: $displayTitle") }
            }.onFailure { err ->
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر قراءة الصوت من الملف المحدد") }
            }
        }
    }

    private suspend fun setRawBufferAndAnalyze(pcm: PcmAudioBuffer, label: String, uriString: String, resetDsp: Boolean) {
        val cfg = if (resetDsp) DspChainConfig() else _uiState.value.dspConfig
        val (processed, analysis) = dspOps.processAndAnalyze(pcm, cfg, updateRaw = true)
        playbackDelegate.preparePreviewPlayer(processed)
        val cleanTitle = label.substringBeforeLast('.').ifBlank { "مقطع صوتي" }
        _uiState.update { cur ->
            cur.copy(
                sourceLabel = label, sourceUriString = uriString, hasActiveAudio = true,
                analysis = analysis, dspConfig = cfg, playbackDurationMs = processed.durationMs,
                playbackPositionMs = 0L, trimStartMs = 0L, trimEndMs = processed.durationMs, ringtoneStartMs = 0L,
                liveSpectrum32 = analysis.averageSpectrum32,
                metadataTags = cur.metadataTags.copy(title = cur.metadataTags.title.ifBlank { cleanTitle }),
                audiogramTitle = cleanTitle
            )
        }
    }

    fun updateDspConfig(transform: (DspChainConfig) -> DspChainConfig) =
        _uiState.update { it.copy(dspConfig = transform(it.dspConfig)) }

    fun resetDspConfig() {
        _uiState.update { it.copy(dspConfig = DspChainConfig()) }
        applyDspChain()
    }

    fun applyOneTapPodcastMastering() {
        _uiState.update { it.copy(dspConfig = DspChainConfig.podcastMasteringPreset()) }
        applyDspChain("تم تطبيق سلسلة Podcast Mastering الاحترافية بنجاح")
    }

    fun applyDspChain(customSuccessMsg: String? = null) {
        val raw = dspOps.rawPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل صوتاً أو سجّل مقطعاً أولاً") }
            return
        }
        val cfg = _uiState.value.dspConfig
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري تطبيق معالجات DSP والماسترينج...") }
            val (processed, summary) = dspOps.processAndAnalyze(raw, cfg, updateRaw = false)
            playbackDelegate.preparePreviewPlayer(processed)
            _uiState.update {
                it.copy(
                    busyMessage = null, analysis = summary, playbackDurationMs = processed.durationMs,
                    playbackPositionMs = 0L, trimStartMs = 0L, trimEndMs = processed.durationMs,
                    liveSpectrum32 = summary.averageSpectrum32,
                    statusMessage = customSuccessMsg ?: "تم تحديث المعاينة وتطبيق جميع مؤثرات الصوت"
                )
            }
        }
    }

    fun togglePlayPause() = playbackDelegate.togglePlayPause()
    fun seekTo(ms: Long) = playbackDelegate.seekTo(ms)

    fun updateMetadataTags(transform: (AudioMetadataTags) -> AudioMetadataTags) =
        _uiState.update { it.copy(metadataTags = transform(it.metadataTags)) }

    fun setExportFormat(fmt: AudioExportFormat) = _uiState.update { it.copy(exportFormat = fmt) }
    fun setBitrate(opt: AudioBitrateOption) = _uiState.update { it.copy(bitrateOption = opt) }
    fun setSampleRate(opt: AudioSampleRateOption) = _uiState.update { it.copy(sampleRateOption = opt) }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val maxDur = _uiState.value.playbackDurationMs.coerceAtLeast(100L)
        val s = startMs.coerceIn(0L, max(0L, maxDur - 100L))
        val e = endMs.coerceIn(s + 100L, maxDur)
        _uiState.update { it.copy(trimStartMs = s, trimEndMs = e) }
    }

    fun applyTrimCutToActiveBuffer() {
        val s = _uiState.value.trimStartMs
        val e = _uiState.value.trimEndMs
        viewModelScope.launch {
            val sliced = dspOps.sliceActive(s, e) ?: return@launch
            setRawBufferAndAnalyze(sliced, "${_uiState.value.sourceLabel.substringBeforeLast('.')} (مقصوص)", _uiState.value.sourceUriString, resetDsp = true)
            _uiState.update { it.copy(statusMessage = "تم قص المقطع من ${s / 1000}ث إلى ${e / 1000}ث") }
        }
    }

    fun updateRingtoneStartMs(ms: Long) {
        val dur = _uiState.value.playbackDurationMs
        _uiState.update { it.copy(ringtoneStartMs = ms.coerceIn(0L, max(0L, dur - 1000L))) }
    }

    fun exportRingtone30s() {
        val buf = dspOps.processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل أو سجّل صوتاً أولاً لقص نغمة الرنين") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            val taskId = "ringtone_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "تصدير نغمة رنين 30ث", st.sourceLabel, TaskCategory.AUDIO_STUDIO)
            _uiState.update { it.copy(busyMessage = "جاري قص وتصدير نغمة الرنين (حتى 30 ثانية)...") }
            val ringClip = dspOps.buildRingtoneClip(st.ringtoneStartMs, minOf(buf.durationMs, st.ringtoneStartMs + 30_000L)) ?: return@launch
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val baseName = "${st.metadataTags.title.ifBlank { "Ringtone" }}_30s"
            val fmt = if (st.exportFormat == AudioExportFormat.MP3 || st.exportFormat == AudioExportFormat.M4A_AAC) st.exportFormat else AudioExportFormat.M4A_AAC
            codecEngine.encodeAndSaveAudio(ringClip, baseName, fmt, st.bitrateOption, st.sampleRateOption, st.metadataTags, true, saveFolder)
                .onSuccess { out ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "نغمة رنين: ${out.fileName}", "المدة: ${out.durationMs / 1000}ث", true)
                    _uiState.update { it.copy(busyMessage = null, lastExportedUri = out.uriString, lastExportedName = out.fileName, statusMessage = "تم حفظ نغمة الرنين في Ringtones/Vidyohatek: ${out.fileName}") }
                }.onFailure { err ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل نغمة الرنين", err.message ?: "", false)
                    _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "فشل تصدير نغمة الرنين") }
                }
        }
    }

    fun exportProcessedAudio() {
        val buf = dspOps.processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "لا يوجد صوت جاهز للتصدير") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            val taskId = "audio_exp_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "تصدير صوت ${st.exportFormat.ext.uppercase()}", st.sourceLabel, TaskCategory.AUDIO_STUDIO)
            _uiState.update { it.copy(busyMessage = "جاري ترميز وحفظ الصوت (${st.exportFormat.ext.uppercase()}) مع الوسوم...") }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val baseName = st.metadataTags.title.ifBlank { st.sourceLabel.substringBeforeLast('.') }.ifBlank { "Vidyohatek_${System.currentTimeMillis()}" }
            codecEngine.encodeAndSaveAudio(buf, baseName, st.exportFormat, st.bitrateOption, st.sampleRateOption, st.metadataTags, false, saveFolder)
                .onSuccess { out ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "تصدير ${out.fileName}", "${out.sizeBytes / 1024} KB", true)
                    val extra = out.usedNativeFallbackNote?.let { " — $it" }.orEmpty()
                    _uiState.update { it.copy(busyMessage = null, lastExportedUri = out.uriString, lastExportedName = out.fileName, statusMessage = "تم التصدير بنجاح: ${out.fileName}$extra") }
                }.onFailure { err ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل تصدير الصوت", err.message ?: "", false)
                    _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "فشل تصدير الملف الصوتي") }
                }
        }
    }

    fun addCurrentBufferToJoinQueue() {
        val buf = dspOps.processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "لا يوجد صوت نشط لإضافته للطابور") }
            return
        }
        val item = dspOps.cacheTrackBuffer(buf.copyBuffer(), _uiState.value.metadataTags.title.ifBlank { _uiState.value.sourceLabel }, _uiState.value.sourceUriString)
        _uiState.update { it.copy(joinQueue = it.joinQueue + item, statusMessage = "تمت إضافة المسار إلى طابور الدمج") }
    }

    fun addFileUriToJoinQueue(uriString: String) {
        if (uriString.isBlank()) return
        val title = audioGateway.resolveDisplayName(uriString)
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري فك ترميز مسار الدمج: $title") }
            audioGateway.decodeUriToPcm(uriString, maxDurationMs = 180_000L).onSuccess { pcm ->
                val item = dspOps.cacheTrackBuffer(pcm, title, uriString)
                _uiState.update { it.copy(busyMessage = null, joinQueue = it.joinQueue + item, statusMessage = "تمت إضافة \"$title\" لطابور الدمج") }
            }.onFailure { err ->
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر إضافة المسار") }
            }
        }
    }

    fun removeTrackFromJoinQueue(id: String) {
        dspOps.removeCachedTrack(id)
        _uiState.update { it.copy(joinQueue = it.joinQueue.filterNot { item -> item.id == id }) }
    }

    fun setAutoCrossfadeMs(ms: Int) = _uiState.update { it.copy(autoCrossfadeMs = ms.coerceIn(0, 2000)) }

    fun joinQueueWithAutoCrossfade() {
        val queue = _uiState.value.joinQueue
        if (queue.size < 2) {
            _uiState.update { it.copy(statusMessage = "أضف مسارين على الأقل لتنفيذ الدمج التلقائي") }
            return
        }
        val cfMs = _uiState.value.autoCrossfadeMs
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري دمج المسارات مع تداخل صوتي ناعم (${cfMs}ms)...") }
            val merged = dspOps.joinCachedTracks(queue, cfMs) ?: run {
                _uiState.update { it.copy(busyMessage = null, statusMessage = "تعذر العثور على عينات المسارات") }
                return@launch
            }
            setRawBufferAndAnalyze(merged, "مدمج_Crossfade_${queue.size}", "", resetDsp = true)
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم دمج ${queue.size} مقاطع بتداخل ${cfMs}ms ناعم") }
        }
    }

    fun setLoopTargetSec(sec: Int) = _uiState.update { it.copy(loopTargetSec = sec.coerceIn(10, 300)) }

    fun extendActiveBufferLoop() {
        val targetMs = _uiState.value.loopTargetSec * 1000L
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري تمديد الحلقة الصوتية بسلاسة إلى ${_uiState.value.loopTargetSec}ث...") }
            val extended = dspOps.extendLoop(targetMs) ?: return@launch
            setRawBufferAndAnalyze(extended, "${_uiState.value.sourceLabel.substringBeforeLast('.')}_Loop_${_uiState.value.loopTargetSec}s", "", resetDsp = true)
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم تمديد المقطع كحلقة متصلة بسلاسة!") }
        }
    }

    fun updateBumperConfig(
        sfx: BuiltInSfxType = _uiState.value.bumperIntroSfx,
        bg: ProceduralSoundType = _uiState.value.bumperBgType,
        duckDb: Float = _uiState.value.bumperDuckDb
    ) = _uiState.update { it.copy(bumperIntroSfx = sfx, bumperBgType = bg, bumperDuckDb = duckDb) }

    fun buildRadioBumperMix() {
        val voice = dspOps.processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "سجّل تعليقاً صوتياً أو ولّد صوت TTS أولاً ليكون صوت الفاصل الإذاعي") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري مزج الفاصل الإذاعي (مؤثر افتتاحي + صوت + خلفية مع Ducking)...") }
            val mixed = dspOps.buildRadioBumper(voice, st.bumperIntroSfx, st.bumperBgType, st.bumperDuckDb)
            setRawBufferAndAnalyze(mixed, "فاصل_إذاعي_احترافي", "", resetDsp = true)
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم إنتاج الفاصل الإذاعي مع خفض الخلفية التلقائي (Auto-Ducking)!") }
        }
    }

    fun setRecorderLiveClean(enabled: Boolean) = playbackDelegate.setRecorderLiveClean(enabled)
    fun startStandaloneRecording() = playbackDelegate.startStandaloneRecording()
    fun toggleRecorderPause() = playbackDelegate.toggleRecorderPause()
    fun stopRecordingAndLoadToStudio() = playbackDelegate.stopRecordingAndLoadToStudio()
    fun selectVoiceoverVideo(uriString: String) = playbackDelegate.selectVoiceoverVideo(uriString)
    fun updateDubbingOptions(muteVideo: Boolean, mixOriginal: Boolean) =
        _uiState.update { it.copy(muteVideoDuringDubbing = muteVideo, mixVideoOriginalAudio = mixOriginal) }
    fun startSyncedVideoDubbing() = playbackDelegate.startSyncedVideoDubbing()
    fun stopSyncedVideoDubbing() = playbackDelegate.stopSyncedVideoDubbing()
    fun updateTtsInput(text: String, rate: Float, pitch: Float) = _uiState.update { it.copy(ttsText = text, ttsRate = rate, ttsPitch = pitch) }
    fun previewArabicTts() = playbackDelegate.previewArabicTts()
    fun synthesizeTtsToStudio() = playbackDelegate.synthesizeTtsToStudio()

    fun updateProceduralConfig(type: ProceduralSoundType, durationSec: Int, bpm: Int) =
        _uiState.update { it.copy(proceduralType = type, proceduralDurationSec = durationSec.coerceIn(3, 120), proceduralBpm = bpm.coerceIn(45, 200)) }

    fun generateProceduralAndLoad() = playbackDelegate.generateProceduralAndLoad()

    fun triggerBuiltInSfx(sfx: BuiltInSfxType, addToJoinQueueToo: Boolean = false) =
        playbackDelegate.triggerBuiltInSfx(sfx, addToJoinQueueToo)

    fun updateAudiogramConfig(title: String, subtitle: String, style: AudiogramVisualStyle, accentHex: Long) =
        _uiState.update { it.copy(audiogramTitle = title, audiogramSubtitle = subtitle, audiogramStyle = style, audiogramAccentHex = accentHex) }

    fun generateAudiogramMp4() {
        val buf = dspOps.processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل أو سجّل صوتاً أولاً لصنع فيديو Audiogram") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            val taskId = "audiogram_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "توليد فيديو Audiogram Pro", st.audiogramTitle, TaskCategory.AUDIO_STUDIO, indeterminate = false)
            _uiState.update { it.copy(busyMessage = "جاري رندر فيديو Audiogram Pro بدقة H.264...") }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            audioGateway.generateAudiogramMp4(
                buf, st.audiogramTitle, st.audiogramSubtitle, st.audiogramStyle,
                st.audiogramAccentHex.toInt(), st.metadataTags.coverArtUri, saveFolder
            ) { pct -> taskCenterManager.updateTask(taskId, pct / 100f, "رندر الإطارات: $pct%") }
                .onSuccess { mp4Uri ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "Audiogram Pro MP4", st.audiogramTitle, true)
                    _uiState.update { it.copy(busyMessage = null, lastExportedUri = mp4Uri, lastExportedName = "${st.audiogramTitle}.mp4", statusMessage = "تم إنشاء وحفظ فيديو Audiogram MP4 في Movies/Vidyohatek/Audiograms!") }
                }.onFailure { err ->
                    taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل Audiogram Pro", err.message ?: "", false)
                    _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر تصدير فيديو Audiogram") }
                }
        }
    }

    override fun onCleared() {
        dspOps.clear()
        playbackDelegate.release()
        super.onCleared()
    }

    class Factory(
        private val studioRepository: StudioRepository,
        private val audioGateway: AudioStudioGateway,
        private val createPlaybackGateway: () -> AudioStudioPlaybackGateway,
        private val codecEngine: AudioCodecAndTagEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AudioStudioViewModel(studioRepository, audioGateway, createPlaybackGateway(), codecEngine, taskCenterManager, SavedStateHandle()) as T

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
            AudioStudioViewModel(studioRepository, audioGateway, createPlaybackGateway(), codecEngine, taskCenterManager, extras.createSavedStateHandle()) as T
    }

    companion object {
        private const val KEY_TAB = "audio_tab"
        private const val KEY_SOURCE_URI = "audio_source_uri"
        private fun restoreState(handle: SavedStateHandle): AudioStudioUiState {
            val tab = handle.get<String>(KEY_TAB)?.let { n -> AudioStudioTab.entries.firstOrNull { it.name == n } } ?: AudioStudioTab.EXTRACT_CONVERT
            return AudioStudioUiState(selectedTab = tab, sourceUriString = handle[KEY_SOURCE_URI] ?: "")
        }
    }
}
