package com.example.ui.screens.stage10

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.repository.StudioRepository
import com.example.data.stage10.AudioInputDeviceOption
import com.example.data.stage10.CameraAndSensorTelemetryEngine
import com.example.data.stage10.CameraFilterPreset
import com.example.data.stage10.HorizonTiltState
import com.example.data.stage10.LiveCameraTelemetry
import com.example.data.stage10.ReactionAndMultiTakeEngine
import com.example.data.stage10.SceneTakeRecord
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TeleprompterUiState(
    val scripts: List<PrompterScriptEntity> = emptyList(),
    val activeScript: PrompterScriptEntity? = null,
    val scenes: List<PrompterSceneEntity> = emptyList(),
    val selectedSceneId: Long = 0L,
    val takes: List<SceneTakeRecord> = emptyList(),

    // Teleprompter Scroll & Text Settings
    val isScrolling: Boolean = false,
    val mirrorMode: Boolean = false,
    val scrollSpeedWpm: Int = 120,
    val fontSizeSp: Int = 28,
    val voiceActivatedScroll: Boolean = false,
    val volumeButtonScrollEnabled: Boolean = true,
    val clapToRecordEnabled: Boolean = false,
    val motionFaceAutoRecordEnabled: Boolean = false,
    val isVoiceCurrentlySpeaking: Boolean = false,

    // Camera & Pro Controls
    val useFrontCamera: Boolean = true,
    val torchEnabled: Boolean = false,
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    val targetDurationSec: Int = 60,
    val aeAfLockEnabled: Boolean = false,
    val awbLockEnabled: Boolean = false,
    val exposureIndex: Int = 0,
    val exposureMin: Int = -6,
    val exposureMax: Int = 6,

    // Guides & Telemetry Overlays
    val showRuleOfThirds: Boolean = true,
    val showEyeLineGuide: Boolean = true,
    val eyeLineYFraction: Float = 0.22f,
    val showHorizonLevel: Boolean = true,
    val showHistogram: Boolean = true,
    val enableZebra: Boolean = false,
    val enableFocusPeaking: Boolean = false,
    val documentaryTimestampMode: Boolean = false,
    val filterPreset: CameraFilterPreset = CameraFilterPreset.STANDARD,

    // Audio Devices & Telemetry
    val inputDevices: List<AudioInputDeviceOption> = emptyList(),
    val selectedDeviceId: Int? = null,
    val horizonTilt: HorizonTiltState = HorizonTiltState(),
    val telemetry: LiveCameraTelemetry = LiveCameraTelemetry(),
    val faceDetectedFrames: Int = 0,

    // Dictation & Merging
    val isDictatingArabic: Boolean = false,
    val isMergingTakes: Boolean = false,
    val lastSavedVideoUri: String = "",
    val statusMessage: String? = null
)

class TeleprompterViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(TeleprompterUiState())
    val uiState: StateFlow<TeleprompterUiState> = _uiState.asStateFlow()

    private val _scrollDeltaEvents = MutableSharedFlow<Float>(extraBufferCapacity = 32)
    val scrollDeltaEvents: SharedFlow<Float> = _scrollDeltaEvents.asSharedFlow()

    private val _recordToggleTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val recordToggleTrigger: SharedFlow<Unit> = _recordToggleTrigger.asSharedFlow()

    private var scenesJob: Job? = null
    private var horizonJob: Job? = null
    private val voiceMonitor = CameraAndSensorTelemetryEngine.LiveVoiceMonitor(context)
    private var speechRecognizer: SpeechRecognizer? = null

    init {
        refreshAudioDevices()
        observeScriptsAndEnsureDefault()
        startHorizonSensor()
    }

    private fun observeScriptsAndEnsureDefault() {
        viewModelScope.launch {
            studioRepository.scripts.collect { list ->
                if (list.isEmpty()) {
                    val sid = studioRepository.savePrompterScript(
                        PrompterScriptEntity(
                            title = "سكريبت الحلقة الأولى",
                            scrollSpeedWpm = 125,
                            fontSizeSp = 28,
                            mirrorMode = false
                        )
                    )
                    studioRepository.savePrompterScene(
                        PrompterSceneEntity(
                            scriptId = sid,
                            orderIndex = 0,
                            heading = "المقدمة الترحيبية",
                            bodyText = "أهلاً بكم في فيديوهاتك! في هذا المقطع السريع سنتعلم كيف نصنع محتوى احترافياً باستخدام المُلَقّن الذكي والتحكم الكامل بالكاميرا.",
                            estimatedSeconds = 20
                        )
                    )
                    studioRepository.savePrompterScene(
                        PrompterSceneEntity(
                            scriptId = sid,
                            orderIndex = 1,
                            heading = "النقطة الرئيسية",
                            bodyText = "تأكد من إبقاء عينيك بمحاذاة خط النظر أعلى الشاشة، واضغط زر التمويه أو التجميد للإضاءة لتبدو الصورة سينمائية.",
                            estimatedSeconds = 25
                        )
                    )
                } else {
                    val currentActiveId = _uiState.value.activeScript?.id
                    val selected = list.firstOrNull { it.id == currentActiveId } ?: list.first()
                    _uiState.update {
                        it.copy(
                            scripts = list,
                            activeScript = selected,
                            mirrorMode = selected.mirrorMode,
                            scrollSpeedWpm = selected.scrollSpeedWpm,
                            fontSizeSp = selected.fontSizeSp
                        )
                    }
                    if (currentActiveId != selected.id) {
                        observeScenesForScript(selected.id)
                    }
                }
            }
        }
    }

    private fun observeScenesForScript(scriptId: Long) {
        scenesJob?.cancel()
        scenesJob = viewModelScope.launch {
            val savedTakes = reactionMultiTakeEngine.loadTakesForScript(scriptId)
            _uiState.update { it.copy(takes = savedTakes) }
            studioRepository.observePrompterScenes(scriptId).collect { scenes ->
                val curSceneId = _uiState.value.selectedSceneId
                val nextSceneId = scenes.firstOrNull { it.id == curSceneId }?.id ?: (scenes.firstOrNull()?.id ?: 0L)
                val totalEst = scenes.sumOf { it.estimatedSeconds }.coerceAtLeast(15)
                _uiState.update {
                    it.copy(
                        scenes = scenes,
                        selectedSceneId = nextSceneId,
                        targetDurationSec = totalEst
                    )
                }
            }
        }
    }

    fun selectScript(script: PrompterScriptEntity) {
        _uiState.update {
            it.copy(
                activeScript = script,
                mirrorMode = script.mirrorMode,
                scrollSpeedWpm = script.scrollSpeedWpm,
                fontSizeSp = script.fontSizeSp
            )
        }
        observeScenesForScript(script.id)
    }

    fun selectScene(sceneId: Long) {
        _uiState.update { it.copy(selectedSceneId = sceneId) }
    }

    fun createNewScript(title: String, initialBody: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val sid = studioRepository.savePrompterScript(
                PrompterScriptEntity(
                    title = title.trim(),
                    scrollSpeedWpm = _uiState.value.scrollSpeedWpm,
                    fontSizeSp = _uiState.value.fontSizeSp,
                    mirrorMode = _uiState.value.mirrorMode
                )
            )
            studioRepository.savePrompterScene(
                PrompterSceneEntity(
                    scriptId = sid,
                    orderIndex = 0,
                    heading = "المشهد 1",
                    bodyText = initialBody.ifBlank { "اكتب نص المشهد الأول هنا أو استخدم الإملاء الصوتي بالعربية..." },
                    estimatedSeconds = 30
                )
            )
            val created = studioRepository.scripts.first().firstOrNull { it.id == sid }
            if (created != null) selectScript(created)
            _uiState.update { it.copy(statusMessage = "تم حفظ السكريبت في قاعدة البيانات") }
        }
    }

    fun deleteActiveScript() {
        val active = _uiState.value.activeScript ?: return
        viewModelScope.launch {
            reactionMultiTakeEngine.clearTakesForScript(active.id)
            studioRepository.deletePrompterScript(active.id)
            _uiState.update { it.copy(statusMessage = "تم حذف السكريبت") }
        }
    }

    fun saveScene(sceneId: Long, heading: String, bodyText: String, estimatedSeconds: Int) {
        val script = _uiState.value.activeScript ?: return
        viewModelScope.launch {
            val existing = _uiState.value.scenes.firstOrNull { it.id == sceneId }
            val entity = if (existing != null) {
                existing.copy(
                    heading = heading.trim().ifBlank { existing.heading },
                    bodyText = bodyText.trim(),
                    estimatedSeconds = estimatedSeconds.coerceIn(5, 600)
                )
            } else {
                PrompterSceneEntity(
                    scriptId = script.id,
                    orderIndex = _uiState.value.scenes.size,
                    heading = heading.trim().ifBlank { "المشهد ${_uiState.value.scenes.size + 1}" },
                    bodyText = bodyText.trim(),
                    estimatedSeconds = estimatedSeconds.coerceIn(5, 600)
                )
            }
            val savedId = studioRepository.savePrompterScene(entity)
            _uiState.update { it.copy(selectedSceneId = savedId, statusMessage = "تم حفظ المشهد") }
        }
    }

    fun deleteScene(sceneId: Long) {
        viewModelScope.launch {
            studioRepository.deletePrompterScene(sceneId)
        }
    }

    fun updateScriptScrollSettings(
        wpm: Int? = null,
        fontSizeSp: Int? = null,
        mirrorMode: Boolean? = null
    ) {
        val cur = _uiState.value
        val newWpm = wpm ?: cur.scrollSpeedWpm
        val newSize = fontSizeSp ?: cur.fontSizeSp
        val newMirror = mirrorMode ?: cur.mirrorMode
        _uiState.update { it.copy(scrollSpeedWpm = newWpm, fontSizeSp = newSize, mirrorMode = newMirror) }
        val active = cur.activeScript ?: return
        viewModelScope.launch {
            studioRepository.savePrompterScript(
                active.copy(
                    scrollSpeedWpm = newWpm,
                    fontSizeSp = newSize,
                    mirrorMode = newMirror
                )
            )
        }
    }

    fun toggleScrolling() {
        _uiState.update { it.copy(isScrolling = !it.isScrolling) }
    }

    fun toggleVoiceActivatedScroll(enabled: Boolean) {
        _uiState.update { it.copy(voiceActivatedScroll = enabled) }
        syncVoiceMonitor()
    }

    fun toggleClapToRecord(enabled: Boolean) {
        _uiState.update { it.copy(clapToRecordEnabled = enabled) }
        syncVoiceMonitor()
    }

    fun toggleVolumeButtonScroll(enabled: Boolean) {
        _uiState.update { it.copy(volumeButtonScrollEnabled = enabled) }
    }

    fun toggleMotionFaceAutoRecord(enabled: Boolean) {
        _uiState.update { it.copy(motionFaceAutoRecordEnabled = enabled, faceDetectedFrames = 0) }
    }

    fun onVolumeKeyScroll(stepPx: Float) {
        if (_uiState.value.volumeButtonScrollEnabled) {
            _scrollDeltaEvents.tryEmit(stepPx)
        }
    }

    private fun syncVoiceMonitor() {
        val s = _uiState.value
        if (s.voiceActivatedScroll || s.clapToRecordEnabled) {
            voiceMonitor.start(
                scope = viewModelScope,
                preferredDeviceId = s.selectedDeviceId,
                onResult = { res ->
                    _uiState.update { it.copy(isVoiceCurrentlySpeaking = res.isVoiceActive) }
                },
                onClapDetected = {
                    if (_uiState.value.clapToRecordEnabled) {
                        _recordToggleTrigger.tryEmit(Unit)
                    }
                }
            )
        } else {
            voiceMonitor.stop()
            _uiState.update { it.copy(isVoiceCurrentlySpeaking = false) }
        }
    }

    fun refreshAudioDevices() {
        val list = CameraAndSensorTelemetryEngine.listInputAudioDevices(context)
        val preferredExt = list.firstOrNull { it.isExternal }?.id ?: list.firstOrNull()?.id
        _uiState.update {
            it.copy(
                inputDevices = list,
                selectedDeviceId = it.selectedDeviceId ?: preferredExt
            )
        }
    }

    fun selectAudioDevice(id: Int) {
        _uiState.update { it.copy(selectedDeviceId = id) }
        syncVoiceMonitor()
    }

    private fun startHorizonSensor() {
        horizonJob?.cancel()
        horizonJob = viewModelScope.launch {
            CameraAndSensorTelemetryEngine.observeHorizonTilt(context).collect { tilt ->
                _uiState.update { it.copy(horizonTilt = tilt) }
            }
        }
    }

    fun onLiveTelemetry(telemetry: LiveCameraTelemetry) {
        val s = _uiState.value
        var nextFaceStreak = s.faceDetectedFrames
        if (s.motionFaceAutoRecordEnabled && !s.isRecording) {
            if (telemetry.faceDetected || telemetry.motionScore >= 0.09f) {
                nextFaceStreak++
                if (nextFaceStreak >= 8) {
                    nextFaceStreak = 0
                    _uiState.update { it.copy(motionFaceAutoRecordEnabled = false, statusMessage = "تم بدء التسجيل تلقائياً عند رصد الوجه/الحركة") }
                    _recordToggleTrigger.tryEmit(Unit)
                }
            } else {
                nextFaceStreak = 0
            }
        } else {
            nextFaceStreak = 0
        }
        _uiState.update { it.copy(telemetry = telemetry, faceDetectedFrames = nextFaceStreak) }
    }

    fun onCameraSwitch() {
        _uiState.update { it.copy(useFrontCamera = !it.useFrontCamera, torchEnabled = false) }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun toggleAeAfLock() {
        _uiState.update { it.copy(aeAfLockEnabled = !it.aeAfLockEnabled) }
    }

    fun toggleAwbLock() {
        _uiState.update { it.copy(awbLockEnabled = !it.awbLockEnabled) }
    }

    fun setExposureIndex(idx: Int) {
        val s = _uiState.value
        _uiState.update { it.copy(exposureIndex = idx.coerceIn(s.exposureMin, s.exposureMax)) }
    }

    fun setExposureBounds(minIdx: Int, maxIdx: Int) {
        _uiState.update { it.copy(exposureMin = minIdx, exposureMax = maxIdx) }
    }

    fun setTargetDurationSec(sec: Int) {
        _uiState.update { it.copy(targetDurationSec = sec.coerceIn(10, 600)) }
    }

    fun setEyeLineYFraction(frac: Float) {
        _uiState.update { it.copy(eyeLineYFraction = frac.coerceIn(0.08f, 0.55f)) }
    }

    fun toggleOverlayOptions(
        ruleOfThirds: Boolean? = null,
        eyeLine: Boolean? = null,
        horizonLevel: Boolean? = null,
        histogram: Boolean? = null,
        zebra: Boolean? = null,
        focusPeaking: Boolean? = null,
        docTimestamp: Boolean? = null
    ) {
        _uiState.update {
            it.copy(
                showRuleOfThirds = ruleOfThirds ?: it.showRuleOfThirds,
                showEyeLineGuide = eyeLine ?: it.showEyeLineGuide,
                showHorizonLevel = horizonLevel ?: it.showHorizonLevel,
                showHistogram = histogram ?: it.showHistogram,
                enableZebra = zebra ?: it.enableZebra,
                enableFocusPeaking = focusPeaking ?: it.enableFocusPeaking,
                documentaryTimestampMode = docTimestamp ?: it.documentaryTimestampMode
            )
        }
    }

    fun setFilterPreset(preset: CameraFilterPreset) {
        _uiState.update { it.copy(filterPreset = preset) }
    }

    fun updateRecordingState(recording: Boolean, paused: Boolean, elapsedMs: Long? = null) {
        _uiState.update {
            it.copy(
                isRecording = recording,
                isPaused = paused,
                recordingElapsedMs = elapsedMs ?: it.recordingElapsedMs,
                isScrolling = if (recording && !paused) true else if (!recording) false else it.isScrolling
            )
        }
    }

    fun onSceneTakeFinalized(filePath: String, contentUriString: String, durationMs: Long) {
        val script = _uiState.value.activeScript ?: return
        val scene = _uiState.value.scenes.firstOrNull { it.id == _uiState.value.selectedSceneId }
        val take = SceneTakeRecord(
            sceneId = scene?.id ?: System.currentTimeMillis(),
            sceneTitle = scene?.heading ?: "لقطة سريعة",
            videoPath = filePath,
            videoUriString = contentUriString,
            durationMs = durationMs
        )
        val updatedTakes = reactionMultiTakeEngine.saveTakeForScript(script.id, take)
        _uiState.update {
            it.copy(
                takes = updatedTakes,
                isRecording = false,
                isPaused = false,
                lastSavedVideoUri = contentUriString,
                statusMessage = "تم حفظ لقطة '${take.sceneTitle}'"
            )
        }
    }

    fun mergeAllRecordedTakes() {
        val takes = _uiState.value.takes
        if (takes.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "سجّل مشهداً واحداً على الأقل أولاً") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isMergingTakes = true) }
            val taskId = "prompter_merge_${System.currentTimeMillis()}"
            taskCenterManager.startTask(
                id = taskId,
                title = "دمج مشاهد المُلَقّن (${takes.size})",
                detail = "جاري المعالجة عبر Media3 Transformer",
                category = TaskCategory.CAPTURE_STUDIO
            )
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val res = reactionMultiTakeEngine.mergeSceneTakesWithMedia3(takes, saveFolder)
            res.onSuccess { out ->
                val uri = out.outputUris.firstOrNull().orEmpty()
                val msg = out.note ?: "تم دمج المشاهد بنجاح"
                taskCenterManager.finishTask(taskId, "PROMPTER_MERGE", "دمج متعدد اللقطات", msg, true)
                _uiState.update {
                    it.copy(
                        isMergingTakes = false,
                        lastSavedVideoUri = uri,
                        statusMessage = msg
                    )
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "فشل دمج المشاهد"
                taskCenterManager.finishTask(taskId, "PROMPTER_MERGE", "دمج متعدد اللقطات", msg, false)
                _uiState.update {
                    it.copy(isMergingTakes = false, statusMessage = msg)
                }
            }
        }
    }

    /**
     * Live Arabic SpeechRecognizer dictation appended cleanly into active scene body.
     */
    fun toggleArabicDictation() {
        if (_uiState.value.isDictatingArabic) {
            runCatching { speechRecognizer?.stopListening() }
            _uiState.update { it.copy(isDictatingArabic = false) }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _uiState.update { it.copy(statusMessage = "خدمة التعرف الصوتي غير متوفرة على هذا الجهاز") }
            return
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _uiState.update { it.copy(isDictatingArabic = true, statusMessage = "تحدث بالعربية الآن للإملاء...") }
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                _uiState.update { it.copy(isDictatingArabic = false) }
            }
            override fun onError(error: Int) {
                _uiState.update { it.copy(isDictatingArabic = false, statusMessage = "تعذر إكمال الإملاء الصوتي (رمز $error)") }
            }
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                _uiState.update { it.copy(isDictatingArabic = false) }
                if (spoken.isNotBlank()) {
                    val scene = _uiState.value.scenes.firstOrNull { it.id == _uiState.value.selectedSceneId }
                    if (scene != null) {
                        val combined = if (scene.bodyText.isBlank()) spoken else "${scene.bodyText}\n$spoken"
                        saveScene(scene.id, scene.heading, combined, scene.estimatedSeconds)
                    } else {
                        createNewScript("نص مُملَى صوتياً", spoken)
                    }
                }
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
        }
        recognizer.startListening(intent)
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        voiceMonitor.stop()
        runCatching { speechRecognizer?.destroy() }
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TeleprompterViewModel(context.applicationContext, studioRepository, reactionMultiTakeEngine, taskCenterManager) as T
        }
    }
}
