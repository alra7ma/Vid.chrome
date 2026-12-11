package com.example.ui.screens.stage8

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.audio.AudioCodecAndTagEngine
import com.example.data.editor.EditorAspectRatio
import com.example.data.repository.StudioRepository
import com.example.data.stage8.AutoFolderHighlightPlanner
import com.example.data.stage8.BeatSyncAnalysis
import com.example.data.stage8.BeatSyncDetector
import com.example.data.stage8.CanvasVideoCreationEngine
import com.example.data.stage8.CollageGridLayout
import com.example.data.stage8.FastPromoSpec
import com.example.data.stage8.HighlightSegmentPlan
import com.example.data.stage8.OverlayBgTheme
import com.example.data.stage8.OverlayGeneratorMode
import com.example.data.stage8.ReelsTemplateStyle
import com.example.data.stage8.SlideshowSlideItem
import com.example.data.stage8.SlideshowTransitionType
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import com.example.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class AutoCreationTab(val titleAr: String) {
    SLIDESHOW_COLLAGE_HIGHLIGHT("شرائح وكولاج وملخص"),
    TIMELAPSE_STOPMOTION("فاصل زمني وStop-Motion"),
    TEXT_PROMO_TIMERS("نص لريلز وبرومو ومؤقت")
}

data class AutoCreationUiState(
    val activeTab: AutoCreationTab = AutoCreationTab.SLIDESHOW_COLLAGE_HIGHLIGHT,
    // 1. Slideshow + Beat Sync
    val slides: List<SlideshowSlideItem> = emptyList(),
    val globalSlideDurationMs: Long = 2500L,
    val transition: SlideshowTransitionType = SlideshowTransitionType.KEN_BURNS,
    val reelsTemplate: ReelsTemplateStyle = ReelsTemplateStyle.DYNAMIC_TRAVEL,
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
    val musicUriString: String = "",
    val musicLabel: String = "",
    val beatAnalysis: BeatSyncAnalysis? = null,
    // 2. Photo Collage Grid
    val collageLayout: CollageGridLayout = CollageGridLayout.GRID_2X2,
    val collageTitle: String = "",
    // 3. Auto Folder Highlight Reel
    val highlightVideos: List<VideoItem> = emptyList(),
    val highlightFolderLabel: String = "",
    val highlightTargetSec: Int = 30,
    val highlightPlan: List<HighlightSegmentPlan> = emptyList(),
    // 4. Time-Lapse & Stop-Motion
    val isTimeLapseMode: Boolean = false,
    val timeLapseIntervalSec: Int = 3,
    val isTimeLapseRunning: Boolean = false,
    val timeLapseCountdownSec: Int = 0,
    val onionSkinEnabled: Boolean = true,
    val onionSkinAlpha: Float = 0.35f,
    val capturedFrames: List<String> = emptyList(),
    val stopMotionFps: Int = 12,
    // 5. Text-to-Video, Fast Promo, Progress & Timers
    val textScript: String = "النجاح يبدأ بخطوة عملية واحدة.\nركّز على ما يصنع الفرق الحقيقي.\nاستمر بالتطور كل يوم مع فيديوهاتك.",
    val textTitle: String = "فكرة سريعة",
    val textUseTts: Boolean = true,
    val promoBrand: String = "فيديوهاتك",
    val promoBadge: String = "عرض خاص 40%",
    val promoHeadline: String = "ارتقِ بجودة محتواك اليوم",
    val promoCta: String = "جرّب الآن مجاناً",
    val overlayMode: OverlayGeneratorMode = OverlayGeneratorMode.COUNTDOWN_321,
    val overlayBgTheme: OverlayBgTheme = OverlayBgTheme.GREEN_SCREEN,
    val overlayDurationSec: Int = 8,
    // Processing
    val isBusy: Boolean = false,
    val progressPercent: Int = 0,
    val statusMessage: String? = null,
    val lastOutputUri: String? = null,
    val lastOutputNote: String? = null
)

