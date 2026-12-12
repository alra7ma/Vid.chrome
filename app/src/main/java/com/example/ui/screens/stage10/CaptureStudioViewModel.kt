package com.example.ui.screens.stage10

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.StudioRepository
import com.example.data.stage10.CameraAndSensorTelemetryEngine
import com.example.data.stage10.ClapperboardSlateState
import com.example.data.stage10.ReactionAndMultiTakeEngine
import com.example.data.stage10.ReactionLayoutMode
import com.example.data.stage10.ScreenRecordAudioSource
import com.example.data.stage10.ScreenRecordConfig
import com.example.data.stage10.ScreenRecordResolution
import com.example.data.stage10.SelfieSegMode
import com.example.data.stage10.SelfieSegmentationEngine
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import com.example.service.ScreenRecordService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CaptureStudioUiState(
    // Screen Recorder
    val screenConfig: ScreenRecordConfig = ScreenRecordConfig(),

    // Reaction Video Recorder
    val sourceReactionVideoUri: String = "",
    val recordedReactionCameraPath: String = "",
    val reactionLayout: ReactionLayoutMode = ReactionLayoutMode.PIP_TOP_END,
    val isRecordingReaction: Boolean = false,
    val isMergingReaction: Boolean = false,
    val reactionMergeProgress: Int = 0,
    val reactionOutputUri: String = "",

    // Digital Clapperboard / Slate
    val slate: ClapperboardSlateState = ClapperboardSlateState(),
    val slateClapClosed: Boolean = false,
    val slateFlashActive: Boolean = false,
    val slateClockText: String = "00:00:00:00",

    // Offline ML Kit Selfie Segmentation
    val segTargetUri: String = "",
    val segIsVideo: Boolean = false,
    val segCustomBgUri: String = "",
    val segMode: SelfieSegMode = SelfieSegMode.BLUR_BACKGROUND,
    val segBlurRadius: Int = 14,
    val isSegmenting: Boolean = false,
    val segProgress: Int = 0,
    val segPreviewBitmap: Bitmap? = null,
    val segOutputUri: String = "",

    val statusMessage: String? = null
)

class CaptureStudioViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val selfieSegmentationEngine: SelfieSegmentationEngine,
    private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CaptureStudioUiState())
    val uiState: StateFlow<CaptureStudioUiState> = _uiState.asStateFlow()

    val screenSessionState = ScreenRecordService.sessionState

    init {
        // Live cinema slate timecode generator
        viewModelScope.launch {
            var frameCounter = 0
            while (isActive) {
                val nowMs = System.currentTimeMillis()
                val totalSec = (nowMs / 1000L) % 86400L
                val hh = totalSec / 3600L
                val mm = (totalSec % 3600L) / 60L
                val ss = totalSec % 60L
                val ff = frameCounter % 30
                frameCounter++
                _uiState.update {
                    it.copy(
                        slateClockText = String.format(java.util.Locale.US, "%02d:%02d:%02d:%02d", hh, mm, ss, ff)
                    )
                }
                delay(34L)
            }
        }
    }

    // ---- Screen Recorder Controls ----
    fun updateScreenResolution(res: ScreenRecordResolution) {
        _uiState.update { it.copy(screenConfig = it.screenConfig.copy(resolution = res)) }
    }

    fun updateScreenFps(fps: Int) {
        _uiState.update { it.copy(screenConfig = it.screenConfig.copy(fps = fps)) }
    }

    fun updateScreenAudioSource(src: ScreenRecordAudioSource) {
        _uiState.update { it.copy(screenConfig = it.screenConfig.copy(audioSource = src)) }
    }

    fun toggleFloatingHud(show: Boolean) {
        _uiState.update { it.copy(screenConfig = it.screenConfig.copy(showFloatingHud = show)) }
    }

    fun startScreenRecordingFromProjection(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            _uiState.update { it.copy(statusMessage = "تم إلغاء إذن تصوير الشاشة") }
            return
        }
        val cfg = _uiState.value.screenConfig
        val svcIntent = Intent(context, ScreenRecordService::class.java).apply {
            action = ScreenRecordService.ACTION_START
            putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenRecordService.EXTRA_RES_ORDINAL, cfg.resolution.ordinal)
            putExtra(ScreenRecordService.EXTRA_FPS, cfg.fps)
            putExtra(ScreenRecordService.EXTRA_AUDIO_ORDINAL, cfg.audioSource.ordinal)
            putExtra(ScreenRecordService.EXTRA_SHOW_HUD, cfg.showFloatingHud)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svcIntent)
        } else {
            context.startService(svcIntent)
        }
    }

    fun pauseScreenRecording() = ScreenRecordService.sendCommand(context, ScreenRecordService.ACTION_PAUSE)
    fun resumeScreenRecording() = ScreenRecordService.sendCommand(context, ScreenRecordService.ACTION_RESUME)
    fun stopScreenRecording() = ScreenRecordService.sendCommand(context, ScreenRecordService.ACTION_STOP)

    // ---- Digital Clapperboard Controls ----
    fun updateSlate(
        production: String? = null,
        scene: String? = null,
        take: Int? = null,
        roll: String? = null,
        director: String? = null
    ) {
        _uiState.update { s ->
            s.copy(
                slate = s.slate.copy(
                    productionTitle = production ?: s.slate.productionTitle,
                    sceneNumber = scene ?: s.slate.sceneNumber,
                    takeNumber = (take ?: s.slate.takeNumber).coerceAtLeast(1),
                    rollName = roll ?: s.slate.rollName,
                    directorName = director ?: s.slate.directorName
                )
            )
        }
    }

    fun triggerClapWith1KhzBeep() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    slateClapClosed = true,
                    slateFlashActive = true,
                    slate = it.slate.copy(lastClapTimestampMs = System.currentTimeMillis())
                )
            }
            CameraAndSensorTelemetryEngine.playClapperboard1KhzBeep()
            delay(180)
            _uiState.update { it.copy(slateFlashActive = false) }
            delay(450)
            _uiState.update {
                it.copy(
                    slateClapClosed = false,
                    slate = it.slate.copy(takeNumber = it.slate.takeNumber + 1)
                )
            }
        }
    }

    // ---- Reaction Video Controls ----
    fun setReactionSourceVideo(uriString: String) {
        _uiState.update { it.copy(sourceReactionVideoUri = uriString, reactionOutputUri = "") }
    }

    fun setReactionLayout(mode: ReactionLayoutMode) {
        _uiState.update { it.copy(reactionLayout = mode) }
    }

    fun setReactionRecordingActive(active: Boolean) {
        _uiState.update { it.copy(isRecordingReaction = active) }
    }

    fun onReactionCameraRecorded(path: String) {
        _uiState.update {
            it.copy(
                recordedReactionCameraPath = path,
                isRecordingReaction = false,
                statusMessage = "تم تسجيل لقطة الكاميرا، اضغط 'دمج ردة الفعل' الآن"
            )
        }
    }

    fun mergeReactionVideoNow() {
        val src = _uiState.value.sourceReactionVideoUri
        val cam = _uiState.value.recordedReactionCameraPath
        if (src.isBlank() || cam.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر الفيديو الأصلي وسجّل ردة فعلك أولاً") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isMergingReaction = true, reactionMergeProgress = 0) }
            val taskId = "reaction_merge_${System.currentTimeMillis()}"
            taskCenterManager.startTask(
                id = taskId,
                title = "دمج فيديو ردة الفعل",
                detail = "مزج الفيديوين والصوتين",
                category = TaskCategory.CAPTURE_STUDIO,
                indeterminate = false
            )
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val res = reactionMultiTakeEngine.mergeReactionVideo(
                sourceVideoUri = src,
                reactionCameraPath = cam,
                layoutMode = _uiState.value.reactionLayout,
                saveFolderUri = saveFolder,
                onProgress = { pct ->
                    taskCenterManager.updateTask(taskId, pct / 100f)
                    _uiState.update { it.copy(reactionMergeProgress = pct) }
                }
            )
            res.onSuccess { out ->
                val uri = out.outputUris.firstOrNull().orEmpty()
                val msg = out.note ?: "تم دمج فيديو ردة الفعل بنجاح"
                taskCenterManager.finishTask(taskId, "REACTION_MERGE", "دمج فيديو ردة الفعل", msg, true)
                _uiState.update {
                    it.copy(
                        isMergingReaction = false,
                        reactionOutputUri = uri,
                        statusMessage = msg
                    )
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "تعذر دمج الفيديو"
                taskCenterManager.finishTask(taskId, "REACTION_MERGE", "دمج فيديو ردة الفعل", msg, false)
                _uiState.update {
                    it.copy(isMergingReaction = false, statusMessage = msg)
                }
            }
        }
    }

    // ---- Offline Selfie Segmentation Controls ----
    fun setSegmentationTarget(uriString: String, isVideo: Boolean) {
        _uiState.update { it.copy(segTargetUri = uriString, segIsVideo = isVideo, segOutputUri = "", segPreviewBitmap = null) }
    }

    fun setSegmentationCustomBg(uriString: String) {
        _uiState.update { it.copy(segCustomBgUri = uriString, segMode = SelfieSegMode.CUSTOM_BACKGROUND) }
    }

    fun setSegmentationMode(mode: SelfieSegMode) {
        _uiState.update { it.copy(segMode = mode) }
    }

    fun setSegmentationBlurRadius(radius: Int) {
        _uiState.update { it.copy(segBlurRadius = radius.coerceIn(4, 24)) }
    }

    fun runOfflineSelfieSegmentation() {
        val target = _uiState.value.segTargetUri
        if (target.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر صورة أو فيديو للعزل بدون إنترنت أولاً") }
            return
        }
        val mode = _uiState.value.segMode
        val customBg = _uiState.value.segCustomBgUri
        if (mode == SelfieSegMode.CUSTOM_BACKGROUND && customBg.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر صورة الخلفية البديلة أولاً") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSegmenting = true, segProgress = 0) }
            val taskId = "mlkit_seg_${System.currentTimeMillis()}"
            taskCenterManager.startTask(
                id = taskId,
                title = "عزل الخلفية محلياً عبر ML Kit",
                detail = mode.label,
                category = TaskCategory.CAPTURE_STUDIO,
                indeterminate = !_uiState.value.segIsVideo
            )
            if (_uiState.value.segIsVideo) {
                val saveFolder = studioRepository.settings.first().saveFolderUri
                val res = selfieSegmentationEngine.segmentVideoToMp4(
                    videoUriString = target,
                    mode = mode,
                    customBackgroundUri = customBg,
                    blurRadius = _uiState.value.segBlurRadius,
                    saveFolderUri = saveFolder,
                    onProgress = { pct ->
                        taskCenterManager.updateTask(taskId, pct / 100f)
                        _uiState.update { it.copy(segProgress = pct) }
                    }
                )
                res.onSuccess { out ->
                    val msg = out.note ?: "تم عزل خلفية الفيديو"
                    taskCenterManager.finishTask(taskId, "MLKIT_SELFIE_SEG", "عزل الخلفية (فيديو)", msg, true)
                    _uiState.update {
                        it.copy(
                            isSegmenting = false,
                            segOutputUri = out.outputUris.firstOrNull().orEmpty(),
                            statusMessage = msg
                        )
                    }
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "فشل عزل الفيديو"
                    taskCenterManager.finishTask(taskId, "MLKIT_SELFIE_SEG", "عزل الخلفية (فيديو)", msg, false)
                    _uiState.update { it.copy(isSegmenting = false, statusMessage = msg) }
                }
            } else {
                val res = selfieSegmentationEngine.segmentPhoto(
                    sourceUriString = target,
                    mode = mode,
                    customBackgroundUri = customBg,
                    blurRadius = _uiState.value.segBlurRadius
                )
                res.onSuccess { (bmp, outUri) ->
                    taskCenterManager.finishTask(taskId, "MLKIT_SELFIE_SEG", "عزل الخلفية (صورة)", "صورة PNG محلية", true)
                    _uiState.update {
                        it.copy(
                            isSegmenting = false,
                            segPreviewBitmap = bmp,
                            segOutputUri = outUri,
                            statusMessage = "تم عزل الخلفية وحفظ الملف بنجاح"
                        )
                    }
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "تعذر تحليل الصورة"
                    taskCenterManager.finishTask(taskId, "MLKIT_SELFIE_SEG", "عزل الخلفية (صورة)", msg, false)
                    _uiState.update { it.copy(isSegmenting = false, statusMessage = msg) }
                }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val selfieSegmentationEngine: SelfieSegmentationEngine,
        private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CaptureStudioViewModel(
                context.applicationContext,
                studioRepository,
                selfieSegmentationEngine,
                reactionMultiTakeEngine,
                taskCenterManager
            ) as T
        }
    }
}
