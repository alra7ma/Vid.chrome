package com.example.ui.screens.stage9

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.prefs.UserSettings
import com.example.data.repository.StudioRepository
import com.example.data.stage8.LosslessOperationOutput
import com.example.data.stage9.MediaHealthReport
import com.example.data.stage9.OcrFrameResult
import com.example.data.stage9.PlatformComplianceResult
import com.example.data.stage9.TargetSocialPlatform
import com.example.data.stage9.VideoDoctorAndComplianceEngine
import com.example.data.stage9.VisualDiffAndOcrEngine
import com.example.data.stage9.VisualDiffMetrics
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VideoDoctorUiState(
    val selectedTab: Int = 0,
    val primaryVideoUri: String = "",
    val primaryVideoTitle: String = "",
    val compareVideoUri: String = "",
    val compareVideoTitle: String = "",
    val healthReport: MediaHealthReport? = null,
    val selectedPlatform: TargetSocialPlatform = TargetSocialPlatform.YOUTUBE_SHORTS,
    val complianceResult: PlatformComplianceResult? = null,
    val safeZoneEnabled: Boolean = true,
    val previewFrame: Bitmap? = null,
    val scrubPositionMs: Long = 0L,
    val compareFrameA: Bitmap? = null,
    val compareFrameB: Bitmap? = null,
    val visualDiff: VisualDiffMetrics? = null,
    val audioSyncOffsetMs: Int = 0,
    val publishKitTitle: String = "مقطع_احترافي",
    val publishKitChapters: String = "00:00 المقدمة\n00:15 الشرح الرئيسي\n00:45 الخلاصة",
    val publishKitSrt: String = "1\n00:00:00,000 --> 00:00:03,500\nأهلاً بكم في فيديوهاتك\n",
    val ocrResult: OcrFrameResult? = null,
    val timedFrameIntervalSec: Float = 2.0f,
    val contactSheetPreview: Bitmap? = null,
    val spriteSheetPreview: Bitmap? = null,
    val flipbookFrameIndex: Int = 0,
    val isBusy: Boolean = false,
    val progressPct: Int = 0,
    val busyLabel: String = "",
    val lastOutput: LosslessOperationOutput? = null,
    val statusMessage: String? = null
)

class VideoDoctorViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val doctorEngine: VideoDoctorAndComplianceEngine,
    private val diffOcrEngine: VisualDiffAndOcrEngine,
    private val taskCenterManager: TaskCenterManager,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(restoreState(savedStateHandle))
    val uiState: StateFlow<VideoDoctorUiState> = _uiState.asStateFlow()

    init {
        val restoredPrimary = _uiState.value.primaryVideoUri
        if (restoredPrimary.isNotBlank()) {
            setPrimaryVideo(restoredPrimary, _uiState.value.primaryVideoTitle)
        }
    }

    fun selectTab(index: Int) {
        val safe = index.coerceIn(0, 2)
        _uiState.update { it.copy(selectedTab = safe) }
        savedStateHandle[KEY_TAB] = safe
    }

    fun setPrimaryVideo(uriString: String, titleHint: String = "") {
        if (uriString.isBlank()) return
        val resolvedTitle = titleHint.ifBlank { "فيديو محدد" }
        savedStateHandle[KEY_PRIMARY_URI] = uriString
        savedStateHandle[KEY_PRIMARY_TITLE] = resolvedTitle
        _uiState.update {
            it.copy(
                primaryVideoUri = uriString,
                primaryVideoTitle = resolvedTitle,
                publishKitTitle = titleHint.ifBlank { "فيديو_فيديوهاتك" }.substringBeforeLast('.'),
                isBusy = true,
                busyLabel = "جاري فحص المواصفات وسلامة التغليف وSHA-256..."
            )
        }
        viewModelScope.launch {
            val reportRes = doctorEngine.inspectMediaHealth(uriString, titleHint)
            val frame = diffOcrEngine.extractFrameBitmap(uriString, 500L, 640)
            reportRes.onSuccess { report ->
                val comp = VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(report, _uiState.value.selectedPlatform)
                _uiState.update {
                    it.copy(
                        healthReport = report,
                        complianceResult = comp,
                        previewFrame = frame,
                        compareFrameA = frame,
                        scrubPositionMs = 500L,
                        isBusy = false,
                        busyLabel = ""
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyLabel = "",
                        statusMessage = err.localizedMessage ?: "تعذر تحليل الفيديو"
                    )
                }
            }
        }
    }

    fun setCompareVideo(uriString: String, titleHint: String = "") {
        if (uriString.isBlank()) return
        _uiState.update { it.copy(compareVideoUri = uriString, compareVideoTitle = titleHint.ifBlank { "الفيديو المقارن B" }) }
        refreshSyncCompareFrames(_uiState.value.scrubPositionMs)
    }

    fun selectPlatform(platform: TargetSocialPlatform) {
        val report = _uiState.value.healthReport
        val comp = report?.let { VideoDoctorAndComplianceEngine.evaluatePlatformCompliance(it, platform) }
        savedStateHandle[KEY_PLATFORM] = platform.name
        _uiState.update { it.copy(selectedPlatform = platform, complianceResult = comp) }
    }

    fun toggleSafeZone(enabled: Boolean) {
        _uiState.update { it.copy(safeZoneEnabled = enabled) }
    }

    fun updateAudioSyncOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-2000, 2000)
        savedStateHandle[KEY_SYNC_MS] = clamped
        _uiState.update { it.copy(audioSyncOffsetMs = clamped) }
    }

    fun updatePublishKitFields(title: String, chapters: String, srt: String) {
        _uiState.update {
            it.copy(publishKitTitle = title, publishKitChapters = chapters, publishKitSrt = srt)
        }
    }

    fun updateTimedFrameInterval(sec: Float) {
        _uiState.update { it.copy(timedFrameIntervalSec = sec.coerceIn(0.5f, 30f)) }
    }

    fun updateFlipbookIndex(index: Int) {
        _uiState.update { it.copy(flipbookFrameIndex = index.coerceIn(0, 19)) }
    }

    fun refreshSyncCompareFrames(positionMs: Long) {
        val primary = _uiState.value.primaryVideoUri
        if (primary.isBlank()) return
        val secondary = _uiState.value.compareVideoUri
        _uiState.update { it.copy(scrubPositionMs = positionMs) }
        viewModelScope.launch {
            val bmpA = diffOcrEngine.extractFrameBitmap(primary, positionMs, 540)
            val bmpB = if (secondary.isNotBlank()) diffOcrEngine.extractFrameBitmap(secondary, positionMs, 540) else null
            val diff = if (bmpA != null && bmpB != null) {
                diffOcrEngine.computeFrameVisualDiff(bmpA, bmpB)
            } else null
            _uiState.update {
                it.copy(
                    previewFrame = bmpA ?: it.previewFrame,
                    compareFrameA = bmpA,
                    compareFrameB = bmpB,
                    visualDiff = diff
                )
            }
        }
    }

    fun repairContainerFastStart() {
        val uri = _uiState.value.primaryVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        runAction("إصلاح التغليف وFast-Start", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            doctorEngine.repairContainerAndFastStart(uri, saveFolder)
        }
    }

    fun autoFixPlatformCompliance() {
        val uri = _uiState.value.primaryVideoUri
        val comp = _uiState.value.complianceResult ?: return
        if (uri.isBlank() || _uiState.value.isBusy) return
        runAction("تهيئة الفيديو لـ ${comp.platform.labelAr}", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            doctorEngine.autoFixForPlatform(uri, comp, saveFolder) { p ->
                _uiState.update { it.copy(progressPct = p) }
            }
        }
    }

    fun stripMetadataPrivacy() {
        val uri = _uiState.value.primaryVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        runAction("مسح GPS وبيانات الخصوصية", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            doctorEngine.stripMetadataLossless(uri, saveFolder)
        }
    }

    fun exportLiveAudioSync() {
        val uri = _uiState.value.primaryVideoUri
        val offset = _uiState.value.audioSyncOffsetMs
        if (uri.isBlank() || _uiState.value.isBusy) return
        runAction("تعديل تزامن الصوت (${offset}ms) بدون إعادة ترميز", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            doctorEngine.fineTuneAudioSyncLossless(uri, offset, saveFolder)
        }
    }

    fun exportBeforeAfterSplitVideo() {
        val a = _uiState.value.primaryVideoUri
        val b = _uiState.value.compareVideoUri
        if (a.isBlank() || b.isBlank() || _uiState.value.isBusy) {
            _uiState.update { it.copy(statusMessage = "اختر الفيديو الأساسي والفيديو المقارن B أولاً") }
            return
        }
        runAction("تصدير فيديو مقارنة متحرك قبل/بعد", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            diffOcrEngine.exportBeforeAfterSplitVideo(a, b, "قبل", "بعد", 6_000L, 20, saveFolder) { p ->
                _uiState.update { it.copy(progressPct = p) }
            }
        }
    }

    fun exportSocialPublishKit() {
        val state = _uiState.value
        if (state.primaryVideoUri.isBlank() || state.isBusy) return
        runAction("إنشاء حزمة النشر الكاملة", TaskCategory.VIDEO_DOCTOR) { saveFolder ->
            val cover = state.previewFrame ?: diffOcrEngine.extractFrameBitmap(state.primaryVideoUri, 500L, 1280)
            doctorEngine.generateSocialPublishKit(
                kitTitle = state.publishKitTitle,
                videoUriString = state.primaryVideoUri,
                coverBitmap = cover,
                chaptersText = state.publishKitChapters,
                srtText = state.publishKitSrt,
                saveFolderUri = saveFolder
            )
        }
    }

    fun runFrameOcr() {
        val uri = _uiState.value.primaryVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري مسح النص بالذكاء البصري ML Kit OCR...") }
            val bmp = diffOcrEngine.extractFrameBitmap(uri, _uiState.value.scrubPositionMs, 1080)
            if (bmp == null) {
                _uiState.update { it.copy(isBusy = false, statusMessage = "تعذر التقاط إطار للمسح") }
                return@launch
            }
            val ocrRes = diffOcrEngine.recognizeTextInFrame(bmp, _uiState.value.scrubPositionMs)
            ocrRes.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        ocrResult = res,
                        statusMessage = if (res.fullText.isBlank()) "لم يتم العثور على نصوص واضحة في هذه اللقطة" else "تم استخراج ${res.blocksCount} كتلة نصية"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage ?: "فشل فحص OCR") }
            }
        }
    }

    fun exportTimedFrames() {
        val state = _uiState.value
        if (state.primaryVideoUri.isBlank() || state.isBusy) return
        runAction("استخراج لقطات زمنية كل ${state.timedFrameIntervalSec}ث", TaskCategory.THUMBNAIL_OCR) { saveFolder ->
            diffOcrEngine.exportTimedFrameSequence(state.primaryVideoUri, state.timedFrameIntervalSec, 20, saveFolder) { p ->
                _uiState.update { it.copy(progressPct = p) }
            }
        }
    }

    fun generateContactSheet() {
        val report = _uiState.value.healthReport ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري توليد لوحة Contact Sheet...") }
            val saveFolder = getSaveFolder()
            diffOcrEngine.exportContactSheet(report, 4, 3, saveFolder)
                .onSuccess { (bmp, out) ->
                    _uiState.update {
                        it.copy(isBusy = false, contactSheetPreview = bmp, lastOutput = out, statusMessage = out.note)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage) }
                }
        }
    }

    fun generateSpriteSheet() {
        val report = _uiState.value.healthReport ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري توليد Sprite Sheet + WebVTT...") }
            val saveFolder = getSaveFolder()
            diffOcrEngine.exportSpriteSheetAndVtt(report.uriString, report.durationMs, 5, 4, saveFolder)
                .onSuccess { (bmp, out) ->
                    _uiState.update {
                        it.copy(isBusy = false, spriteSheetPreview = bmp, lastOutput = out, statusMessage = out.note)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage) }
                }
        }
    }

    fun exportPdfReport() {
        val report = _uiState.value.healthReport ?: return
        if (_uiState.value.isBusy) return
        val ocr = _uiState.value.ocrResult?.fullText.orEmpty()
        runAction("تصدير تقرير PDF احترافي", TaskCategory.THUMBNAIL_OCR) { saveFolder ->
            diffOcrEngine.exportPdfSummaryReport(report, ocr, saveFolder)
        }
    }

    fun exportHtml5Album() {
        val report = _uiState.value.healthReport ?: return
        if (_uiState.value.isBusy) return
        val ocr = _uiState.value.ocrResult?.fullText.orEmpty()
        runAction("تصدير ألبوم HTML5 مستقل", TaskCategory.THUMBNAIL_OCR) { saveFolder ->
            diffOcrEngine.exportSelfContainedHtmlAlbum(report, ocr, 9, saveFolder)
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private suspend fun getSaveFolder(): String =
        runCatching { studioRepository.settings.first().saveFolderUri }.getOrDefault("")

    private fun runAction(
        label: String,
        category: TaskCategory,
        block: suspend (saveFolderUri: String) -> Result<LosslessOperationOutput>
    ) {
        viewModelScope.launch {
            val taskId = "s9_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isBusy = true, progressPct = 0, busyLabel = label) }
            taskCenterManager.startTask(taskId, label, "جاري التنفيذ...", category, indeterminate = false)
            val saveFolder = getSaveFolder()
            val res = block(saveFolder)
            res.onSuccess { out ->
                taskCenterManager.finishTask(taskId, category.name, label, out.note ?: "تم بنجاح", true)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        progressPct = 100,
                        busyLabel = "",
                        lastOutput = out,
                        statusMessage = out.note ?: "تمت العملية بنجاح"
                    )
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "حدث خطأ أثناء التنفيذ"
                taskCenterManager.finishTask(taskId, category.name, label, msg, false)
                _uiState.update { it.copy(isBusy = false, progressPct = 0, busyLabel = "", statusMessage = msg) }
            }
        }
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val doctorEngine: VideoDoctorAndComplianceEngine,
        private val diffOcrEngine: VisualDiffAndOcrEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VideoDoctorViewModel(
                context.applicationContext,
                studioRepository,
                doctorEngine,
                diffOcrEngine,
                taskCenterManager,
                SavedStateHandle()
            ) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return VideoDoctorViewModel(
                context.applicationContext,
                studioRepository,
                doctorEngine,
                diffOcrEngine,
                taskCenterManager,
                extras.createSavedStateHandle()
            ) as T
        }
    }

    companion object {
        private const val KEY_TAB = "doc_tab"
        private const val KEY_PRIMARY_URI = "doc_primary_uri"
        private const val KEY_PRIMARY_TITLE = "doc_primary_title"
        private const val KEY_PLATFORM = "doc_platform"
        private const val KEY_SYNC_MS = "doc_sync_ms"

        private fun restoreState(handle: SavedStateHandle): VideoDoctorUiState {
            val platform = handle.get<String>(KEY_PLATFORM)?.let { name ->
                TargetSocialPlatform.entries.firstOrNull { it.name == name }
            } ?: TargetSocialPlatform.YOUTUBE_SHORTS
            return VideoDoctorUiState(
                selectedTab = (handle[KEY_TAB] ?: 0).coerceIn(0, 2),
                primaryVideoUri = handle[KEY_PRIMARY_URI] ?: "",
                primaryVideoTitle = handle[KEY_PRIMARY_TITLE] ?: "",
                selectedPlatform = platform,
                audioSyncOffsetMs = (handle[KEY_SYNC_MS] ?: 0).coerceIn(-2000, 2000)
            )
        }
    }
}