class AutoCreationViewModel(
    private val context: Context,
    private val studioRepository: StudioRepository,
    private val audioEngine: AudioCodecAndTagEngine,
    private val canvasEngine: CanvasVideoCreationEngine,
    private val highlightPlanner: AutoFolderHighlightPlanner,
    private val taskCenterManager: TaskCenterManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(AutoCreationUiState())
    val uiState: StateFlow<AutoCreationUiState> = _uiState.asStateFlow()

    private var timeLapseJob: Job? = null

    fun selectTab(tab: AutoCreationTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun addImagesToSlides(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val dur = _uiState.value.globalSlideDurationMs
        val added = uris.map { uri ->
            SlideshowSlideItem(
                id = UUID.randomUUID().toString(),
                imageUri = uri.toString(),
                durationMs = dur
            )
        }
        _uiState.update { it.copy(slides = it.slides + added, statusMessage = "تمت إضافة ${added.size} صور") }
    }

    fun moveSlideUp(index: Int) {
        _uiState.update { st ->
            if (index <= 0 || index >= st.slides.size) st
            else {
                val list = st.slides.toMutableList()
                val tmp = list[index - 1]
                list[index - 1] = list[index]
                list[index] = tmp
                st.copy(slides = list)
            }
        }
    }

    fun moveSlideDown(index: Int) {
        _uiState.update { st ->
            if (index < 0 || index >= st.slides.lastIndex) st
            else {
                val list = st.slides.toMutableList()
                val tmp = list[index + 1]
                list[index + 1] = list[index]
                list[index] = tmp
                st.copy(slides = list)
            }
        }
    }

    fun removeSlide(id: String) {
        _uiState.update { st -> st.copy(slides = st.slides.filterNot { it.id == id }) }
    }

    fun updateSlideCaption(id: String, caption: String) {
        _uiState.update { st ->
            st.copy(slides = st.slides.map { if (it.id == id) it.copy(caption = caption) else it })
        }
    }

    fun setGlobalSlideDurationMs(ms: Long) {
        val clean = ms.coerceIn(900L, 6000L)
        _uiState.update { st ->
            st.copy(
                globalSlideDurationMs = clean,
                slides = st.slides.map { it.copy(durationMs = clean) }
            )
        }
    }

    fun setTransition(transition: SlideshowTransitionType) = _uiState.update { it.copy(transition = transition) }
    fun setReelsTemplate(template: ReelsTemplateStyle) = _uiState.update { it.copy(reelsTemplate = template) }
    fun setAspectRatio(ratio: EditorAspectRatio) = _uiState.update { it.copy(aspectRatio = ratio) }
    fun setCollageLayout(layout: CollageGridLayout) = _uiState.update { it.copy(collageLayout = layout) }
    fun setCollageTitle(title: String) = _uiState.update { it.copy(collageTitle = title) }

    fun setMusicUri(uri: Uri?) {
        if (uri == null) return
        _uiState.update {
            it.copy(
                musicUriString = uri.toString(),
                musicLabel = uri.lastPathSegment?.substringAfterLast('/') ?: "مقطع موسيقي",
                beatAnalysis = null
            )
        }
    }

    fun clearMusic() = _uiState.update { it.copy(musicUriString = "", musicLabel = "", beatAnalysis = null) }

    fun analyzeAndSyncBeats() {
        val st = _uiState.value
        if (st.musicUriString.isBlank()) {
            _uiState.update { it.copy(statusMessage = "اختر موسيقى خلفية أولاً لتحليل الإيقاع") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progressPercent = 15) }
            val pcmRes = audioEngine.decodeUriToPcm(st.musicUriString, maxDurationMs = 90_000L)
            pcmRes.fold(
                onSuccess = { pcm ->
                    val analysis = withContext(Dispatchers.Default) {
                        BeatSyncDetector.detectBeatsFromPcm(pcm)
                    }
                    val aligned = BeatSyncDetector.alignSlideDurationsToBeats(
                        slideCount = st.slides.size,
                        beatTimestampsMs = analysis.beatTimestampsMs,
                        fallbackDurationMs = st.globalSlideDurationMs
                    )
                    val updatedSlides = st.slides.mapIndexed { idx, s ->
                        s.copy(durationMs = aligned.getOrElse(idx) { s.durationMs })
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            progressPercent = 0,
                            beatAnalysis = analysis,
                            slides = updatedSlides,
                            statusMessage = "تم رصد ${analysis.detectedBpm} BPM ومزامنة الشرائح مع الإيقاع"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, progressPercent = 0, statusMessage = err.message ?: "تعذر تحليل الصوت")
                    }
                }
            )
        }
    }

    fun generateSlideshow() {
        val st = _uiState.value
        if (st.slides.isEmpty() || st.isBusy) return
        runCreationTask("صناعة فيديو الشرائح", "شرائح الصور (${st.slides.size})") { folder ->
            canvasEngine.generateSlideshowMp4(
                slides = st.slides,
                aspectRatio = st.aspectRatio,
                transition = st.transition,
                template = st.reelsTemplate,
                musicUriString = st.musicUriString,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    fun generateCollageGrid() {
        val st = _uiState.value
        if (st.slides.isEmpty() || st.isBusy) return
        runCreationTask("شبكة كولاج متحركة", st.collageLayout.labelAr) { folder ->
            canvasEngine.generatePhotoCollageGridMp4(
                imageUris = st.slides.map { it.imageUri },
                layout = st.collageLayout,
                aspectRatio = st.aspectRatio,
                title = st.collageTitle,
                musicUriString = st.musicUriString,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    // ---------- Auto Folder Highlight Reel ----------

    fun scanHighlightFolder(treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progressPercent = 10) }
            val scanned = withContext(Dispatchers.IO) {
                highlightPlanner.scanSafFolderVideos(treeUri.toString())
            }
            val plan = highlightPlanner.planHighlightSegments(scanned, _uiState.value.highlightTargetSec)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    progressPercent = 0,
                    highlightVideos = scanned,
                    highlightFolderLabel = scanned.firstOrNull()?.folderName ?: "مجلد مختار",
                    highlightPlan = plan,
                    statusMessage = if (scanned.isEmpty()) "لم يُعثر على فيديوهات داخل المجلد" else "تم تخطيط ${plan.size} لقطات مميزة من ${scanned.size} فيديو"
                )
            }
        }
    }

    fun loadPickedHighlightVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val fakeItems = uris.mapIndexed { idx, u ->
            VideoItem(
                id = idx.toLong(),
                uriString = u.toString(),
                title = u.lastPathSegment?.substringAfterLast('/') ?: "فيديو ${idx + 1}",
                durationMs = 12_000L,
                sizeBytes = 0L,
                width = 1280,
                height = 720,
                dateModifiedSec = System.currentTimeMillis() / 1000L,
                mimeType = "video/mp4",
                folderName = "اختيار يدوي",
                formatLabel = "MP4"
            )
        }
        val plan = highlightPlanner.planHighlightSegments(fakeItems, _uiState.value.highlightTargetSec)
        _uiState.update {
            it.copy(
                highlightVideos = fakeItems,
                highlightFolderLabel = "مقاطع مختارة (${fakeItems.size})",
                highlightPlan = plan
            )
        }
    }

    fun setHighlightTargetSec(sec: Int) {
        val clean = sec.coerceIn(10, 90)
        val plan = highlightPlanner.planHighlightSegments(_uiState.value.highlightVideos, clean)
        _uiState.update { it.copy(highlightTargetSec = clean, highlightPlan = plan) }
    }

    fun exportHighlightReel() {
        val st = _uiState.value
        if (st.highlightPlan.isEmpty() || st.isBusy) return
        runCreationTask("ملخص المجلد التلقائي", "${st.highlightPlan.size} لقطات") { folder ->
            highlightPlanner.exportHighlightReel(
                segments = st.highlightPlan,
                aspectRatio = st.aspectRatio,
                musicUriString = st.musicUriString,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    // ---------- Time-Lapse & Stop-Motion Studio ----------

    fun setTimeLapseMode(enabled: Boolean) {
        if (!enabled) stopTimeLapseLoop()
        _uiState.update { it.copy(isTimeLapseMode = enabled) }
    }

    fun setTimeLapseIntervalSec(sec: Int) = _uiState.update { it.copy(timeLapseIntervalSec = sec.coerceIn(1, 30)) }
    fun setOnionSkinEnabled(enabled: Boolean) = _uiState.update { it.copy(onionSkinEnabled = enabled) }
    fun setOnionSkinAlpha(alpha: Float) = _uiState.update { it.copy(onionSkinAlpha = alpha.coerceIn(0.1f, 0.7f)) }
    fun setStopMotionFps(fps: Int) = _uiState.update { it.copy(stopMotionFps = fps.coerceIn(6, 60)) }

    fun createCaptureFrameFile(): File {
        val dir = File(context.cacheDir, "stopmotion_frames").apply { mkdirs() }
        return File(dir, "frame_${System.currentTimeMillis()}.jpg")
    }

    fun appendCapturedFrame(pathOrUri: String) {
        _uiState.update { it.copy(capturedFrames = it.capturedFrames + pathOrUri) }
    }

    fun importFrames(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _uiState.update {
            it.copy(
                capturedFrames = it.capturedFrames + uris.map { u -> u.toString() },
                statusMessage = "تم استيراد ${uris.size} إطارات"
            )
        }
    }

    fun removeCapturedFrame(index: Int) {
        _uiState.update { st ->
            if (index !in st.capturedFrames.indices) st
            else st.copy(capturedFrames = st.capturedFrames.toMutableList().apply { removeAt(index) })
        }
    }

    fun clearCapturedFrames() {
        stopTimeLapseLoop()
        _uiState.update { it.copy(capturedFrames = emptyList()) }
    }

    fun toggleTimeLapseLoop(triggerSnap: () -> Unit) {
        if (_uiState.value.isTimeLapseRunning) {
            stopTimeLapseLoop()
            return
        }
        timeLapseJob?.cancel()
        _uiState.update { it.copy(isTimeLapseRunning = true) }
        timeLapseJob = viewModelScope.launch {
            while (_uiState.value.isTimeLapseRunning) {
                triggerSnap()
                val interval = _uiState.value.timeLapseIntervalSec.coerceIn(1, 30)
                for (rem in interval downTo 1) {
                    if (!_uiState.value.isTimeLapseRunning) break
                    _uiState.update { it.copy(timeLapseCountdownSec = rem) }
                    delay(1000L)
                }
            }
            _uiState.update { it.copy(timeLapseCountdownSec = 0) }
        }
    }

    fun stopTimeLapseLoop() {
        timeLapseJob?.cancel()
        timeLapseJob = null
        _uiState.update { it.copy(isTimeLapseRunning = false, timeLapseCountdownSec = 0) }
    }

    fun compileTimeLapseOrStopMotion() {
        val st = _uiState.value
        if (st.capturedFrames.isEmpty() || st.isBusy) return
        stopTimeLapseLoop()
        runCreationTask("تجميع Time-Lapse / Stop-Motion", "${st.capturedFrames.size} لقطة @ ${st.stopMotionFps} FPS") { folder ->
            canvasEngine.compileFramesSequenceMp4(
                framePathsOrUris = st.capturedFrames,
                fps = st.stopMotionFps,
                aspectRatio = st.aspectRatio,
                musicUriString = st.musicUriString,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    // ---------- Text-to-Video, Fast Promo, Timers ----------

    fun setTextScript(v: String) = _uiState.update { it.copy(textScript = v) }
    fun setTextTitle(v: String) = _uiState.update { it.copy(textTitle = v) }
    fun setTextUseTts(v: Boolean) = _uiState.update { it.copy(textUseTts = v) }
    fun setPromoBrand(v: String) = _uiState.update { it.copy(promoBrand = v) }
    fun setPromoBadge(v: String) = _uiState.update { it.copy(promoBadge = v) }
    fun setPromoHeadline(v: String) = _uiState.update { it.copy(promoHeadline = v) }
    fun setPromoCta(v: String) = _uiState.update { it.copy(promoCta = v) }
    fun setOverlayMode(m: OverlayGeneratorMode) = _uiState.update { it.copy(overlayMode = m) }
    fun setOverlayBgTheme(t: OverlayBgTheme) = _uiState.update { it.copy(overlayBgTheme = t) }
    fun setOverlayDurationSec(s: Int) = _uiState.update { it.copy(overlayDurationSec = s.coerceIn(3, 60)) }

    fun generateTextToVideoReels() {
        val st = _uiState.value
        if (st.textScript.isBlank() || st.isBusy) return
        runCreationTask("تحويل النص لريلز آلي", st.textTitle.ifBlank { "ريلز نصي" }) { folder ->
            canvasEngine.generateTextToVideoReelsMp4(
                scriptText = st.textScript,
                title = st.textTitle,
                template = st.reelsTemplate,
                aspectRatio = st.aspectRatio,
                useTtsVoice = st.textUseTts,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    fun generateFastPromo() {
        val st = _uiState.value
        if (st.promoHeadline.isBlank() || st.isBusy) return
        val spec = FastPromoSpec(
            brandName = st.promoBrand,
            headline = st.promoHeadline,
            badgeText = st.promoBadge,
            ctaText = st.promoCta,
            aspectRatio = st.aspectRatio,
            style = st.reelsTemplate,
            imageUris = st.slides.map { it.imageUri }
        )
        runCreationTask("صانع البرومو التشويقي", st.promoHeadline) { folder ->
            canvasEngine.generateFastPromoMp4(
                spec = spec,
                musicUriString = st.musicUriString,
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    fun generateProgressOrCountdownOverlay() {
        val st = _uiState.value
        if (st.isBusy) return
        runCreationTask("توليد مؤقت وشريط تقدم", st.overlayMode.labelAr) { folder ->
            canvasEngine.generateProgressOrCountdownMp4(
                mode = st.overlayMode,
                bgTheme = st.overlayBgTheme,
                durationSec = st.overlayDurationSec,
                accentArgb = st.reelsTemplate.accentArgb.toInt(),
                saveFolderUri = folder,
                onProgress = ::updateProgress
            )
        }
    }

    private fun updateProgress(pct: Int) {
        _uiState.update { it.copy(progressPercent = pct.coerceIn(0, 100)) }
    }

    private fun runCreationTask(
        title: String,
        detail: String,
        block: suspend (saveFolderUri: String) -> Result<com.example.data.stage8.LosslessOperationOutput>
    ) {
        viewModelScope.launch {
            val taskId = "auto_${System.currentTimeMillis()}"
            _uiState.update { it.copy(isBusy = true, progressPercent = 2, lastOutputNote = null) }
            taskCenterManager.startTask(taskId, title, detail, TaskCategory.AUTO_CREATION, indeterminate = false)
            val saveFolder = studioRepository.settings.first().saveFolderUri
            val result = block(saveFolder)
            result.fold(
                onSuccess = { out ->
                    taskCenterManager.finishTask(taskId, "AUTO_CREATION", title, out.note ?: title, true)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            progressPercent = 100,
                            lastOutputUri = out.outputUris.firstOrNull(),
                            lastOutputNote = out.note,
                            statusMessage = out.note ?: "تم الإنتاج والحفظ بنجاح"
                        )
                    }
                },
                onFailure = { err ->
                    taskCenterManager.finishTask(taskId, "AUTO_CREATION", "فشل: $title", err.message ?: "", false)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            progressPercent = 0,
                            statusMessage = err.message ?: "تعذرت العملية"
                        )
                    }
                }
            )
        }
    }

    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    override fun onCleared() {
        stopTimeLapseLoop()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val studioRepository: StudioRepository,
        private val audioEngine: AudioCodecAndTagEngine,
        private val canvasEngine: CanvasVideoCreationEngine,
        private val highlightPlanner: AutoFolderHighlightPlanner,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AutoCreationViewModel(
                context = context.applicationContext,
                studioRepository = studioRepository,
                audioEngine = audioEngine,
                canvasEngine = canvasEngine,
                highlightPlanner = highlightPlanner,
                taskCenterManager = taskCenterManager
            ) as T
        }
    }
}
