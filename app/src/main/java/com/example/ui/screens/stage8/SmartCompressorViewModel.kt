package com.example.ui.screens.stage8

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.work.WorkInfo
import com.example.core.util.StorageCheckResult
import com.example.data.editor.EditorAspectRatio
import com.example.data.repository.StudioRepository
import com.example.data.stage8.CompressionEstimator
import com.example.data.stage8.CompressionPlanEstimate
import com.example.data.stage8.CompressionResolutionPreset
import com.example.data.stage8.LosslessContainerFormat
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage8.LosslessVideoToolsEngine
import com.example.data.stage8.PlatformCompressionPreset
import com.example.data.stage8.SmartCompressorEngine
import com.example.data.stage8.VideoCompressionCodec
import com.example.data.stage8.VideoProbeSummary
import com.example.data.stage8.VideoSplitMode
import com.example.data.stage11.ExportGuardLevel
import com.example.data.stage11.ThermalAndBatteryGuard
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import com.example.worker.Stage8BatchScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SmartCompressorTab(val titleAr: String) {
    SMART_COMPRESS("الضاغط الذكي"),
    BATCH_AND_SPLIT("متعدد المقاسات والمقسم"),
    LOSSLESS_AND_QUEUE("Lossless وWorkManager")
}

data class SmartCompressorUiState(
    val activeTab: SmartCompressorTab = SmartCompressorTab.SMART_COMPRESS,
    val selectedVideoUris: List<String> = emptyList(),
    val primaryProbe: VideoProbeSummary? = null,
    // Smart Compressor
    val codec: VideoCompressionCodec = VideoCompressionCodec.H264_AVC,
    val resolutionPreset: CompressionResolutionPreset = CompressionResolutionPreset.P720,
    val platformPreset: PlatformCompressionPreset = PlatformCompressionPreset.CUSTOM,
    val manualBitrateKbps: Int = 2500,
    val targetFps: Int = 30,
    val useTargetFileSizeMode: Boolean = false,
    val targetFileSizeMb: Float = 25f,
    val liveEstimate: CompressionPlanEstimate? = null,
    // Multi-Aspect Batch
    val selectedAspects: Set<EditorAspectRatio> = setOf(
        EditorAspectRatio.RATIO_16_9,
        EditorAspectRatio.RATIO_9_16,
        EditorAspectRatio.RATIO_1_1
    ),
    // Intro / Outro Stamping
    val introUri: String = "",
    val outroUri: String = "",
    // Multi-Mode Splitter
    val splitMode: VideoSplitMode = VideoSplitMode.STATUS_30S,
    val customSplitSec: Int = 30,
    val equalPartsCount: Int = 3,
    val maxPartMb: Int = 16,
    val chaptersText: String = "00:00 المقدمة\n00:30 الفكرة الرئيسية\n01:00 الخلاصة",
    // Lossless Tools
    val containerFormat: LosslessContainerFormat = LosslessContainerFormat.MP4,
    val rotationDegrees: Int = 90,
    val replacementAudioUri: String = "",
    // Progress & Feedback
    val isBusy: Boolean = false,
    val progressPercent: Int = 0,
    val lastResultNote: String? = null,
    val lastOutputUris: List<String> = emptyList(),
    val statusMessage: String? = null
)

