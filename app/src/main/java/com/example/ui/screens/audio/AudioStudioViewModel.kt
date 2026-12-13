package com.example.ui.screens.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.audio.ArabicTtsSynthesizer
import com.example.data.audio.AudioAnalysisSummary
import com.example.data.audio.AudioBitrateOption
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.audio.AudioDspProcessor
import com.example.data.audio.AudioExportFormat
import com.example.data.audio.AudioFftAndAnalysisEngine
import com.example.data.audio.AudioMetadataTags
import com.example.data.audio.AudioSampleRateOption
import com.example.data.audio.AudioSynthesizerEngine
import com.example.data.audio.AudioTrackItem
import com.example.data.audio.AudiogramVideoGenerator
import com.example.data.audio.AudiogramVisualStyle
import com.example.data.audio.BuiltInSfxType
import com.example.data.audio.DspChainConfig
import com.example.data.audio.PcmAudioBuffer
import com.example.data.audio.ProceduralSoundType
import com.example.data.audio.RecorderTelemetry
import com.example.data.audio.StudioVoiceRecorder
import com.example.data.repository.StudioRepository
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

enum class AudioStudioTab(val titleAr: String) {
    EXTRACT_CONVERT("استخراج وتحويل"),
    CLEAN_MASTER("تنظيف وماسترينج"),
    CUT_JOIN_BUMPER("قص ودمج وبامبر"),
    RECORDER_TTS("تسجيل ودبلجة وTTS"),
    GENERATE_AUDIOGRAM("مولدات وAudiogram")
}

data class AudioStudioUiState(
    val selectedTab: AudioStudioTab = AudioStudioTab.EXTRACT_CONVERT,
    val sourceLabel: String = "لم يتم تحميل ملف بعد",
    val sourceUriString: String = "",
    val hasActiveAudio: Boolean = false,
    val analysis: AudioAnalysisSummary? = null,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val playbackDurationMs: Long = 0L,
    val liveSpectrum32: List<Float> = List(32) { 0f },
    val liveDbfs: Float = -60f,
    val dspConfig: DspChainConfig = DspChainConfig(),
    val metadataTags: AudioMetadataTags = AudioMetadataTags(),
    val exportFormat: AudioExportFormat = AudioExportFormat.M4A_AAC,
    val bitrateOption: AudioBitrateOption = AudioBitrateOption.KBPS_192,
    val sampleRateOption: AudioSampleRateOption = AudioSampleRateOption.HZ_44100,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val ringtoneStartMs: Long = 0L,
    val joinQueue: List<AudioTrackItem> = emptyList(),
    val autoCrossfadeMs: Int = 200,
    val loopTargetSec: Int = 60,
    val bumperIntroSfx: BuiltInSfxType = BuiltInSfxType.WHOOSH,
    val bumperBgType: ProceduralSoundType = ProceduralSoundType.LOFI_CHORDS_BEAT,
    val bumperDuckDb: Float = -14f,
    val recorderTelemetry: RecorderTelemetry = RecorderTelemetry(),
    val voiceoverVideoUri: String = "",
    val voiceoverVideoTitle: String = "",
    val isDubbingRecording: Boolean = false,
    val muteVideoDuringDubbing: Boolean = true,
    val mixVideoOriginalAudio: Boolean = true,
    val ttsText: String = "أهلاً بكم في استوديو فيديوهاتك لإنتاج الصوت والبودكاست بجودة احترافية.",
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val proceduralType: ProceduralSoundType = ProceduralSoundType.LOFI_CHORDS_BEAT,
    val proceduralDurationSec: Int = 15,
    val proceduralBpm: Int = 92,
    val audiogramTitle: String = "حلقة بودكاست جديدة",
    val audiogramSubtitle: String = "تم الإنتاج باستوديو فيديوهاتك",
    val audiogramStyle: AudiogramVisualStyle = AudiogramVisualStyle.BARS_SPECTRUM,
    val audiogramAccentHex: Long = 0xFF00E5A3L,
    val busyMessage: String? = null,
    val statusMessage: String? = null,
    val lastExportedUri: String = "",
    val lastExportedName: String = ""
)

class AudioStudioViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val codecEngine: AudioCodecAndTagEngine,
    private val audiogramGenerator: AudiogramVideoGenerator,
    private val taskCenterManager: TaskCenterManager,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(restoreState(savedStateHandle))
    val uiState: StateFlow<AudioStudioUiState> = _uiState.asStateFlow()

    private val voiceRecorder = StudioVoiceRecorder(context.applicationContext)
    private val ttsSynthesizer = ArabicTtsSynthesizer(context.applicationContext)

    private var rawPcmBuffer: PcmAudioBuffer? = null
    private var processedPcmBuffer: PcmAudioBuffer? = null
    private val trackBufferCache = LinkedHashMap<String, PcmAudioBuffer>()
    private var previewWavFile: File? = null
    private var meterJob: Job? = null

    val previewPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            true
        )
        .build()

    val voiceoverPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            false
        )
        .build()

    private val previewListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startLiveMeterLoop() else stopLiveMeterLoop()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                _uiState.update { it.copy(isPlaying = false, playbackPositionMs = 0L) }
                previewPlayer.seekTo(0L)
                previewPlayer.pause()
            }
        }
    }

    init {
        previewPlayer.addListener(previewListener)
        viewModelScope.launch {
            voiceRecorder.telemetry.collect { tele ->
                _uiState.update { it.copy(recorderTelemetry = tele) }
            }
        }
        val restoredUri = _uiState.value.sourceUriString
        if (restoredUri.isNotBlank()) {
            loadMediaUri(restoredUri)
        }
    }

    fun selectTab(tab: AudioStudioTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        savedStateHandle[KEY_TAB] = tab.name
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun loadInitialUriIfEmpty(uriStr: String) {
        if (uriStr.isNotBlank() && _uiState.value.sourceUriString.isBlank() && rawPcmBuffer == null) {
            loadMediaUri(uriStr)
        }
    }

    fun loadMediaUri(uriString: String) {
        if (uriString.isBlank()) return
        savedStateHandle[KEY_SOURCE_URI] = uriString
        val displayTitle = resolveDisplayName(uriString)
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري استخراج وفك ترميز الصوت بدقة PCM...") }
            val res = codecEngine.decodeUriToPcm(uriString, maxDurationMs = 300_000L)
            res.onSuccess { pcm ->
                setRawBufferAndAnalyze(
                    pcm = pcm,
                    label = displayTitle,
                    uriString = uriString,
                    resetDsp = true
                )
                _uiState.update {
                    it.copy(
                        busyMessage = null,
                        statusMessage = "تم تحميل واستخراج الصوت: $displayTitle"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        busyMessage = null,
                        statusMessage = err.message ?: "تعذر قراءة الصوت من الملف المحدد"
                    )
                }
            }
        }
    }

    private suspend fun setRawBufferAndAnalyze(
        pcm: PcmAudioBuffer,
        label: String,
        uriString: String,
        resetDsp: Boolean
    ) {
        rawPcmBuffer = pcm
        val cfg = if (resetDsp) DspChainConfig() else _uiState.value.dspConfig
        val processed = withContext(Dispatchers.Default) {
            AudioDspProcessor.processChain(pcm, cfg)
        }
        processedPcmBuffer = processed
        val analysis = withContext(Dispatchers.Default) {
            AudioFftAndAnalysisEngine.analyzeBuffer(processed)
        }
        preparePreviewPlayer(processed)
        val cleanTitle = label.substringBeforeLast('.').ifBlank { "مقطع صوتي" }
        _uiState.update { cur ->
            cur.copy(
                sourceLabel = label,
                sourceUriString = uriString,
                hasActiveAudio = true,
                analysis = analysis,
                dspConfig = cfg,
                playbackDurationMs = processed.durationMs,
                playbackPositionMs = 0L,
                trimStartMs = 0L,
                trimEndMs = processed.durationMs,
                ringtoneStartMs = 0L,
                liveSpectrum32 = analysis.averageSpectrum32,
                metadataTags = cur.metadataTags.copy(
                    title = cur.metadataTags.title.ifBlank { cleanTitle }
                ),
                audiogramTitle = cleanTitle
            )
        }
    }

    fun updateDspConfig(transform: (DspChainConfig) -> DspChainConfig) {
        _uiState.update { it.copy(dspConfig = transform(it.dspConfig)) }
    }

    fun resetDspConfig() {
        _uiState.update { it.copy(dspConfig = DspChainConfig()) }
        applyDspChain()
    }

    fun applyOneTapPodcastMastering() {
        _uiState.update { it.copy(dspConfig = DspChainConfig.podcastMasteringPreset()) }
        applyDspChain("تم تطبيق سلسلة Podcast Mastering الاحترافية بنجاح")
    }

    fun applyDspChain(customSuccessMsg: String? = null) {
        val raw = rawPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل صوتاً أو سجّل مقطعاً أولاً") }
            return
        }
        val cfg = _uiState.value.dspConfig
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري تطبيق معالجات DSP والماسترينج...") }
            val processed = withContext(Dispatchers.Default) {
                AudioDspProcessor.processChain(raw, cfg)
            }
            processedPcmBuffer = processed
            val summary = withContext(Dispatchers.Default) {
                AudioFftAndAnalysisEngine.analyzeBuffer(processed)
            }
            preparePreviewPlayer(processed)
            _uiState.update {
                it.copy(
                    busyMessage = null,
                    analysis = summary,
                    playbackDurationMs = processed.durationMs,
                    playbackPositionMs = 0L,
                    trimStartMs = 0L,
                    trimEndMs = processed.durationMs,
                    liveSpectrum32 = summary.averageSpectrum32,
                    statusMessage = customSuccessMsg ?: "تم تحديث المعاينة وتطبيق جميع مؤثرات الصوت"
                )
            }
        }
    }

    fun togglePlayPause() {
        if (previewPlayer.isPlaying) {
            previewPlayer.pause()
        } else {
            if (previewPlayer.mediaItemCount == 0) {
                val buf = processedPcmBuffer ?: return
                viewModelScope.launch {
                    preparePreviewPlayer(buf)
                    previewPlayer.play()
                }
            } else {
                previewPlayer.play()
            }
        }
    }

    fun seekTo(ms: Long) {
        val dur = _uiState.value.playbackDurationMs.coerceAtLeast(1L)
        val clamped = ms.coerceIn(0L, dur)
        previewPlayer.seekTo(clamped)
        _uiState.update { it.copy(playbackPositionMs = clamped) }
        updateSpectrumForTimestamp(clamped)
    }

    fun updateMetadataTags(transform: (AudioMetadataTags) -> AudioMetadataTags) {
        _uiState.update { it.copy(metadataTags = transform(it.metadataTags)) }
    }

    fun setExportFormat(fmt: AudioExportFormat) {
        _uiState.update { it.copy(exportFormat = fmt) }
    }

    fun setBitrate(opt: AudioBitrateOption) {
        _uiState.update { it.copy(bitrateOption = opt) }
    }

    fun setSampleRate(opt: AudioSampleRateOption) {
        _uiState.update { it.copy(sampleRateOption = opt) }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val maxDur = _uiState.value.playbackDurationMs.coerceAtLeast(100L)
        val s = startMs.coerceIn(0L, max(0L, maxDur - 100L))
        val e = endMs.coerceIn(s + 100L, maxDur)
        _uiState.update { it.copy(trimStartMs = s, trimEndMs = e) }
    }

    fun applyTrimCutToActiveBuffer() {
        val cur = processedPcmBuffer ?: return
        val s = _uiState.value.trimStartMs
        val e = _uiState.value.trimEndMs
        viewModelScope.launch {
            val sliced = withContext(Dispatchers.Default) {
                AudioDspProcessor.sliceBuffer(cur, s, e)
            }
            setRawBufferAndAnalyze(
                pcm = sliced,
                label = "${_uiState.value.sourceLabel.substringBeforeLast('.')} (مقصوص)",
                uriString = _uiState.value.sourceUriString,
                resetDsp = true
            )
            _uiState.update { it.copy(statusMessage = "تم قص المقطع من ${s / 1000}ث إلى ${e / 1000}ث") }
        }
    }

    fun updateRingtoneStartMs(ms: Long) {
        val dur = _uiState.value.playbackDurationMs
        _uiState.update { it.copy(ringtoneStartMs = ms.coerceIn(0L, max(0L, dur - 1000L))) }
    }

    fun exportRingtone30s() {
        val buf = processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل أو سجّل صوتاً أولاً لقص نغمة الرنين") }
            return
        }
        val st = _uiState.value
        val start = st.ringtoneStartMs
        val end = minOf(buf.durationMs, start + 30_000L)
        viewModelScope.launch {
            val taskId = "ringtone_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "تصدير نغمة رنين 30ث", st.sourceLabel, TaskCategory.AUDIO_STUDIO)
            _uiState.update { it.copy(busyMessage = "جاري قص وتصدير نغمة الرنين (حتى 30 ثانية)...") }

            val ringClip = withContext(Dispatchers.Default) {
                val sliced = AudioDspProcessor.sliceBuffer(buf, start, end)
                AudioDspProcessor.applyFadeInOut(sliced, fadeInMs = 150, fadeOutMs = 450)
            }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val baseName = "${st.metadataTags.title.ifBlank { "Ringtone" }}_30s"
            val fmt = if (st.exportFormat == AudioExportFormat.MP3 || st.exportFormat == AudioExportFormat.M4A_AAC) {
                st.exportFormat
            } else AudioExportFormat.M4A_AAC

            val res = codecEngine.encodeAndSaveAudio(
                buffer = ringClip,
                baseName = baseName,
                format = fmt,
                bitrateOption = st.bitrateOption,
                sampleRateOption = st.sampleRateOption,
                tags = st.metadataTags,
                isRingtone = true,
                saveFolderUri = saveFolder
            )
            res.onSuccess { out ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "نغمة رنين: ${out.fileName}", "المدة: ${out.durationMs / 1000}ث", true)
                _uiState.update {
                    it.copy(
                        busyMessage = null,
                        lastExportedUri = out.uriString,
                        lastExportedName = out.fileName,
                        statusMessage = "تم حفظ نغمة الرنين في Ringtones/Vidyohatek: ${out.fileName}"
                    )
                }
            }.onFailure { err ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل نغمة الرنين", err.message ?: "", false)
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "فشل تصدير نغمة الرنين") }
            }
        }
    }

    fun exportProcessedAudio() {
        val buf = processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "لا يوجد صوت جاهز للتصدير") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            val taskId = "audio_exp_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "تصدير صوت ${st.exportFormat.ext.uppercase()}", st.sourceLabel, TaskCategory.AUDIO_STUDIO)
            _uiState.update { it.copy(busyMessage = "جاري ترميز وحفظ الصوت (${st.exportFormat.ext.uppercase()}) مع الوسوم...") }

            val saveFolder = studioRepository.settings.first().saveFolderUri
            val baseName = st.metadataTags.title.ifBlank { st.sourceLabel.substringBeforeLast('.') }
                .ifBlank { "Vidyohatek_${System.currentTimeMillis()}" }

            val res = codecEngine.encodeAndSaveAudio(
                buffer = buf,
                baseName = baseName,
                format = st.exportFormat,
                bitrateOption = st.bitrateOption,
                sampleRateOption = st.sampleRateOption,
                tags = st.metadataTags,
                isRingtone = false,
                saveFolderUri = saveFolder
            )
            res.onSuccess { out ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "تصدير ${out.fileName}", "${out.sizeBytes / 1024} KB", true)
                val extra = out.usedNativeFallbackNote?.let { " — $it" }.orEmpty()
                _uiState.update {
                    it.copy(
                        busyMessage = null,
                        lastExportedUri = out.uriString,
                        lastExportedName = out.fileName,
                        statusMessage = "تم التصدير بنجاح: ${out.fileName}$extra"
                    )
                }
            }.onFailure { err ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل تصدير الصوت", err.message ?: "", false)
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "فشل تصدير الملف الصوتي") }
            }
        }
    }

    // ---------- Joiner + Auto 200ms Crossfade + Seamless Loop + Bumper Mixer ----------

    fun addCurrentBufferToJoinQueue() {
        val buf = processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "لا يوجد صوت نشط لإضافته للطابور") }
            return
        }
        val id = UUID.randomUUID().toString()
        trackBufferCache[id] = buf.copyBuffer()
        val item = AudioTrackItem(
            id = id,
            title = _uiState.value.metadataTags.title.ifBlank { _uiState.value.sourceLabel },
            uriString = _uiState.value.sourceUriString,
            durationMs = buf.durationMs,
            sampleRate = buf.sampleRate,
            channels = buf.channels
        )
        _uiState.update { it.copy(joinQueue = it.joinQueue + item, statusMessage = "تمت إضافة المسار إلى طابور الدمج") }
    }

    fun addFileUriToJoinQueue(uriString: String) {
        if (uriString.isBlank()) return
        val title = resolveDisplayName(uriString)
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري فك ترميز مسار الدمج: $title") }
            codecEngine.decodeUriToPcm(uriString, maxDurationMs = 180_000L)
                .onSuccess { pcm ->
                    val id = UUID.randomUUID().toString()
                    trackBufferCache[id] = pcm
                    val item = AudioTrackItem(
                        id = id,
                        title = title,
                        uriString = uriString,
                        durationMs = pcm.durationMs,
                        sampleRate = pcm.sampleRate,
                        channels = pcm.channels
                    )
                    _uiState.update {
                        it.copy(
                            busyMessage = null,
                            joinQueue = it.joinQueue + item,
                            statusMessage = "تمت إضافة \"$title\" لطابور الدمج"
                        )
                    }
                }.onFailure { err ->
                    _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر إضافة المسار") }
                }
        }
    }

    fun removeTrackFromJoinQueue(id: String) {
        trackBufferCache.remove(id)
        _uiState.update { it.copy(joinQueue = it.joinQueue.filterNot { item -> item.id == id }) }
    }

    fun setAutoCrossfadeMs(ms: Int) {
        _uiState.update { it.copy(autoCrossfadeMs = ms.coerceIn(0, 2000)) }
    }

    fun joinQueueWithAutoCrossfade() {
        val queue = _uiState.value.joinQueue
        if (queue.size < 2) {
            _uiState.update { it.copy(statusMessage = "أضف مسارين على الأقل لتنفيذ الدمج التلقائي") }
            return
        }
        val cfMs = _uiState.value.autoCrossfadeMs
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري دمج المسارات مع تداخل صوتي ناعم (${cfMs}ms)...") }
            val buffers = queue.mapNotNull { trackBufferCache[it.id] }
            if (buffers.size < 2) {
                _uiState.update { it.copy(busyMessage = null, statusMessage = "تعذر العثور على عينات المسارات") }
                return@launch
            }
            val merged = withContext(Dispatchers.Default) {
                AudioDspProcessor.applyAutoCrossfadeJoin(buffers, crossfadeMs = cfMs)
            }
            setRawBufferAndAnalyze(
                pcm = merged,
                label = "مدمج_Crossfade_${queue.size}",
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم دمج ${queue.size} مقاطع بتداخل ${cfMs}ms ناعم") }
        }
    }

    fun setLoopTargetSec(sec: Int) {
        _uiState.update { it.copy(loopTargetSec = sec.coerceIn(10, 300)) }
    }

    fun extendActiveBufferLoop() {
        val buf = processedPcmBuffer ?: return
        val targetMs = _uiState.value.loopTargetSec * 1000L
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري تمديد الحلقة الصوتية بسلاسة إلى ${_uiState.value.loopTargetSec}ث...") }
            val extended = withContext(Dispatchers.Default) {
                AudioDspProcessor.extendSeamlessLoop(buf, targetDurationMs = targetMs, crossfadeMs = 450)
            }
            setRawBufferAndAnalyze(
                pcm = extended,
                label = "${_uiState.value.sourceLabel.substringBeforeLast('.')}_Loop_${_uiState.value.loopTargetSec}s",
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم تمديد المقطع كحلقة متصلة بسلاسة!") }
        }
    }

    fun updateBumperConfig(
        sfx: BuiltInSfxType = _uiState.value.bumperIntroSfx,
        bg: ProceduralSoundType = _uiState.value.bumperBgType,
        duckDb: Float = _uiState.value.bumperDuckDb
    ) {
        _uiState.update { it.copy(bumperIntroSfx = sfx, bumperBgType = bg, bumperDuckDb = duckDb) }
    }

    fun buildRadioBumperMix() {
        val voice = processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "سجّل تعليقاً صوتياً أو ولّد صوت TTS أولاً ليكون صوت الفاصل الإذاعي") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري مزج الفاصل الإذاعي (مؤثر افتتاحي + صوت + خلفية مع Ducking)...") }
            val mixed = withContext(Dispatchers.Default) {
                val introSfx = AudioSynthesizerEngine.generateBuiltInSfx(st.bumperIntroSfx, voice.sampleRate)
                val paddedVoice = AudioDspProcessor.applyAutoCrossfadeJoin(listOf(introSfx, voice), crossfadeMs = 200)
                val musicBed = AudioSynthesizerEngine.generateProceduralSound(
                    type = st.bumperBgType,
                    durationMs = (paddedVoice.durationMs + 1500L).coerceAtLeast(4000L),
                    bpm = 92,
                    sampleRate = voice.sampleRate
                )
                AudioDspProcessor.mixWithAutoDucking(
                    voice = paddedVoice,
                    background = musicBed,
                    duckAmountDb = st.bumperDuckDb,
                    voiceVolume = 1.0f,
                    bgBaseVolume = 0.65f
                )
            }
            setRawBufferAndAnalyze(
                pcm = mixed,
                label = "فاصل_إذاعي_احترافي",
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم إنتاج الفاصل الإذاعي مع خفض الخلفية التلقائي (Auto-Ducking)!") }
        }
    }

    // ---------- Studio Recorder, Video-Synced Dubbing & Arabic TTS ----------

    fun setRecorderLiveClean(enabled: Boolean) {
        voiceRecorder.setLiveCleanEnabled(enabled)
    }

    fun startStandaloneRecording() {
        val clean = _uiState.value.recorderTelemetry.liveCleanEnabled
        val res = voiceRecorder.startRecording(viewModelScope, cleanMode = clean)
        res.onFailure { err ->
            _uiState.update { it.copy(statusMessage = err.message ?: "تعذر بدء التسجيل الصوتي") }
        }
    }

    fun toggleRecorderPause() {
        voiceRecorder.togglePause()
    }

    fun stopRecordingAndLoadToStudio() {
        val recorded = voiceRecorder.stopAndBuildBuffer()
        if (recorded == null) {
            _uiState.update { it.copy(statusMessage = "التسجيل قصير جداً أو فارغ") }
            return
        }
        viewModelScope.launch {
            setRawBufferAndAnalyze(
                pcm = recorded,
                label = "تسجيل_استوديو_${System.currentTimeMillis() % 10000}",
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(statusMessage = "تم إنهاء التسجيل وتحميله للاستوديو (${recorded.durationMs / 1000}ث)") }
        }
    }

    fun selectVoiceoverVideo(uriString: String) {
        if (uriString.isBlank()) return
        val name = resolveDisplayName(uriString)
        voiceoverPlayer.setMediaItem(MediaItem.fromUri(uriString))
        voiceoverPlayer.prepare()
        _uiState.update {
            it.copy(
                voiceoverVideoUri = uriString,
                voiceoverVideoTitle = name,
                statusMessage = "تم تجهيز الفيديو للدبلجة المتزامنة: $name"
            )
        }
    }

    fun updateDubbingOptions(muteVideo: Boolean, mixOriginal: Boolean) {
        _uiState.update { it.copy(muteVideoDuringDubbing = muteVideo, mixVideoOriginalAudio = mixOriginal) }
    }

    fun startSyncedVideoDubbing() {
        if (_uiState.value.voiceoverVideoUri.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر فيديو للدبلجة المتزامنة أولاً") }
            return
        }
        val clean = _uiState.value.recorderTelemetry.liveCleanEnabled
        val recRes = voiceRecorder.startRecording(viewModelScope, cleanMode = clean)
        recRes.onSuccess {
            voiceoverPlayer.seekTo(0L)
            voiceoverPlayer.volume = if (_uiState.value.muteVideoDuringDubbing) 0f else 0.7f
            voiceoverPlayer.play()
            _uiState.update { it.copy(isDubbingRecording = true) }
        }.onFailure { err ->
            _uiState.update { it.copy(statusMessage = err.message ?: "تعذر بدء الدبلجة الصوتية") }
        }
    }

    fun stopSyncedVideoDubbing() {
        voiceoverPlayer.pause()
        val voice = voiceRecorder.stopAndBuildBuffer()
        val videoUri = _uiState.value.voiceoverVideoUri
        val mixOrig = _uiState.value.mixVideoOriginalAudio
        _uiState.update { it.copy(isDubbingRecording = false) }
        if (voice == null) {
            _uiState.update { it.copy(statusMessage = "لم يتم التقاط صوت دبلجة كافٍ") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري مزج التعليق الصوتي مع الفيديو...") }
            val finalPcm = if (mixOrig && videoUri.isNotBlank()) {
                val origAudio = codecEngine.decodeUriToPcm(videoUri, maxDurationMs = 180_000L).getOrNull()
                if (origAudio != null) {
                    withContext(Dispatchers.Default) {
                        AudioDspProcessor.mixWithAutoDucking(
                            voice = voice,
                            background = origAudio,
                            duckAmountDb = -16f,
                            voiceVolume = 1.0f,
                            bgBaseVolume = 0.55f
                        )
                    }
                } else voice
            } else voice

            setRawBufferAndAnalyze(
                pcm = finalPcm,
                label = "دبلجة_${_uiState.value.voiceoverVideoTitle.substringBeforeLast('.')}",
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم إنهاء الدبلجة المتزامنة وتحميل الناتج للاستوديو!") }
        }
    }

    fun updateTtsInput(text: String, rate: Float, pitch: Float) {
        _uiState.update { it.copy(ttsText = text, ttsRate = rate, ttsPitch = pitch) }
    }

    fun previewArabicTts() {
        val st = _uiState.value
        viewModelScope.launch {
            val ok = ttsSynthesizer.speakPreview(st.ttsText, st.ttsRate, st.ttsPitch)
            if (!ok) {
                _uiState.update { it.copy(statusMessage = "محرك القارئ الآلي TTS غير متاح أو النص فارغ") }
            }
        }
    }

    fun synthesizeTtsToStudio() {
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري تحويل النص العربي إلى ملف صوتي PCM...") }
            val res = ttsSynthesizer.synthesizeToBuffer(st.ttsText, st.ttsRate, st.ttsPitch)
            res.onSuccess { pcm ->
                setRawBufferAndAnalyze(
                    pcm = pcm,
                    label = "قراءة_آلية_TTS",
                    uriString = "",
                    resetDsp = true
                )
                _uiState.update { it.copy(busyMessage = null, statusMessage = "تم توليد صوت القارئ الآلي وتحميله للمعالجة والتصدير!") }
            }.onFailure { err ->
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر توليد الصوت من النص") }
            }
        }
    }

    // ---------- Procedural Generators, 10 Built-In SFX Pads & Audiogram Pro ----------

    fun updateProceduralConfig(type: ProceduralSoundType, durationSec: Int, bpm: Int) {
        _uiState.update {
            it.copy(
                proceduralType = type,
                proceduralDurationSec = durationSec.coerceIn(3, 120),
                proceduralBpm = bpm.coerceIn(45, 200)
            )
        }
    }

    fun generateProceduralAndLoad() {
        val st = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(busyMessage = "جاري توليد ${st.proceduralType.labelAr}...") }
            val pcm = withContext(Dispatchers.Default) {
                AudioSynthesizerEngine.generateProceduralSound(
                    type = st.proceduralType,
                    durationMs = st.proceduralDurationSec * 1000L,
                    bpm = st.proceduralBpm,
                    sampleRate = 44100
                )
            }
            setRawBufferAndAnalyze(
                pcm = pcm,
                label = st.proceduralType.labelAr,
                uriString = "",
                resetDsp = true
            )
            _uiState.update { it.copy(busyMessage = null, statusMessage = "تم توليد \"${st.proceduralType.labelAr}\" بنجاح!") }
        }
    }

    fun triggerBuiltInSfx(sfx: BuiltInSfxType, addToJoinQueueToo: Boolean = false) {
        viewModelScope.launch {
            val sfxPcm = withContext(Dispatchers.Default) {
                AudioSynthesizerEngine.generateBuiltInSfx(sfx, 44100)
            }
            if (addToJoinQueueToo) {
                val id = UUID.randomUUID().toString()
                trackBufferCache[id] = sfxPcm
                val item = AudioTrackItem(id, sfx.labelAr, "", sfxPcm.durationMs, sfxPcm.sampleRate, sfxPcm.channels)
                _uiState.update {
                    it.copy(
                        joinQueue = it.joinQueue + item,
                        statusMessage = "تمت إضافة مؤثر \"${sfx.labelAr}\" إلى طابور الدمج"
                    )
                }
            } else {
                setRawBufferAndAnalyze(sfxPcm, sfx.labelAr, "", resetDsp = true)
                previewPlayer.play()
            }
        }
    }

    fun updateAudiogramConfig(title: String, subtitle: String, style: AudiogramVisualStyle, accentHex: Long) {
        _uiState.update {
            it.copy(
                audiogramTitle = title,
                audiogramSubtitle = subtitle,
                audiogramStyle = style,
                audiogramAccentHex = accentHex
            )
        }
    }

    fun generateAudiogramMp4() {
        val buf = processedPcmBuffer ?: run {
            _uiState.update { it.copy(statusMessage = "حمّل أو سجّل صوتاً أولاً لصنع فيديو Audiogram") }
            return
        }
        val st = _uiState.value
        viewModelScope.launch {
            val taskId = "audiogram_${UUID.randomUUID()}"
            taskCenterManager.startTask(taskId, "توليد فيديو Audiogram Pro", st.audiogramTitle, TaskCategory.AUDIO_STUDIO, indeterminate = false)
            _uiState.update { it.copy(busyMessage = "جاري رندر فيديو Audiogram Pro بدقة H.264...") }

            val coverBmp = loadCoverBitmapSafe(st.metadataTags.coverArtUri)
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val res = audiogramGenerator.generateAudiogramMp4(
                audioBuffer = buf,
                title = st.audiogramTitle,
                subtitle = st.audiogramSubtitle,
                style = st.audiogramStyle,
                accentColorArgb = st.audiogramAccentHex.toInt(),
                coverBitmap = coverBmp,
                saveFolderUri = saveFolder,
                onProgress = { pct ->
                    taskCenterManager.updateTask(taskId, pct / 100f, "رندر الإطارات: $pct%")
                }
            )
            coverBmp?.recycle()
            res.onSuccess { mp4Uri ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "Audiogram Pro MP4", st.audiogramTitle, true)
                _uiState.update {
                    it.copy(
                        busyMessage = null,
                        lastExportedUri = mp4Uri,
                        lastExportedName = "${st.audiogramTitle}.mp4",
                        statusMessage = "تم إنشاء وحفظ فيديو Audiogram MP4 في Movies/Vidyohatek/Audiograms!"
                    )
                }
            }.onFailure { err ->
                taskCenterManager.finishTask(taskId, "AUDIO_STUDIO", "فشل Audiogram Pro", err.message ?: "", false)
                _uiState.update { it.copy(busyMessage = null, statusMessage = err.message ?: "تعذر تصدير فيديو Audiogram") }
            }
        }
    }

    // ---------- Preview Playback & Live 32-Band FFT Meter Helpers ----------

    private suspend fun preparePreviewPlayer(buffer: PcmAudioBuffer) {
        val wavFile = withContext(Dispatchers.IO) {
            previewWavFile?.delete()
            val f = File(context.cacheDir, "studio_preview_${System.currentTimeMillis()}.wav")
            AudioCodecAndTagEngine.writeWavPcm16(buffer, f)
            f
        }
        previewWavFile = wavFile
        previewPlayer.stop()
        previewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(wavFile)))
        previewPlayer.prepare()
    }

    private fun startLiveMeterLoop() {
        meterJob?.cancel()
        meterJob = viewModelScope.launch {
            while (isActive && previewPlayer.isPlaying) {
                val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
                _uiState.update { it.copy(playbackPositionMs = pos) }
                updateSpectrumForTimestamp(pos)
                delay(50L)
            }
        }
    }

    private fun stopLiveMeterLoop() {
        meterJob?.cancel()
        meterJob = null
    }

    private fun updateSpectrumForTimestamp(posMs: Long) {
        val buf = processedPcmBuffer ?: return
        val startFrame = ((posMs * buf.sampleRate) / 1000L).toInt().coerceIn(0, max(0, buf.frameCount - 1))
        val bands = AudioFftAndAnalysisEngine.compute32BandSpectrum(buf, startFrame, 1024)
        var peak = 0f
        val end = minOf(buf.frameCount, startFrame + 512)
        for (i in startFrame until end) {
            val a = max(abs(buf.left[i]), abs(buf.right[i]))
            if (a > peak) peak = a
        }
        val dbfs = if (peak > 1e-5f) (20f * log10(peak)).coerceIn(-60f, 0f) else -60f
        _uiState.update { it.copy(liveSpectrum32 = bands, liveDbfs = dbfs) }
    }

    private suspend fun loadCoverBitmapSafe(uriStr: String): Bitmap? = withContext(Dispatchers.IO) {
        if (uriStr.isBlank()) return@withContext null
        runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { inp ->
                BitmapFactory.decodeStream(inp)
            }
        }.getOrNull()
    }

    private fun resolveDisplayName(uriStr: String): String {
        val uri = Uri.parse(uriStr)
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "ملف_صوتي"
    }

    override fun onCleared() {
        stopLiveMeterLoop()
        voiceRecorder.release()
        ttsSynthesizer.release()
        previewPlayer.removeListener(previewListener)
        previewPlayer.release()
        voiceoverPlayer.release()
        previewWavFile?.delete()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val codecEngine: AudioCodecAndTagEngine,
        private val audiogramGenerator: AudiogramVideoGenerator,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AudioStudioViewModel(
                context = context,
                studioRepository = studioRepository,
                codecEngine = codecEngine,
                audiogramGenerator = audiogramGenerator,
                taskCenterManager = taskCenterManager,
                savedStateHandle = SavedStateHandle()
            ) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return AudioStudioViewModel(
                context = context,
                studioRepository = studioRepository,
                codecEngine = codecEngine,
                audiogramGenerator = audiogramGenerator,
                taskCenterManager = taskCenterManager,
                savedStateHandle = extras.createSavedStateHandle()
            ) as T
        }
    }

    companion object {
        private const val KEY_TAB = "audio_tab"
        private const val KEY_SOURCE_URI = "audio_source_uri"

        private fun restoreState(handle: SavedStateHandle): AudioStudioUiState {
            val tab = handle.get<String>(KEY_TAB)?.let { n ->
                AudioStudioTab.entries.firstOrNull { it.name == n }
            } ?: AudioStudioTab.EXTRACT_CONVERT
            return AudioStudioUiState(
                selectedTab = tab,
                sourceUriString = handle[KEY_SOURCE_URI] ?: ""
            )
        }
    }
}
