package com.example.feature.teleprompter

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.stage10.ReactionAndMultiTakeEngine
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.CameraFilterPreset
import com.example.data.model.LiveCameraTelemetry
import com.example.data.model.SceneTakeRecord
import com.example.data.model.TaskCategory
import com.example.data.repository.CaptureAndTeleprompterGateway
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class TeleprompterViewModel(
    private val studioRepository: StudioRepository,
    private val captureGateway: CaptureAndTeleprompterGateway,
    private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val scriptHelper = TeleprompterScriptHelper(studioRepository, reactionMultiTakeEngine)
    private val _uiState = MutableStateFlow(TeleprompterUiState())
    val uiState: StateFlow<TeleprompterUiState> = _uiState.asStateFlow()

    private val _scrollDeltaEvents = MutableSharedFlow<Float>(extraBufferCapacity = 32)
    val scrollDeltaEvents: SharedFlow<Float> = _scrollDeltaEvents.asSharedFlow()

    private val _recordToggleTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val recordToggleTrigger: SharedFlow<Unit> = _recordToggleTrigger.asSharedFlow()

    private var scenesJob: Job? = null
    private var horizonJob: Job? = null

    init {
        refreshAudioDevices()
        observeScriptsAndEnsureDefault()
        startHorizonSensor()
    }

    private fun observeScriptsAndEnsureDefault() {
        viewModelScope.launch {
            studioRepository.scripts.collect { list ->
                if (list.isEmpty()) {
                    scriptHelper.ensureDefaultScriptIfEmpty()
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
                    it.copy(scenes = scenes, selectedSceneId = nextSceneId, targetDurationSec = totalEst)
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
            val s = _uiState.value
            val created = scriptHelper.createScript(title, initialBody, s.scrollSpeedWpm, s.fontSizeSp, s.mirrorMode)
            if (created != null) selectScript(created)
            _uiState.update { it.copy(statusMessage = "تم حفظ السكريبت في قاعدة البيانات") }
        }
    }

    fun deleteActiveScript() {
        val active = _uiState.value.activeScript ?: return
        viewModelScope.launch {
            scriptHelper.deleteScript(active.id)
            _uiState.update { it.copy(statusMessage = "تم حذف السكريبت") }
        }
    }

    fun saveScene(sceneId: Long, heading: String, bodyText: String, estimatedSeconds: Int) {
        val script = _uiState.value.activeScript ?: return
        viewModelScope.launch {
            val savedId = scriptHelper.saveScene(script.id, _uiState.value.scenes, sceneId, heading, bodyText, estimatedSeconds)
            _uiState.update { it.copy(selectedSceneId = savedId, statusMessage = "تم حفظ المشهد") }
        }
    }

    fun updateScriptScrollSettings(wpm: Int? = null, fontSizeSp: Int? = null, mirrorMode: Boolean? = null) {
        val cur = _uiState.value
        val newWpm = wpm ?: cur.scrollSpeedWpm
        val newSize = fontSizeSp ?: cur.fontSizeSp
        val newMirror = mirrorMode ?: cur.mirrorMode
        _uiState.update { it.copy(scrollSpeedWpm = newWpm, fontSizeSp = newSize, mirrorMode = newMirror) }
        val active = cur.activeScript ?: return
        viewModelScope.launch {
            studioRepository.savePrompterScript(active.copy(scrollSpeedWpm = newWpm, fontSizeSp = newSize, mirrorMode = newMirror))
        }
    }

    fun toggleScrolling() = _uiState.update { it.copy(isScrolling = !it.isScrolling) }

    fun toggleVoiceActivatedScroll(enabled: Boolean) {
        _uiState.update { it.copy(voiceActivatedScroll = enabled) }
        syncVoiceMonitor()
    }

    fun toggleClapToRecord(enabled: Boolean) {
        _uiState.update { it.copy(clapToRecordEnabled = enabled) }
        syncVoiceMonitor()
    }

    fun toggleVolumeButtonScroll(enabled: Boolean) = _uiState.update { it.copy(volumeButtonScrollEnabled = enabled) }

    fun toggleMotionFaceAutoRecord(enabled: Boolean) = _uiState.update { it.copy(motionFaceAutoRecordEnabled = enabled, faceDetectedFrames = 0) }

    fun onVolumeKeyScroll(stepPx: Float) {
        if (_uiState.value.volumeButtonScrollEnabled) _scrollDeltaEvents.tryEmit(stepPx)
    }

    private fun syncVoiceMonitor() {
        val s = _uiState.value
        if (s.voiceActivatedScroll || s.clapToRecordEnabled) {
            captureGateway.startVoiceMonitor(
                scope = viewModelScope,
                preferredDeviceId = s.selectedDeviceId,
                onResult = { res -> _uiState.update { it.copy(isVoiceCurrentlySpeaking = res.isVoiceActive) } },
                onClapDetected = { if (_uiState.value.clapToRecordEnabled) _recordToggleTrigger.tryEmit(Unit) }
            )
        } else {
            captureGateway.stopVoiceMonitor()
            _uiState.update { it.copy(isVoiceCurrentlySpeaking = false) }
        }
    }

    fun refreshAudioDevices() {
        val list = captureGateway.listInputAudioDevices()
        val preferredExt = list.firstOrNull { it.isExternal }?.id ?: list.firstOrNull()?.id
        _uiState.update { it.copy(inputDevices = list, selectedDeviceId = it.selectedDeviceId ?: preferredExt) }
    }

    fun selectAudioDevice(id: Int) {
        _uiState.update { it.copy(selectedDeviceId = id) }
        syncVoiceMonitor()
    }

    private fun startHorizonSensor() {
        horizonJob?.cancel()
        horizonJob = viewModelScope.launch {
            captureGateway.observeHorizonTilt().collect { tilt -> _uiState.update { it.copy(horizonTilt = tilt) } }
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
            } else nextFaceStreak = 0
        } else nextFaceStreak = 0
        _uiState.update { it.copy(telemetry = telemetry, faceDetectedFrames = nextFaceStreak) }
    }

    fun onCameraSwitch() = _uiState.update { it.copy(useFrontCamera = !it.useFrontCamera, torchEnabled = false) }
    fun toggleTorch() = _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    fun toggleAeAfLock() = _uiState.update { it.copy(aeAfLockEnabled = !it.aeAfLockEnabled) }
    fun toggleAwbLock() = _uiState.update { it.copy(awbLockEnabled = !it.awbLockEnabled) }

    fun setExposureIndex(idx: Int) {
        val s = _uiState.value
        _uiState.update { it.copy(exposureIndex = idx.coerceIn(s.exposureMin, s.exposureMax)) }
    }

    fun setExposureBounds(minIdx: Int, maxIdx: Int) = _uiState.update { it.copy(exposureMin = minIdx, exposureMax = maxIdx) }
    fun setTargetDurationSec(sec: Int) = _uiState.update { it.copy(targetDurationSec = sec.coerceIn(10, 600)) }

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

    fun setFilterPreset(preset: CameraFilterPreset) = _uiState.update { it.copy(filterPreset = preset) }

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

    fun createPrompterTakeFile(): File = captureGateway.createPrompterTakeFile()

    fun finalizeRecordedTake(file: File, durationMs: Long) {
        viewModelScope.launch {
            val contentUri = captureGateway.publishMp4ToMediaStore(file)
            onSceneTakeFinalized(
                filePath = file.absolutePath,
                contentUriString = (contentUri ?: Uri.fromFile(file)).toString(),
                durationMs = durationMs
            )
        }
    }

    private fun onSceneTakeFinalized(filePath: String, contentUriString: String, durationMs: Long) {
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
            taskCenterManager.startTask(taskId, "دمج مشاهد المُلَقّن (${takes.size})", "جاري المعالجة عبر Media3 Transformer", TaskCategory.CAPTURE_STUDIO)
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val res = reactionMultiTakeEngine.mergeSceneTakesWithMedia3(takes, saveFolder)
            res.onSuccess { out ->
                val uri = out.outputUris.firstOrNull().orEmpty()
                val msg = out.note ?: "تم دمج المشاهد بنجاح"
                taskCenterManager.finishTask(taskId, "PROMPTER_MERGE", "دمج متعدد اللقطات", msg, true)
                _uiState.update { it.copy(isMergingTakes = false, lastSavedVideoUri = uri, statusMessage = msg) }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "فشل دمج المشاهد"
                taskCenterManager.finishTask(taskId, "PROMPTER_MERGE", "دمج متعدد اللقطات", msg, false)
                _uiState.update { it.copy(isMergingTakes = false, statusMessage = msg) }
            }
        }
    }

    fun toggleArabicDictation() {
        if (_uiState.value.isDictatingArabic) {
            captureGateway.stopArabicDictation()
            _uiState.update { it.copy(isDictatingArabic = false) }
            return
        }
        val started = captureGateway.startArabicDictation(
            onReady = { _uiState.update { it.copy(isDictatingArabic = true, statusMessage = "تحدث بالعربية الآن للإملاء...") } },
            onEnd = { _uiState.update { it.copy(isDictatingArabic = false) } },
            onError = { err -> _uiState.update { it.copy(isDictatingArabic = false, statusMessage = "تعذر إكمال الإملاء الصوتي (رمز $err)") } },
            onResult = { spoken ->
                _uiState.update { it.copy(isDictatingArabic = false) }
                if (spoken.isNotBlank()) {
                    val scene = _uiState.value.scenes.firstOrNull { it.id == _uiState.value.selectedSceneId }
                    if (scene != null) {
                        val combined = if (scene.bodyText.isBlank()) spoken else "${scene.bodyText}\n$spoken"
                        saveScene(scene.id, scene.heading, combined, scene.estimatedSeconds)
                    } else createNewScript("نص مُملَى صوتياً", spoken)
                }
            }
        )
        if (!started) _uiState.update { it.copy(statusMessage = "خدمة التعرف الصوتي غير متوفرة على هذا الجهاز") }
    }

    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    override fun onCleared() {
        captureGateway.release()
        super.onCleared()
    }

    class Factory(
        private val studioRepository: StudioRepository,
        private val captureGateway: CaptureAndTeleprompterGateway,
        private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TeleprompterViewModel(studioRepository, captureGateway, reactionMultiTakeEngine, taskCenterManager) as T
        }
    }
}