class SmartCompressorViewModel(
    private val studioRepository: StudioRepository,
    private val compressorEngine: SmartCompressorEngine,
    private val losslessTools: LosslessVideoToolsEngine,
    private val batchScheduler: Stage8BatchScheduler,
    private val taskCenterManager: TaskCenterManager,
    private val thermalGuard: ThermalAndBatteryGuard? = null,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(restoreState(savedStateHandle))
    val uiState: StateFlow<SmartCompressorUiState> = _uiState.asStateFlow()

    val batchWorkInfos: StateFlow<List<WorkInfo>> = batchScheduler.observeBatchJobs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        val restoredFirst = _uiState.value.selectedVideoUris.firstOrNull()
        if (!restoredFirst.isNullOrBlank()) {
            probePrimary(restoredFirst)
        }
    }

    fun selectTab(tab: SmartCompressorTab) {
        _uiState.update { it.copy(activeTab = tab) }
        savedStateHandle[KEY_TAB] = tab.name
    }

    fun setInitialVideoIfEmpty(uri: String) {
        if (uri.isNotBlank() && _uiState.value.selectedVideoUris.isEmpty()) {
            setSelectedVideos(listOf(Uri.parse(uri)))
        }
    }

    fun setSelectedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val strList = uris.map { it.toString() }.distinct()
        _uiState.update { it.copy(selectedVideoUris = strList) }
        savedStateHandle[KEY_URIS] = ArrayList(strList)
        probePrimary(strList.first())
    }

    private fun probePrimary(uriString: String) {
        viewModelScope.launch {
            val probe = withContext(Dispatchers.IO) { compressorEngine.probeVideoSummary(uriString) }
            _uiState.update { st ->
                val updated = st.copy(primaryProbe = probe)
                updated.copy(liveEstimate = recomputeEstimate(updated))
            }
        }
    }

    fun applyPlatformPreset(preset: PlatformCompressionPreset) {
        _uiState.update { st ->
            val useTarget = preset.targetMbHint != null
            val updated = st.copy(
                platformPreset = preset,
                resolutionPreset = preset.resolution,
                codec = preset.codec,
                manualBitrateKbps = preset.targetBitrateKbps,
                targetFps = preset.targetFps,
                useTargetFileSizeMode = useTarget,
                targetFileSizeMb = preset.targetMbHint?.toFloat() ?: st.targetFileSizeMb
            )
            updated.copy(liveEstimate = recomputeEstimate(updated))
        }
    }

    fun setCodec(codec: VideoCompressionCodec) = updateCompressorConfig {
        copy(codec = codec, platformPreset = PlatformCompressionPreset.CUSTOM)
    }

    fun setResolutionPreset(res: CompressionResolutionPreset) = updateCompressorConfig {
        copy(resolutionPreset = res, platformPreset = PlatformCompressionPreset.CUSTOM)
    }

    fun setManualBitrateKbps(kbps: Int) = updateCompressorConfig {
        copy(manualBitrateKbps = kbps.coerceIn(250, 20_000), platformPreset = PlatformCompressionPreset.CUSTOM)
    }

    fun setTargetFps(fps: Int) = updateCompressorConfig {
        copy(targetFps = fps.coerceIn(15, 60))
    }

    fun setUseTargetFileSizeMode(enabled: Boolean) = updateCompressorConfig {
        copy(useTargetFileSizeMode = enabled)
    }

    fun setTargetFileSizeMb(mb: Float) = updateCompressorConfig {
        copy(targetFileSizeMb = mb.coerceIn(2f, 2000f), useTargetFileSizeMode = true)
    }

    private fun updateCompressorConfig(transform: SmartCompressorUiState.() -> SmartCompressorUiState) {
        _uiState.update { st ->
            val next = st.transform()
            savedStateHandle[KEY_CODEC] = next.codec.name
            savedStateHandle[KEY_RES] = next.resolutionPreset.name
            savedStateHandle[KEY_TARGET_MODE] = next.useTargetFileSizeMode
            savedStateHandle[KEY_TARGET_MB] = next.targetFileSizeMb
            next.copy(liveEstimate = recomputeEstimate(next))
        }
    }

    private fun recomputeEstimate(st: SmartCompressorUiState): CompressionPlanEstimate? {
        val probe = st.primaryProbe ?: return null
        return CompressionEstimator.estimatePlan(
            durationMs = probe.durationMs,
            originalSizeBytes = probe.sizeBytes,
            codec = st.codec,
            resolutionPreset = st.resolutionPreset,
            manualVideoBitrateKbps = st.manualBitrateKbps,
            targetFileSizeMb = if (st.useTargetFileSizeMode) st.targetFileSizeMb else null
        )
    }

    fun compressPrimaryNow() {
        val st = _uiState.value
        val src = st.selectedVideoUris.firstOrNull()
        if (src == null) {
            _uiState.update { it.copy(statusMessage = "اختر فيديو واحداً على الأقل") }
            return
        }
        runDirectTask("ضغط الفيديو الذكي", st.codec.labelAr) { folder ->
            compressorEngine.compressVideo(
                sourceUriString = src,
                codec = st.codec,
                resolutionPreset = st.resolutionPreset,
                manualVideoBitrateKbps = st.manualBitrateKbps,
                targetFps = st.targetFps,
                targetFileSizeMb = if (st.useTargetFileSizeMode) st.targetFileSizeMb else null,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    fun enqueueCompressionInBackground() {
        val st = _uiState.value
        if (st.selectedVideoUris.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "اختر الفيديوهات أولاً للجدولة") }
            return
        }
        val spaceCheck = batchScheduler.checkPreflightSpace(st.selectedVideoUris)
        if (spaceCheck is StorageCheckResult.Insufficient) {
            _uiState.update { it.copy(statusMessage = spaceCheck.messageAr) }
            return
        }
        batchScheduler.enqueueBatchCompression(
            uris = st.selectedVideoUris,
            codec = st.codec,
            resolutionPreset = st.resolutionPreset,
            bitrateKbps = st.manualBitrateKbps,
            fps = st.targetFps,
            targetMb = if (st.useTargetFileSizeMode) st.targetFileSizeMb else null
        )
        _uiState.update {
            it.copy(
                activeTab = SmartCompressorTab.LOSSLESS_AND_QUEUE,
                statusMessage = "تمت جدولة ضغط ${st.selectedVideoUris.size} فيديوهات عبر WorkManager"
            )
        }
    }

    // ---------- Multi-Aspect, Intro/Outro & Splitter ----------

    fun toggleAspect(ratio: EditorAspectRatio) {
        _uiState.update { st ->
            val set = st.selectedAspects.toMutableSet()
            if (set.contains(ratio) && set.size > 1) set.remove(ratio) else set.add(ratio)
            st.copy(selectedAspects = set)
        }
    }

    fun runMultiAspectNow(background: Boolean) {
        val st = _uiState.value
        if (st.selectedVideoUris.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "اختر الفيديوهات أولاً") }
            return
        }
        if (background) {
            batchScheduler.enqueueMultiAspectBatch(st.selectedVideoUris, st.selectedAspects.toList())
            _uiState.update {
                it.copy(activeTab = SmartCompressorTab.LOSSLESS_AND_QUEUE, statusMessage = "جاري التصدير متعدد المقاسات في الخلفية")
            }
        } else {
            runDirectTask("تصدير متعدد المقاسات", "${st.selectedAspects.size} مقاسات") { folder ->
                compressorEngine.exportMultiAspectBatch(st.selectedVideoUris, st.selectedAspects.toList(), folder) { done, total, _ ->
                    updateProgress((done * 100) / total.coerceAtLeast(1))
                }
            }
        }
    }

    fun setIntroUri(uri: Uri?) {
        if (uri != null) _uiState.update { it.copy(introUri = uri.toString()) }
    }

    fun setOutroUri(uri: Uri?) {
        if (uri != null) _uiState.update { it.copy(outroUri = uri.toString()) }
    }

    fun runIntroOutroBatch(background: Boolean) {
        val st = _uiState.value
        if (st.selectedVideoUris.isEmpty() || (st.introUri.isBlank() && st.outroUri.isBlank())) {
            _uiState.update { it.copy(statusMessage = "اختر الفيديوهات الرئيسية ومقدمة أو خاتمة") }
            return
        }
        if (background) {
            batchScheduler.enqueueIntroOutroStampBatch(st.introUri.ifBlank { null }, st.outroUri.ifBlank { null }, st.selectedVideoUris)
            _uiState.update { it.copy(activeTab = SmartCompressorTab.LOSSLESS_AND_QUEUE, statusMessage = "تمت جدولة الختم الجماعي في الخلفية") }
        } else {
            runDirectTask("ختم المقدمة والخاتمة", "${st.selectedVideoUris.size} فيديو") { folder ->
                compressorEngine.batchStampIntroOutro(st.introUri.ifBlank { null }, st.outroUri.ifBlank { null }, st.selectedVideoUris, folder) { done, total ->
                    updateProgress((done * 100) / total.coerceAtLeast(1))
                }
            }
        }
    }

    fun setSplitMode(mode: VideoSplitMode) = _uiState.update { it.copy(splitMode = mode) }
    fun setCustomSplitSec(sec: Int) = _uiState.update { it.copy(customSplitSec = sec.coerceIn(5, 600)) }
    fun setEqualPartsCount(count: Int) = _uiState.update { it.copy(equalPartsCount = count.coerceIn(2, 16)) }
    fun setMaxPartMb(mb: Int) = _uiState.update { it.copy(maxPartMb = mb.coerceIn(2, 500)) }
    fun setChaptersText(text: String) = _uiState.update { it.copy(chaptersText = text) }

    fun runSplitNow(background: Boolean) {
        val st = _uiState.value
        val src = st.selectedVideoUris.firstOrNull()
        if (src == null) {
            _uiState.update { it.copy(statusMessage = "اختر فيديو للتقسيم أولاً") }
            return
        }
        if (background) {
            batchScheduler.enqueueSplitJob(src, st.splitMode, st.customSplitSec, st.equalPartsCount, st.maxPartMb, st.chaptersText)
            _uiState.update { it.copy(activeTab = SmartCompressorTab.LOSSLESS_AND_QUEUE, statusMessage = "تمت جدولة التقسيم في WorkManager") }
        } else {
            runDirectTask("تقسيم الفيديو", st.splitMode.labelAr) { folder ->
                losslessTools.splitVideoMultiMode(
                    sourceUriString = src,
                    mode = st.splitMode,
                    customSeconds = st.customSplitSec,
                    equalPartsCount = st.equalPartsCount,
                    maxPartSizeMb = st.maxPartMb,
                    chaptersText = st.chaptersText,
                    saveFolderUri = folder,
                    onProgress = ::updateProgress
                )
            }
        }
    }

    // ---------- Lossless Tools ----------

    fun setContainerFormat(fmt: LosslessContainerFormat) = _uiState.update { it.copy(containerFormat = fmt) }
    fun setRotationDegrees(deg: Int) = _uiState.update { it.copy(rotationDegrees = deg) }
    fun setReplacementAudioUri(uri: Uri?) {
        if (uri != null) _uiState.update { it.copy(replacementAudioUri = uri.toString()) }
    }

    fun runContainerRemux() {
        val st = _uiState.value
        val src = st.selectedVideoUris.firstOrNull() ?: return
        runDirectTask("تغيير الحاوية بدون ترميز", st.containerFormat.labelAr) { folder ->
            losslessTools.remuxContainerLossless(src, st.containerFormat, folder)
        }
    }

    fun runAudioReplacementLossless() {
        val st = _uiState.value
        val src = st.selectedVideoUris.firstOrNull() ?: return
        if (st.replacementAudioUri.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر ملف الصوت البديل أولاً") }
            return
        }
        runDirectTask("استبدال الصوت بدون إعادة ترميز الفيديو", "M4A / AAC") { folder ->
            losslessTools.replaceAudioLossless(src, st.replacementAudioUri, folder)
        }
    }

    fun runFixRotationLossless() {
        val st = _uiState.value
        val src = st.selectedVideoUris.firstOrNull() ?: return
        runDirectTask("تصحيح التدوير بدون إعادة ترميز", "${st.rotationDegrees}°") { folder ->
            losslessTools.fixVideoRotationLossless(src, st.rotationDegrees, folder)
        }
    }

    fun runOptimizeFastStart(background: Boolean) {
        val st = _uiState.value
        if (st.selectedVideoUris.isEmpty()) return
        if (background) {
            batchScheduler.enqueueFastStartBatch(st.selectedVideoUris)
            _uiState.update { it.copy(statusMessage = "تمت جدولة تهيئة MP4 Fast-Start للجميع") }
        } else {
            runDirectTask("تهيئة MP4 Fast-Start", "نقل ذرة moov للبداية") { folder ->
                losslessTools.optimizeMp4FastStart(st.selectedVideoUris.first(), folder)
            }
        }
    }

    fun cancelAllBackgroundJobs() {
        batchScheduler.cancelAllBatchJobs()
        _uiState.update { it.copy(statusMessage = "تم إلغاء مهام الخلفية") }
    }

    private fun updateProgress(pct: Int) {
        _uiState.update { it.copy(progressPercent = pct.coerceIn(0, 100)) }
    }

    private fun runDirectTask(
        title: String,
        detail: String,
        block: suspend (saveFolderUri: String) -> Result<LosslessOperationOutput>
    ) {
        viewModelScope.launch {
            val settings = studioRepository.settings.first()
            val guard = thermalGuard?.evaluateExportSafety(
                thermalSafeGuardEnabled = settings.thermalSafeGuardEnabled,
                chargingOnlyMode = settings.heavyExportChargingOnly,
                isHeavyTask = true
            )
            if (guard != null && !guard.allowed) {
                _uiState.update { it.copy(statusMessage = guard.messageAr) }
                return@launch
            }
            val warnNotice = if (guard?.level == ExportGuardLevel.WARNING) guard.messageAr else null
            val taskId = "comp_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isBusy = true, progressPercent = 4, statusMessage = warnNotice) }
            taskCenterManager.startTask(taskId, title, detail, TaskCategory.BATCH_COMPRESS, indeterminate = false)
            val folder = settings.saveFolderUri
            val result = block(folder)
            result.fold(
                onSuccess = { out ->
                    taskCenterManager.finishTask(taskId, "BATCH_COMPRESS", title, out.note ?: title, true)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            progressPercent = 100,
                            lastResultNote = out.note,
                            lastOutputUris = out.outputUris,
                            statusMessage = out.note ?: "تمت العملية بنجاح"
                        )
                    }
                },
                onFailure = { err ->
                    taskCenterManager.finishTask(taskId, "BATCH_COMPRESS", "فشل: $title", err.message ?: "", false)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            progressPercent = 0,
                            statusMessage = err.message ?: "تعذرت المعالجة"
                        )
                    }
                }
            )
        }
    }

    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    class Factory(
        private val studioRepository: StudioRepository,
        private val compressorEngine: SmartCompressorEngine,
        private val losslessTools: LosslessVideoToolsEngine,
        private val batchScheduler: Stage8BatchScheduler,
        private val taskCenterManager: TaskCenterManager,
        private val thermalGuard: ThermalAndBatteryGuard? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SmartCompressorViewModel(
                studioRepository = studioRepository,
                compressorEngine = compressorEngine,
                losslessTools = losslessTools,
                batchScheduler = batchScheduler,
                taskCenterManager = taskCenterManager,
                thermalGuard = thermalGuard,
                savedStateHandle = SavedStateHandle()
            ) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return SmartCompressorViewModel(
                studioRepository = studioRepository,
                compressorEngine = compressorEngine,
                losslessTools = losslessTools,
                batchScheduler = batchScheduler,
                taskCenterManager = taskCenterManager,
                thermalGuard = thermalGuard,
                savedStateHandle = extras.createSavedStateHandle()
            ) as T
        }
    }

    companion object {
        private const val KEY_TAB = "comp_tab"
        private const val KEY_URIS = "comp_uris"
        private const val KEY_CODEC = "comp_codec"
        private const val KEY_RES = "comp_res"
        private const val KEY_TARGET_MODE = "comp_target_mode"
        private const val KEY_TARGET_MB = "comp_target_mb"

        private fun restoreState(handle: SavedStateHandle): SmartCompressorUiState {
            val tab = handle.get<String>(KEY_TAB)?.let { n ->
                SmartCompressorTab.entries.firstOrNull { it.name == n }
            } ?: SmartCompressorTab.SMART_COMPRESS
            val codec = handle.get<String>(KEY_CODEC)?.let { n ->
                VideoCompressionCodec.entries.firstOrNull { it.name == n }
            } ?: VideoCompressionCodec.H264_AVC
            val res = handle.get<String>(KEY_RES)?.let { n ->
                CompressionResolutionPreset.entries.firstOrNull { it.name == n }
            } ?: CompressionResolutionPreset.P720
            val uris = handle.get<ArrayList<String>>(KEY_URIS)?.toList() ?: emptyList()
            return SmartCompressorUiState(
                activeTab = tab,
                selectedVideoUris = uris,
                codec = codec,
                resolutionPreset = res,
                useTargetFileSizeMode = handle[KEY_TARGET_MODE] ?: false,
                targetFileSizeMb = handle[KEY_TARGET_MB] ?: 25f
            )
        }
    }
}
