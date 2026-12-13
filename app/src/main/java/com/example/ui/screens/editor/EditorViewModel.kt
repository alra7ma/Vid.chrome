package com.example.ui.screens.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.editor.AnimatedPathOverlay
import com.example.data.editor.AudioSyncEngine
import com.example.data.editor.AudioSyncResult
import com.example.data.editor.BlendMode
import com.example.data.editor.CameraMotionPreset
import com.example.data.editor.ChapterMarker
import com.example.data.editor.ChromaKeyConfig
import com.example.data.editor.ClipTransition
import com.example.data.editor.ColorGradingConfig
import com.example.data.editor.CopiedClipAttributes
import com.example.data.editor.CubeLutParser
import com.example.data.editor.EasingCurve
import com.example.data.editor.EditableSubtitleCue
import com.example.data.editor.EditorAspectRatio
import com.example.data.editor.EditorAudioLayer
import com.example.data.editor.EditorClip
import com.example.data.editor.EditorFontChoice
import com.example.data.editor.EditorHistoryManager
import com.example.data.editor.EditorJsonCodec
import com.example.data.editor.EditorOverlayLayer
import com.example.data.editor.EditorPipLayer
import com.example.data.editor.EditorProjectState
import com.example.data.editor.GlShaderEffectType
import com.example.data.editor.Keyframe
import com.example.data.editor.KeyframeProperty
import com.example.data.editor.ManualBlurZone
import com.example.data.editor.Media3VideoEditorEngine
import com.example.data.editor.MlKitVisionEngine
import com.example.data.editor.MotionGraphicItem
import com.example.data.editor.MotionTemplateType
import com.example.data.editor.NormalizedPathPoint
import com.example.data.editor.ObjectAttachMode
import com.example.data.editor.PerspectiveWarpCorners
import com.example.data.editor.ProceduralGeneratorType
import com.example.data.editor.RenderEstimate
import com.example.data.editor.RenderEstimator
import com.example.data.editor.RichTextOverlay
import com.example.data.editor.SafeZoneOverlayMode
import com.example.data.editor.SceneAnalysisResult
import com.example.data.editor.ShaderLayerConfig
import com.example.data.editor.ShapeMaskType
import com.example.data.editor.SmilingFrameCandidate
import com.example.data.editor.SpeedRampPreset
import com.example.data.editor.Stage6SubtitleEngine
import com.example.data.editor.StampAndWatermarkConfig
import com.example.data.editor.SubtitleConfig
import com.example.data.editor.TextAnimationStyle
import com.example.data.editor.TimelineEditMode
import com.example.data.editor.TimelineEngine
import com.example.data.editor.TransitionType
import com.example.data.editor.VideoAnalyzerEngine
import com.example.data.editor.VideoScopeData
import com.example.data.local.db.PersonalTemplateDao
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import com.example.data.stage11.ExportGuardLevel
import com.example.data.stage11.ThermalAndBatteryGuard
import com.example.data.tasks.TaskCategory
import com.example.data.tasks.TaskCenterManager
import com.example.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID
import kotlin.math.roundToLong

enum class EditorToolTab(val labelAr: String) {
    TIMELINE_CUT("قص وإيقاع"),
    AI_PRIVACY_SYNC("ذكاء ومزامنة"),
    TEXT_GRAPHICS("نصوص وقوالب"),
    SUBTITLES_SRT("الترجمة وSRT"),
    COLOR_LAB("مختبر الألوان"),
    GLSL_SHADERS("فلاتر Shaders"),
    PIP_CHROMA("PIP وكروما"),
    KEYFRAMES_TRANSITIONS("حركة وانتقالات"),
    PROCEDURAL_BG("خلفيات 3-2-1"),
    SPEED_MOTION("السرعة والعكس"),
    FRAME_STABILIZE("الأبعاد والتثبيت"),
    SMART_PROXY("ذكاء وبروكسي"),
    PROJECT_TEMPLATES("قوالب وحفظ")
}

@Serializable
data class EditorTemplatePayload(
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_16_9,
    val targetFps: Int = 30,
    val hdrToSdr: Boolean = true,
    val bpm: Int = 120,
    val speed: Float = 1.0f,
    val cameraMotion: CameraMotionPreset = CameraMotionPreset.NONE,
    val eisSmoothingStrength: Float = 0f
)

data class EditorUiState(
    val project: EditorProjectState = EditorProjectState(),
    val selectedClipId: String? = null,
    val selectedPipId: String? = null,
    val multiSelectedClipIds: Set<String> = emptySet(),
    val copiedAttributes: CopiedClipAttributes? = null,
    val safeZoneMode: SafeZoneOverlayMode = SafeZoneOverlayMode.NONE,
    val activeTab: EditorToolTab = EditorToolTab.TIMELINE_CUT,
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val timelinePxPerSec: Float = 56f,
    val beatSnapEnabled: Boolean = true,
    val splitCompareEnabled: Boolean = false,
    val splitCompareX: Float = 0.5f,
    val zebraWarningEnabled: Boolean = false,
    val showVideoScopes: Boolean = false,
    val liveScopes: VideoScopeData = VideoScopeData(),
    val isEyedropperActive: Boolean = false,
    val isCornerWarpEditActive: Boolean = false,
    // Stage 6 UI State
    val faceScanThumbnails: Map<Int, Bitmap> = emptyMap(),
    val smilingCandidates: List<SmilingFrameCandidate> = emptyList(),
    val isObjectTrackPickMode: Boolean = false,
    val pendingObjectAttachMode: ObjectAttachMode = ObjectAttachMode.BLUR,
    val pendingObjectOverlayText: String = "عنصر متتبع",
    val isFreehandDrawMode: Boolean = false,
    val freehandPendingPoints: List<NormalizedPathPoint> = emptyList(),
    val freehandDrawColorArgb: Long = 0xFFFF4D6DL,
    val isListeningDictation: Boolean = false,
    val lastAudioSyncInfo: AudioSyncResult? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val thumbnailsByClipId: Map<String, List<Bitmap>> = emptyMap(),
    val fullExportEstimate: RenderEstimate = RenderEstimator.estimate(EditorProjectState(), false),
    val proxyEstimate: RenderEstimate = RenderEstimator.estimate(EditorProjectState(), true),
    val sceneAnalysis: SceneAnalysisResult? = null,
    val isBusy: Boolean = false,
    val busyLabel: String = "",
    val exportProgressPercent: Int = 0,
    val lastExportedUri: String? = null,
    val statusMessage: String? = null
) {
    val selectedClip: EditorClip?
        get() = project.clips.firstOrNull { it.id == selectedClipId } ?: project.clips.firstOrNull()

    val selectedPip: EditorPipLayer?
        get() = project.pipLayers.firstOrNull { it.id == selectedPipId } ?: project.pipLayers.firstOrNull()
}

@OptIn(UnstableApi::class)
class EditorViewModel(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val studioRepository: StudioRepository,
    private val projectDraftDao: ProjectDraftDao,
    private val personalTemplateDao: PersonalTemplateDao,
    private val analyzerEngine: VideoAnalyzerEngine,
    private val editorEngine: Media3VideoEditorEngine,
    private val taskCenterManager: TaskCenterManager,
    private val thermalGuard: ThermalAndBatteryGuard? = null
) : ViewModel() {

    private val appContext = context.applicationContext
    private val history = EditorHistoryManager(maxSteps = 40)
    private var autoSaveJob: Job? = null
    private var exportJob: Job? = null
    private var lastPlaylistSignature: String = ""
    private var lastEffectsSignature: String = ""
    private var previewSpans: List<Triple<String, Long, Long>> = emptyList()
    private var initializedKey: String = ""

    val previewPlayer: ExoPlayer = ExoPlayer.Builder(appContext).build()

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    val savedTemplates: StateFlow<List<PersonalTemplateEntity>> = personalTemplateDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val libraryVideos: StateFlow<List<VideoItem>> = mediaRepository.indexedVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                previewPlayer.pause()
                _uiState.update { it.copy(isPlaying = false) }
            }
        }
    }

    init {
        previewPlayer.addListener(playerListener)
        startPlayheadTicker()
    }

    fun initialize(projectId: Long, initialVideoUri: String) {
        val key = "$projectId|$initialVideoUri"
        if (initializedKey == key) return
        initializedKey = key

        viewModelScope.launch {
            if (projectId > 0L) {
                val draft = projectDraftDao.getById(projectId)
                if (draft != null) {
                    val decoded = EditorJsonCodec.decodeProject(draft.timelineJson)
                    if (decoded != null && decoded.clips.isNotEmpty()) {
                        val hydrated = decoded.copy(projectId = draft.id, title = draft.title)
                        applyNewProject(hydrated, recordHistory = false)
                        hydrated.clips.forEach { loadFilmstripForClip(it) }
                        return@launch
                    } else if (draft.sourceUri.isNotBlank()) {
                        val clip = probeVideoClip(Uri.parse(draft.sourceUri))
                        val ratio = parseAspectRatio(draft.aspectRatio)
                        val loaded = EditorProjectState(
                            projectId = draft.id,
                            title = draft.title,
                            aspectRatio = ratio,
                            clips = listOfNotNull(clip)
                        )
                        applyNewProject(loaded, recordHistory = false)
                        clip?.let { loadFilmstripForClip(it) }
                        return@launch
                    }
                }
            }

            if (initialVideoUri.isNotBlank()) {
                val clip = probeVideoClip(Uri.parse(initialVideoUri))
                if (clip != null) {
                    val project = EditorProjectState(
                        title = "مونتاج: ${clip.title.take(24)}",
                        clips = listOf(clip)
                    )
                    applyNewProject(project, recordHistory = false)
                    loadFilmstripForClip(clip)
                }
            }
        }
    }

    fun addVideoUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var current = _uiState.value.project
            val newClips = mutableListOf<EditorClip>()
            uris.forEach { uri ->
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val probed = probeVideoClip(uri)
                if (probed != null) {
                    current = TimelineEngine.addClipAtEnd(current, probed)
                    newClips += probed
                }
            }
            if (newClips.isNotEmpty()) {
                mutateProject("إضافة ${newClips.size} مقطع") { current }
                _uiState.update { it.copy(selectedClipId = newClips.last().id) }
                newClips.forEach { loadFilmstripForClip(it) }
            }
        }
    }

    fun addLibraryVideo(video: VideoItem) {
        addVideoUris(listOf(Uri.parse(video.uriString)))
    }

    fun addAudioLayerUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val layer = probeAudioLayer(uri)
            mutateProject("إضافة طبقة صوتية: ${layer.title}") { proj ->
                val startMs = _uiState.value.playheadMs.coerceAtMost(proj.totalTimelineDurationMs)
                proj.copy(audioLayers = proj.audioLayers + layer.copy(timelineStartMs = startMs))
            }
        }
    }

    fun addLinkedOverlayMarker(label: String) {
        val clip = _uiState.value.selectedClip ?: return
        val clean = label.trim().ifBlank { "نص توضيحي" }
        mutateProject("إضافة طبقة مرتبطة بالمقطع") { proj ->
            val layer = EditorOverlayLayer(
                id = UUID.randomUUID().toString().take(8),
                label = clean,
                timelineStartMs = clip.timelineStartMs,
                durationMs = minOf(3_000L, clip.effectiveDurationMs),
                linkedClipId = clip.id
            )
            proj.copy(overlayLayers = proj.overlayLayers + layer)
        }
    }

    fun selectClip(clipId: String) {
        val clip = _uiState.value.project.clips.firstOrNull { it.id == clipId } ?: return
        _uiState.update { it.copy(selectedClipId = clipId, sceneAnalysis = null) }
        seekToTimelineMs(clip.timelineStartMs)
        syncPreviewEffectsOnly()
    }

    fun toggleMultiSelectClip(clipId: String) {
        _uiState.update { st ->
            val next = st.multiSelectedClipIds.toMutableSet()
            if (!next.add(clipId)) next.remove(clipId)
            st.copy(multiSelectedClipIds = next)
        }
    }

    fun setActiveTab(tab: EditorToolTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setTimelineZoom(pxPerSec: Float) {
        _uiState.update { it.copy(timelinePxPerSec = pxPerSec.coerceIn(24f, 180f)) }
    }

    fun togglePlayPause() {
        if (_uiState.value.project.clips.isEmpty()) return
        if (previewPlayer.isPlaying) {
            previewPlayer.pause()
        } else {
            if (previewPlayer.playbackState == Player.STATE_ENDED) {
                previewPlayer.seekTo(0, 0L)
            }
            previewPlayer.play()
        }
    }

    fun seekToTimelineMs(timelineMs: Long) {
        val total = _uiState.value.project.totalTimelineDurationMs.coerceAtLeast(1L)
        val target = timelineMs.coerceIn(0L, total)
        val snapped = if (_uiState.value.beatSnapEnabled && !previewPlayer.isPlaying) {
            TimelineEngine.snapToBeatGrid(
                positionMs = target,
                bpm = _uiState.value.project.bpm,
                beatOffsetMs = _uiState.value.project.beatOffsetMs,
                thresholdMs = 90L
            )
        } else target
        _uiState.update { it.copy(playheadMs = snapped) }

        val idx = previewSpans.indexOfFirst { (_, start, dur) -> snapped in start..(start + dur) }
        if (idx >= 0) {
            val offsetInClip = (snapped - previewSpans[idx].second).coerceAtLeast(0L)
            runCatching { previewPlayer.seekTo(idx, offsetInClip) }
        }
        if (_uiState.value.showVideoScopes && !previewPlayer.isPlaying) {
            refreshLiveScopesAtPlayhead()
        }
    }

    fun undo() {
        val prev = history.undo(_uiState.value.project) ?: return
        applyNewProject(prev, recordHistory = false, status = "تم التراجع")
    }

    fun redo() {
        val next = history.redo(_uiState.value.project) ?: return
        applyNewProject(next, recordHistory = false, status = "تمت الإعادة")
    }

    fun toggleEditMode() {
        val next = if (_uiState.value.project.editMode == TimelineEditMode.RIPPLE) {
            TimelineEditMode.OVERWRITE
        } else TimelineEditMode.RIPPLE
        mutateProject("وضع الخط الزمني: ${next.labelAr}") { it.copy(editMode = next) }
    }

    fun toggleBeatSnap() {
        _uiState.update { it.copy(beatSnapEnabled = !it.beatSnapEnabled) }
    }

    fun setBpm(bpm: Int) {
        mutateProject("ضبط الإيقاع $bpm BPM") { it.copy(bpm = bpm.coerceIn(40, 240)) }
    }

    fun cycleSafeZoneMode() {
        val entries = SafeZoneOverlayMode.entries
        val next = entries[(entries.indexOf(_uiState.value.safeZoneMode) + 1) % entries.size]
        _uiState.update { it.copy(safeZoneMode = next, statusMessage = "شبكة المعاينة: ${next.labelAr}") }
    }

    fun trimSelectedClip(trimStartMs: Long, trimEndMs: Long) {
        val clipId = _uiState.value.selectedClip?.id ?: return
        mutateProject("تم تحديث حدود القص") { proj ->
            TimelineEngine.trimClip(proj, clipId, trimStartMs, trimEndMs)
        }
    }

    fun splitSelectedClipAtPlayhead() {
        val clip = _uiState.value.selectedClip ?: return
        mutateProject("تم تقسيم المقطع عند المؤشر") { proj ->
            TimelineEngine.splitClipAt(
                project = proj,
                clipId = clip.id,
                splitTimelineMs = _uiState.value.playheadMs,
                snapToBeat = _uiState.value.beatSnapEnabled
            )
        }
    }

    fun deleteSelectedClip() {
        val clip = _uiState.value.selectedClip ?: return
        mutateProject("تم حذف المقطع") { proj ->
            TimelineEngine.deleteClip(proj, clip.id)
        }
    }

    fun deleteMiddleRangeOfSelected(cutStartOffsetMs: Long, cutEndOffsetMs: Long) {
        val clip = _uiState.value.selectedClip ?: return
        mutateProject("تم قص الجزء الأوسط") { proj ->
            TimelineEngine.deleteMiddleRange(proj, clip.id, cutStartOffsetMs, cutEndOffsetMs)
        }
    }

    fun autoCutSelected(useBeatInterval: Boolean, customIntervalMs: Long = 2_000L) {
        val clip = _uiState.value.selectedClip ?: return
        mutateProject(if (useBeatInterval) "تم التقطيع التلقائي على الإيقاع" else "تم التقطيع الزمني") { proj ->
            TimelineEngine.autoCutByBeatOrInterval(proj, clip.id, useBeatInterval, customIntervalMs)
        }
    }

    fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2_000L) {
        val clip = _uiState.value.selectedClip ?: return
        if (clip.isFreezeFrame || clip.isCompound) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري التقاط إطار التجميد...") }
            val localOffset = (_uiState.value.playheadMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
            val sourceMs = clip.trimStartMs + (localOffset * clip.speed).roundToLong()
            val outDir = File(appContext.filesDir, "freeze_frames").apply { mkdirs() }
            val outFile = File(outDir, "freeze_${clip.id}_${System.currentTimeMillis()}.png")
            val ok = analyzerEngine.captureFreezeFrameToFile(clip.sourceUri, sourceMs, outFile)
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (ok) {
                mutateProject("تم إدراج تجميد لقطة") { proj ->
                    TimelineEngine.insertFreezeFrame(
                        project = proj,
                        clipId = clip.id,
                        playheadTimelineMs = _uiState.value.playheadMs,
                        freezeDurationMs = freezeDurationMs,
                        freezeImageUri = Uri.fromFile(outFile).toString()
                    )
                }
            } else {
                _uiState.update { it.copy(statusMessage = "تعذر استخراج إطار التجميد") }
            }
        }
    }

    fun moveSelectedClip(moveEarlier: Boolean) {
        val clip = _uiState.value.selectedClip ?: return
        mutateProject("تم إعادة ترتيب المقطع") { proj ->
            TimelineEngine.moveClipOrder(proj, clip.id, moveEarlier)
        }
    }

    fun createCompoundClipFromSelectionOrAll() {
        val proj = _uiState.value.project
        val targets = if (_uiState.value.multiSelectedClipIds.size >= 2) {
            _uiState.value.multiSelectedClipIds.toList()
        } else {
            proj.clips.take(2).map { it.id }
        }
        if (targets.size < 2) {
            _uiState.update { it.copy(statusMessage = "اختر مقطعين على الأقل لتكوين مقطع مركب") }
            return
        }
        mutateProject("تم دمج المقاطع في Compound Clip") { p ->
            TimelineEngine.createCompoundClip(p, targets)
        }
        _uiState.update { it.copy(multiSelectedClipIds = emptySet()) }
    }

    fun expandSelectedCompoundClip() {
        val clip = _uiState.value.selectedClip ?: return
        if (!clip.isCompound) return
        mutateProject("تم فك المقطع المركب") { p ->
            TimelineEngine.expandCompoundClip(p, clip.id)
        }
    }

    fun copySelectedClipAttributes() {
        val clip = _uiState.value.selectedClip ?: return
        val attrs = TimelineEngine.copyAttributes(clip)
        _uiState.update { it.copy(copiedAttributes = attrs, statusMessage = "تم نسخ خصائص المقطع") }
    }

    fun pasteAttributesToSelected() {
        val clip = _uiState.value.selectedClip ?: return
        val attrs = _uiState.value.copiedAttributes ?: return
        mutateProject("تم لصق الخصائص على المقطع") { proj ->
            TimelineEngine.pasteAttributes(proj, clip.id, attrs)
        }
    }

    fun updateSelectedClipSpeed(speed: Float) {
        updateSelectedClip("تعديل السرعة إلى ${String.format(java.util.Locale.US, "%.2fx", speed)}") {
            it.copy(speed = speed.coerceIn(0.25f, 8.0f))
        }
    }

    fun toggleFrameBlendingSlowMo() {
        updateSelectedClip("تبديل سلاسة الإطارات") {
            it.copy(frameBlendingSlowMo = !it.frameBlendingSlowMo)
        }
    }

    fun setSpeedRampPreset(preset: SpeedRampPreset) {
        updateSelectedClip("تدرج السرعة: ${preset.labelAr}") {
            it.copy(speedRampPreset = preset)
        }
    }

    fun toggleReverseSelected() {
        updateSelectedClip("تبديل عكس المقطع") {
            it.copy(isReversed = !it.isReversed, isBoomerang = false)
        }
    }

    fun toggleBoomerangSelected() {
        updateSelectedClip("تبديل وضع Boomerang") {
            it.copy(isBoomerang = !it.isBoomerang, isReversed = false)
        }
    }

    fun rotateSelectedClip90() {
        updateSelectedClip("تدوير 90°") {
            it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f)
        }
    }

    fun toggleFlipHorizontal() {
        updateSelectedClip("قلب أفقي") { it.copy(flipHorizontal = !it.flipHorizontal) }
    }

    fun toggleFlipVertical() {
        updateSelectedClip("قلب عمودي") { it.copy(flipVertical = !it.flipVertical) }
    }

    fun toggleMuteSelected() {
        updateSelectedClip("كتم/إلغاء كتم الصوت") { it.copy(isMuted = !it.isMuted) }
    }

    fun setSelectedCameraMotion(preset: CameraMotionPreset) {
        updateSelectedClip("حركة الكاميرا: ${preset.labelAr}") { it.copy(cameraMotion = preset) }
    }

    fun setSelectedEisStrength(strength: Float) {
        updateSelectedClip("تثبيت الاهتزاز ${(strength * 100).toInt()}%") {
            it.copy(eisSmoothingStrength = strength.coerceIn(0f, 1f))
        }
    }

    fun setAspectRatio(ratio: EditorAspectRatio) {
        mutateProject("نسبة العرض: ${ratio.labelAr}") { it.copy(aspectRatio = ratio) }
    }

    fun setTargetFps(fps: Int) {
        mutateProject("معدل الإطارات ${fps}fps") { it.copy(targetFps = fps) }
    }

    fun toggleHdrToSdr() {
        mutateProject("تبديل تحويل HDR → SDR") { it.copy(hdrToSdr = !it.hdrToSdr) }
    }

    fun autoCropBlackBarsSelected() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "فحص الأشرطة السوداء للقص التلقائي...") }
            val crop = analyzerEngine.detectBlackBarsForAutoCrop(clip.sourceUri, clip.sourceDurationMs)
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            val changed = crop.left > 0.01f || crop.top > 0.01f || crop.right < 0.99f || crop.bottom < 0.99f
            if (changed) {
                updateSelectedClip("تم قص الأشرطة السوداء تلقائياً") {
                    it.copy(cropLeft = crop.left, cropTop = crop.top, cropRight = crop.right, cropBottom = crop.bottom)
                }
            } else {
                _uiState.update { it.copy(statusMessage = "الفيديو خالٍ من الأشرطة السوداء الظاهرة") }
            }
        }
    }

    fun resetClipCrop() {
        updateSelectedClip("إلغاء القص الحر") {
            it.copy(cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f)
        }
    }

    fun analyzeSelectedScenesAndBlackFrames() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "تحليل تغير المشاهد والإطارات السوداء...") }
            val analysis = analyzerEngine.detectSceneCutsAndBlackFrozenFrames(clip.sourceUri, clip.sourceDurationMs)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    sceneAnalysis = analysis,
                    statusMessage = "تم رصد ${analysis.sceneCutTimestampsMs.size} قطع مشهد و ${analysis.badSegments.size} مقاطع سوداء/متجمدة"
                )
            }
        }
    }

    fun applySuggestedCleanTrim() {
        val clip = _uiState.value.selectedClip ?: return
        val analysis = _uiState.value.sceneAnalysis ?: return
        mutateProject("تم قص الإطارات السوداء/المتجمدة") { proj ->
            TimelineEngine.trimClip(proj, clip.id, analysis.suggestedActiveStartMs, analysis.suggestedActiveEndMs)
        }
    }

    fun autoSplitAtDetectedSceneCuts() {
        val clip = _uiState.value.selectedClip ?: return
        val cuts = _uiState.value.sceneAnalysis?.sceneCutTimestampsMs.orEmpty()
        if (cuts.isEmpty()) return
        mutateProject("تم تقسيم ${cuts.size} مشهد تلقائياً") { proj ->
            var updatedProj = proj
            cuts.sortedDescending().forEach { cutSourceMs ->
                val targetClip = updatedProj.clips.firstOrNull {
                    it.sourceUri == clip.sourceUri && cutSourceMs in (it.trimStartMs + 250L)..(it.trimEndMs - 250L)
                }
                if (targetClip != null) {
                    val ratio = (cutSourceMs - targetClip.trimStartMs).toDouble() / targetClip.sourceSpanMs.toDouble()
                    val splitTimelineMs = targetClip.timelineStartMs + (targetClip.effectiveDurationMs * ratio).roundToLong()
                    updatedProj = TimelineEngine.splitClipAt(updatedProj, targetClip.id, splitTimelineMs, snapToBeat = false)
                }
            }
            updatedProj
        }
    }

    fun generate720pProxyForSelected() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري توليد نسخة البروكسي 720p...") }
            val res = editorEngine.generate720pProxy(clip.sourceUri, clip.id)
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            res.onSuccess { proxyUri ->
                mutateProject("تفعيل البروكسي 720p للتحرير السلس") { proj ->
                    proj.copy(
                        useProxyEditing = true,
                        clips = proj.clips.map { if (it.id == clip.id) it.copy(proxyUri = proxyUri) else it }
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = err.localizedMessage ?: "تعذر إنشاء البروكسي") }
            }
        }
    }

    fun toggleProxyEditing() {
        mutateProject("تبديل وضع البروكسي 720p") { it.copy(useProxyEditing = !it.useProxyEditing) }
    }

    fun exportLosslessFastTrimSelected() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "قص فوري بدون إعادة ترميز (MediaMuxer)...") }
            val settings = studioRepository.settings.first()
            val result = editorEngine.exportLosslessFastTrim(
                clip = clip,
                outputBaseName = clip.title.take(20),
                saveFolderUri = settings.saveFolderUri
            )
            studioRepository.logTask(
                type = "LOSSLESS_TRIM",
                title = "قص فوري بدون ترميز",
                detail = if (result.success) "تم حفظ ${result.outputName}" else (result.errorMessage ?: "فشل"),
                status = if (result.success) "SUCCESS" else "ERROR"
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    lastExportedUri = result.outputUriString,
                    statusMessage = if (result.success) "تم القص السريع: ${result.outputName}" else result.errorMessage
                )
            }
        }
    }

    fun exportFullProject() {
        val project = _uiState.value.project
        if (project.clips.isEmpty() || exportJob?.isActive == true) return
        exportJob = viewModelScope.launch {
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
            val taskId = "editor_export_${System.currentTimeMillis()}"
            taskCenterManager.startTask(
                id = taskId,
                title = "تصدير: ${project.title}",
                detail = "تجهيز Media3 Transformer...",
                category = TaskCategory.CLIP_EXPORT,
                indeterminate = false
            )
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyLabel = "جاري التصيير...",
                    exportProgressPercent = 0,
                    statusMessage = warnNotice ?: it.statusMessage
                )
            }
            val result = editorEngine.exportProjectComposition(
                project = project,
                saveFolderUri = settings.saveFolderUri,
                onProgress = { pct, label ->
                    taskCenterManager.updateTask(taskId, pct / 100f, label)
                    _uiState.update { it.copy(exportProgressPercent = pct, busyLabel = label) }
                }
            )
            taskCenterManager.finishTask(
                id = taskId,
                taskType = "EDITOR_EXPORT",
                title = "تصدير ${project.title}",
                detail = if (result.success) "تم التصدير إلى ${result.outputName}" else (result.errorMessage ?: "فشل التصدير"),
                success = result.success
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    exportProgressPercent = 0,
                    lastExportedUri = result.outputUriString,
                    statusMessage = if (result.success) "تم التصدير بنجاح: ${result.outputName}" else result.errorMessage
                )
            }
        }
    }

    fun saveAsPersonalTemplate(name: String, category: String = "مونتاج شخصي") {
        val clean = name.trim()
        if (clean.isBlank()) return
        val st = _uiState.value
        val clip = st.selectedClip
        val payload = EditorTemplatePayload(
            aspectRatio = st.project.aspectRatio,
            targetFps = st.project.targetFps,
            hdrToSdr = st.project.hdrToSdr,
            bpm = st.project.bpm,
            speed = clip?.speed ?: 1.0f,
            cameraMotion = clip?.cameraMotion ?: CameraMotionPreset.NONE,
            eisSmoothingStrength = clip?.eisSmoothingStrength ?: 0f
        )
        viewModelScope.launch {
            personalTemplateDao.insert(
                PersonalTemplateEntity(
                    name = clean,
                    category = category,
                    targetCodec = "H.264",
                    targetResolution = st.project.aspectRatio.labelAr,
                    targetFps = st.project.targetFps,
                    configJson = EditorJsonCodec.json.encodeToString(payload)
                )
            )
            _uiState.update { it.copy(statusMessage = "تم حفظ القالب: $clean") }
        }
    }

    fun applyPersonalTemplate(template: PersonalTemplateEntity) {
        val payload = runCatching {
            EditorJsonCodec.json.decodeFromString<EditorTemplatePayload>(template.configJson)
        }.getOrNull() ?: return
        mutateProject("تم تطبيق قالب: ${template.name}") { proj ->
            proj.copy(
                aspectRatio = payload.aspectRatio,
                targetFps = payload.targetFps,
                hdrToSdr = payload.hdrToSdr,
                bpm = payload.bpm,
                clips = proj.clips.map {
                    it.copy(
                        speed = payload.speed,
                        cameraMotion = payload.cameraMotion,
                        eisSmoothingStrength = payload.eisSmoothingStrength
                    )
                }
            )
        }
    }

    fun exportPortableBundleToUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val raw = EditorJsonCodec.encodePortableBundle(_uiState.value.project)
            val ok = runCatching {
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(raw.toByteArray(Charsets.UTF_8))
                } != null
            }.getOrDefault(false)
            _uiState.update {
                it.copy(statusMessage = if (ok) "تم تصدير حزمة المشروع المحمولة (.vhproj.json)" else "فشل تصدير الحزمة")
            }
        }
    }

    fun importPortableBundleFromUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val bundle = raw?.let { EditorJsonCodec.decodePortableBundle(it) }
            if (bundle != null) {
                withContext(Dispatchers.Main) {
                    mutateProject("تم استيراد حزمة: ${bundle.project.title}") { bundle.project }
                    bundle.project.clips.forEach { loadFilmstripForClip(it) }
                }
            } else {
                _uiState.update { it.copy(statusMessage = "ملف الحزمة غير صالح") }
            }
        }
    }

    fun renameProject(newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return
        mutateProject("تم تغيير اسم المشروع") { it.copy(title = clean) }
    }

    fun saveProjectNow() {
        viewModelScope.launch {
            persistProjectToRoom(_uiState.value.project, silent = false)
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun updateSelectedClip(status: String?, transform: (EditorClip) -> EditorClip) {
        val targetId = _uiState.value.selectedClip?.id ?: return
        mutateProject(status) { proj ->
            val updated = proj.clips.map { if (it.id == targetId) transform(it) else it }
            val rebased = if (proj.editMode == TimelineEditMode.RIPPLE) {
                TimelineEngine.recomputeSequentialPositions(updated)
            } else updated
            proj.copy(clips = rebased)
        }
    }

    private fun mutateProject(status: String? = null, mutator: (EditorProjectState) -> EditorProjectState) {
        val current = _uiState.value.project
        history.pushBeforeMutation(current)
        val next = mutator(current).copy(updatedAt = System.currentTimeMillis())
        applyNewProject(next, recordHistory = false, status = status)
    }

    private fun applyNewProject(
        next: EditorProjectState,
        recordHistory: Boolean = false,
        status: String? = null
    ) {
        if (recordHistory) history.pushBeforeMutation(_uiState.value.project)
        val currentSel = _uiState.value.selectedClipId
        val resolvedSel = if (next.clips.any { it.id == currentSel }) currentSel else next.clips.firstOrNull()?.id
        val currentPip = _uiState.value.selectedPipId
        val resolvedPip = if (next.pipLayers.any { it.id == currentPip }) currentPip else next.pipLayers.firstOrNull()?.id

        _uiState.update {
            it.copy(
                project = next,
                selectedClipId = resolvedSel,
                selectedPipId = resolvedPip,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                fullExportEstimate = RenderEstimator.estimate(next, isProxyPreview = false),
                proxyEstimate = RenderEstimator.estimate(next, isProxyPreview = true),
                statusMessage = status ?: it.statusMessage
            )
        }
        rebuildPreviewPlaylistIfNeeded(next)
        scheduleAutoSave(next)
        if (_uiState.value.showVideoScopes) refreshLiveScopesAtPlayhead()
    }

    private fun rebuildPreviewPlaylistIfNeeded(project: EditorProjectState) {
        val expanded = project.clips.flatMap { clip ->
            if (clip.isCompound && clip.compoundChildren.isNotEmpty()) clip.compoundChildren else listOf(clip)
        }
        val signature = expanded.joinToString("|") {
            val activeUri = if (project.useProxyEditing && it.proxyUri.isNotBlank()) it.proxyUri else it.sourceUri
            "${it.id}:${activeUri}:${it.trimStartMs}:${it.trimEndMs}:${it.isFreezeFrame}:${it.freezeImageUri}:${it.isProcedural}:${it.proceduralType}"
        }

        val spans = mutableListOf<Triple<String, Long, Long>>()
        var cursor = 0L
        expanded.forEach { clip ->
            spans += Triple(clip.id, cursor, clip.effectiveDurationMs)
            cursor += clip.effectiveDurationMs
        }
        previewSpans = spans

        if (signature != lastPlaylistSignature) {
            lastPlaylistSignature = signature
            val mediaItems = expanded.map { clip ->
                val activeUri = when {
                    clip.isProcedural -> editorEngine.ensureProceduralBlankUri()
                    clip.isFreezeFrame && clip.freezeImageUri.isNotBlank() -> clip.freezeImageUri
                    project.useProxyEditing && clip.proxyUri.isNotBlank() -> clip.proxyUri
                    else -> clip.sourceUri
                }
                val builder = MediaItem.Builder().setUri(Uri.parse(activeUri))
                if (clip.isFreezeFrame || clip.isProcedural) {
                    builder.setImageDurationMs(clip.effectiveDurationMs)
                } else {
                    builder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.trimStartMs.coerceAtLeast(0L))
                            .setEndPositionMs(clip.trimEndMs.coerceAtLeast(clip.trimStartMs + 250L))
                            .build()
                    )
                }
                builder.build()
            }
            previewPlayer.setMediaItems(mediaItems, true)
            previewPlayer.prepare()
        }
        syncPreviewEffectsOnly()
    }

    private fun syncPreviewEffectsOnly() {
        val st = _uiState.value
        val clip = st.selectedClip
        val fxSig = listOf(
            clip?.id,
            clip?.rotationDegrees,
            clip?.flipHorizontal,
            clip?.flipVertical,
            clip?.cropLeft,
            clip?.cropTop,
            clip?.cropRight,
            clip?.cropBottom,
            clip?.cameraMotion,
            clip?.colorGrading,
            clip?.shaderEffects,
            clip?.transitionOut,
            clip?.keyframes,
            clip?.isProcedural,
            clip?.proceduralType,
            clip?.faceBlurEnabled,
            clip?.faceTracks,
            clip?.trackedObjects,
            clip?.manualBlurZones,
            clip?.smartReframe,
            st.project.aspectRatio,
            st.project.bpm,
            st.project.pipLayers,
            st.project.textOverlays,
            st.project.motionGraphics,
            st.project.chapterMarkers,
            st.project.showChapterProgressBar,
            st.project.pathOverlays,
            st.project.stampWatermark,
            st.project.subtitleCues,
            st.project.subtitleConfig,
            st.splitCompareEnabled,
            st.splitCompareX,
            st.zebraWarningEnabled
        ).joinToString(":")
        if (fxSig != lastEffectsSignature) {
            lastEffectsSignature = fxSig
            val effects = editorEngine.buildPreviewVideoEffects(
                clip = clip,
                aspectRatio = st.project.aspectRatio,
                bpm = st.project.bpm,
                pipLayers = st.project.pipLayers,
                splitCompareEnabled = st.splitCompareEnabled,
                splitCompareX = st.splitCompareX,
                zebraWarningEnabled = st.zebraWarningEnabled,
                project = st.project
            )
            runCatching { previewPlayer.setVideoEffects(effects) }
        }
        val activeSpeed = clip?.speed?.coerceIn(0.25f, 4.0f) ?: 1.0f
        previewPlayer.playbackParameters = PlaybackParameters(activeSpeed)
        previewPlayer.volume = if (clip?.isMuted == true) 0f else (clip?.volume ?: 1f)
    }

    private fun startPlayheadTicker() {
        viewModelScope.launch {
            while (isActive) {
                if (previewPlayer.isPlaying && previewSpans.isNotEmpty()) {
                    val idx = previewPlayer.currentMediaItemIndex
                    if (idx in previewSpans.indices) {
                        val timelineStart = previewSpans[idx].second
                        val currentMs = timelineStart + previewPlayer.currentPosition.coerceAtLeast(0L)
                        _uiState.update { it.copy(playheadMs = currentMs) }
                    }
                }
                delay(80L)
            }
        }
    }

    private fun loadFilmstripForClip(clip: EditorClip) {
        if (clip.isFreezeFrame || clip.isCompound || _uiState.value.thumbnailsByClipId.containsKey(clip.id)) return
        viewModelScope.launch {
            val thumbs = analyzerEngine.extractFilmstripThumbnails(
                uriString = clip.sourceUri,
                trimStartMs = clip.trimStartMs,
                trimEndMs = clip.trimEndMs,
                count = 6
            )
            if (thumbs.isNotEmpty()) {
                _uiState.update { st ->
                    st.copy(thumbnailsByClipId = st.thumbnailsByClipId + (clip.id to thumbs))
                }
            }
        }
    }

    private fun scheduleAutoSave(project: EditorProjectState) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(1_200L)
            persistProjectToRoom(project, silent = true)
        }
    }

    private suspend fun persistProjectToRoom(project: EditorProjectState, silent: Boolean) {
        val jsonStr = EditorJsonCodec.encodeProject(project)
        val firstUri = project.clips.firstOrNull()?.sourceUri.orEmpty()
        val id = projectDraftDao.insert(
            ProjectDraftEntity(
                id = project.projectId,
                title = project.title,
                sourceUri = firstUri,
                aspectRatio = project.aspectRatio.labelAr.substringBefore(" "),
                durationMs = project.totalTimelineDurationMs,
                timelineJson = jsonStr,
                status = "DRAFT",
                updatedAt = System.currentTimeMillis()
            )
        )
        if (project.projectId == 0L || !silent) {
            _uiState.update { st ->
                st.copy(
                    project = st.project.copy(projectId = id),
                    statusMessage = if (silent) st.statusMessage else "تم حفظ المشروع في Room"
                )
            }
        }
    }

    private suspend fun probeVideoClip(uri: Uri): EditorClip? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, uri)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5_000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val displayName = resolveDisplayName(uri) ?: "مقطع فيديو"
            EditorClip(
                id = UUID.randomUUID().toString().take(8),
                title = displayName,
                sourceUri = uri.toString(),
                trimStartMs = 0L,
                trimEndMs = dur.coerceAtLeast(500L),
                sourceDurationMs = dur.coerceAtLeast(500L),
                width = w,
                height = h
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private suspend fun probeAudioLayer(uri: Uri): EditorAudioLayer = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var dur = 10_000L
        try {
            retriever.setDataSource(appContext, uri)
            dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }
        EditorAudioLayer(
            id = UUID.randomUUID().toString().take(8),
            title = resolveDisplayName(uri) ?: "مسار صوتي",
            sourceUri = uri.toString(),
            durationMs = dur.coerceAtLeast(1_000L)
        )
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun parseAspectRatio(raw: String): EditorAspectRatio {
        return when {
            raw.contains("9:16") -> EditorAspectRatio.RATIO_9_16
            raw.contains("1:1") -> EditorAspectRatio.RATIO_1_1
            raw.contains("4:5") -> EditorAspectRatio.RATIO_4_5
            raw.contains("2.35") -> EditorAspectRatio.RATIO_2_35_1
            else -> EditorAspectRatio.RATIO_16_9
        }
    }

    // =========================================================================
    // Stage 5: Keyframes, Transitions, PIP + Chroma + Warp, Color Lab & Shaders
    // =========================================================================

    fun addKeyframe(
        property: KeyframeProperty,
        value: Float,
        easing: EasingCurve,
        applyToSelectedPip: Boolean
    ) {
        val playhead = _uiState.value.playheadMs
        if (applyToSelectedPip) {
            val pip = _uiState.value.selectedPip ?: return
            val offsetMs = (playhead - pip.timelineStartMs).coerceIn(0L, pip.durationMs)
            val kf = Keyframe(
                id = UUID.randomUUID().toString().take(8),
                timeOffsetMs = offsetMs,
                property = property,
                value = value,
                easing = easing
            )
            updateSelectedPip("تمت إضافة نقطة مفتاحية للطبقة") {
                it.copy(keyframes = (it.keyframes + kf).sortedBy { k -> k.timeOffsetMs })
            }
        } else {
            val clip = _uiState.value.selectedClip ?: return
            val offsetMs = (playhead - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
            val kf = Keyframe(
                id = UUID.randomUUID().toString().take(8),
                timeOffsetMs = offsetMs,
                property = property,
                value = value,
                easing = easing
            )
            updateSelectedClip("تمت إضافة نقطة مفتاحية للمقطع") {
                it.copy(keyframes = (it.keyframes + kf).sortedBy { k -> k.timeOffsetMs })
            }
        }
    }

    fun removeKeyframe(keyframeId: String, fromSelectedPip: Boolean) {
        if (fromSelectedPip) {
            updateSelectedPip("تم حذف النقطة المفتاحية") {
                it.copy(keyframes = it.keyframes.filterNot { k -> k.id == keyframeId })
            }
        } else {
            updateSelectedClip("تم حذف النقطة المفتاحية") {
                it.copy(keyframes = it.keyframes.filterNot { k -> k.id == keyframeId })
            }
        }
    }

    fun setSelectedClipTransition(type: TransitionType, durationMs: Long) {
        val dur = durationMs.coerceIn(250L, 2_500L)
        updateSelectedClip("انتقال المقطع: ${type.labelAr}") {
            it.copy(transitionOut = ClipTransition(type = type, durationMs = dur))
        }
    }

    fun addPipLayerUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val probed = probeVideoClip(uri) ?: return@launch
            val id = UUID.randomUUID().toString().take(8)
            val startMs = _uiState.value.playheadMs.coerceAtMost(_uiState.value.project.totalTimelineDurationMs)
            val pip = EditorPipLayer(
                id = id,
                title = probed.title,
                sourceUri = uri.toString(),
                timelineStartMs = startMs,
                durationMs = probed.effectiveDurationMs.coerceAtLeast(1_500L)
            )
            mutateProject("تمت إضافة طبقة PIP: ${pip.title}") { proj ->
                proj.copy(pipLayers = proj.pipLayers + pip)
            }
            _uiState.update { it.copy(selectedPipId = id) }
        }
    }

    fun selectPipLayer(pipId: String) {
        _uiState.update { it.copy(selectedPipId = pipId) }
    }

    fun deleteSelectedPip() {
        val target = _uiState.value.selectedPip ?: return
        mutateProject("تم حذف طبقة PIP") { proj ->
            proj.copy(pipLayers = proj.pipLayers.filterNot { it.id == target.id })
        }
    }

    fun updateSelectedPip(status: String? = null, transform: (EditorPipLayer) -> EditorPipLayer) {
        val targetId = _uiState.value.selectedPip?.id ?: return
        mutateProject(status) { proj ->
            proj.copy(pipLayers = proj.pipLayers.map { if (it.id == targetId) transform(it) else it })
        }
    }

    fun toggleCornerWarpEdit() {
        val pip = _uiState.value.selectedPip ?: return
        val nextEdit = !_uiState.value.isCornerWarpEditActive
        if (nextEdit && !pip.perspectiveWarp.enabled) {
            updateSelectedPip("تفعيل التشويه المنظوري 4 زوايا") {
                it.copy(perspectiveWarp = it.perspectiveWarp.copy(enabled = true))
            }
        }
        _uiState.update { it.copy(isCornerWarpEditActive = nextEdit) }
    }

    fun updatePipWarpCorner(cornerIndex: Int, normX: Float, normY: Float) {
        val x = normX.coerceIn(-0.15f, 1.15f)
        val y = normY.coerceIn(-0.15f, 1.15f)
        updateSelectedPip(null) { pip ->
            val w = pip.perspectiveWarp.copy(enabled = true)
            val updated = when (cornerIndex) {
                0 -> w.copy(topLeftX = x, topLeftY = y)
                1 -> w.copy(topRightX = x, topRightY = y)
                2 -> w.copy(bottomLeftX = x, bottomLeftY = y)
                else -> w.copy(bottomRightX = x, bottomRightY = y)
            }
            pip.copy(perspectiveWarp = updated)
        }
    }

    fun resetPipPerspectiveCorners() {
        updateSelectedPip("إعادة ضبط التشويه المنظوري") {
            it.copy(perspectiveWarp = PerspectiveWarpCorners(enabled = false))
        }
        _uiState.update { it.copy(isCornerWarpEditActive = false) }
    }

    fun updateColorGrading(status: String? = null, transform: (ColorGradingConfig) -> ColorGradingConfig) {
        updateSelectedClip(status) { clip ->
            clip.copy(colorGrading = transform(clip.colorGrading))
        }
    }

    fun resetColorGrading() {
        updateSelectedClip("تمت إعادة ضبط ألوان المقطع") {
            it.copy(colorGrading = ColorGradingConfig())
        }
    }

    fun setLutPreset(presetId: String) {
        updateColorGrading(
            status = if (presetId.isBlank()) "إلغاء فلتر LUT" else "تطبيق LUT: $presetId"
        ) {
            it.copy(lutPresetId = presetId, customLutRaw = "", customLutName = "")
        }
    }

    fun importCubeLutUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val fileName = resolveDisplayName(uri) ?: "Custom.cube"
            val parsed = raw?.let { CubeLutParser.parse(it, fileName) }
            withContext(Dispatchers.Main) {
                if (parsed != null && raw != null) {
                    updateColorGrading("تم استيراد 3D LUT: ${parsed.title} (${parsed.size}³)") {
                        it.copy(
                            lutPresetId = "",
                            customLutName = parsed.title,
                            customLutRaw = raw,
                            lutIntensity = 0.9f
                        )
                    }
                } else {
                    _uiState.update { it.copy(statusMessage = "ملف .cube غير صالح أو غير مدعوم") }
                }
            }
        }
    }

    fun applyReinhardColorMatch(referenceImageUri: Uri?) {
        val clip = _uiState.value.selectedClip ?: return
        if (referenceImageUri == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري مطابقة الألوان الإحصائية (Reinhard)...") }
            val merged = EditorStage5Helper.computeReinhardMatchMerged(
                context = appContext,
                clip = clip,
                timelineMs = _uiState.value.playheadMs,
                referenceImageUri = referenceImageUri,
                existingConfig = clip.colorGrading
            )
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (merged != null) {
                updateColorGrading("تمت مطابقة ألوان الصورة المرجعية بنجاح") { merged }
            } else {
                _uiState.update { it.copy(statusMessage = "تعذر تحليل إطار الفيديو أو الصورة المرجعية") }
            }
        }
    }

    fun toggleEyedropperMode() {
        _uiState.update { st ->
            val next = !st.isEyedropperActive
            st.copy(
                isEyedropperActive = next,
                statusMessage = if (next) "اضغط على أي منطقة بيضاء/رمادية في الفيديو لموازنة اللون الأبيض" else null
            )
        }
    }

    fun applyEyedropperWhiteBalanceAt(normX: Float, normY: Float) {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            val correction = EditorStage5Helper.computeWhiteBalanceAtPoint(
                context = appContext,
                clip = clip,
                timelineMs = _uiState.value.playheadMs,
                normX = normX,
                normY = normY
            )
            _uiState.update { it.copy(isEyedropperActive = false) }
            if (correction != null) {
                updateColorGrading("تم تصحيح توازن الأبيض بالقطّارة") {
                    it.copy(
                        temperature = correction.first,
                        tint = correction.second
                    )
                }
            } else {
                _uiState.update { it.copy(statusMessage = "تعذر قراءة اللون من الإطار الحالي") }
            }
        }
    }

    fun toggleBeforeAfterSplit() {
        _uiState.update { st ->
            val next = !st.splitCompareEnabled
            st.copy(
                splitCompareEnabled = next,
                statusMessage = if (next) "مقارنة قبل/بعد مفعلة — اسحب الفاصل على المعاينة" else "تم إيقاف مقارنة قبل/بعد"
            )
        }
        syncPreviewEffectsOnly()
    }

    fun setBeforeAfterSplitX(x: Float) {
        _uiState.update { it.copy(splitCompareX = x.coerceIn(0.08f, 0.92f)) }
        syncPreviewEffectsOnly()
    }

    fun toggleZebraWarning() {
        _uiState.update { st ->
            val next = !st.zebraWarningEnabled
            st.copy(
                zebraWarningEnabled = next,
                statusMessage = if (next) "تحذير البث الآمن Zebra مفعّل (أحمر: تشبع فائق، أزرق: ظل ساقط)" else "تم إيقاف تحذير Zebra"
            )
        }
        syncPreviewEffectsOnly()
    }

    fun toggleVideoScopes() {
        val next = !_uiState.value.showVideoScopes
        _uiState.update { it.copy(showVideoScopes = next) }
        if (next) refreshLiveScopesAtPlayhead()
    }

    fun refreshLiveScopesAtPlayhead() {
        val clip = _uiState.value.selectedClip ?: return
        val playhead = _uiState.value.playheadMs
        viewModelScope.launch {
            val data = EditorStage5Helper.computeScopesForClip(appContext, clip, playhead)
            if (data != null) {
                _uiState.update { it.copy(liveScopes = data) }
            }
        }
    }

    fun addProceduralClip(type: ProceduralGeneratorType, durationMs: Long = 4_000L) {
        if (type == ProceduralGeneratorType.NONE) return
        val uriStr = editorEngine.ensureProceduralBlankUri()
        val id = UUID.randomUUID().toString().take(8)
        val clip = EditorClip(
            id = id,
            title = type.labelAr,
            sourceUri = uriStr,
            trimStartMs = 0L,
            trimEndMs = durationMs.coerceIn(1_500L, 20_000L),
            sourceDurationMs = durationMs.coerceIn(1_500L, 20_000L),
            width = 1920,
            height = 1080,
            isMuted = true,
            isProcedural = true,
            proceduralType = type
        )
        mutateProject("تمت إضافة خلفية مولّدة: ${type.labelAr}") { proj ->
            TimelineEngine.addClipAtEnd(proj, clip)
        }
        _uiState.update { it.copy(selectedClipId = id) }
    }

    fun toggleShaderEffect(type: GlShaderEffectType) {
        val clip = _uiState.value.selectedClip ?: return
        val exists = clip.shaderEffects.any { it.type == type }
        val status = if (exists) "إزالة فلتر ${type.labelAr}" else "تفعيل فلتر ${type.labelAr}"
        updateSelectedClip(status) { c ->
            val next = if (exists) {
                c.shaderEffects.filterNot { it.type == type }
            } else {
                c.shaderEffects + ShaderLayerConfig(type = type, intensity = 0.72f)
            }
            c.copy(shaderEffects = next)
        }
    }

    fun setShaderEffectIntensity(type: GlShaderEffectType, intensity: Float) {
        val clamped = intensity.coerceIn(0.05f, 1f)
        updateSelectedClip(null) { c ->
            c.copy(shaderEffects = c.shaderEffects.map { if (it.type == type) it.copy(intensity = clamped) else it })
        }
    }

    fun clearShaderEffects() {
        updateSelectedClip("تم مسح فلاتر Shaders") { it.copy(shaderEffects = emptyList()) }
    }

    // =========================================================================
    // Stage 6: Local Vision AI, Smart Reframe, Sync, Typography, Templates & SRT
    // =========================================================================

    fun scanFacesForAutoBlur() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "رصد الوجوه محلياً لحماية الخصوصية (ML Kit)...") }
            val result = MlKitVisionEngine.scanFacesForPrivacyBlur(appContext, clip)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    faceScanThumbnails = result.faceThumbnails
                )
            }
            if (result.tracks.isEmpty()) {
                _uiState.update { it.copy(statusMessage = "لم يتم رصد وجوه واضحة في هذا المقطع") }
            } else {
                updateSelectedClip("تم رصد ${result.tracks.size} وجه وتفعيل تغبيش الخصوصية") {
                    it.copy(faceBlurEnabled = true, faceTracks = result.tracks)
                }
            }
        }
    }

    fun toggleClipFaceBlur() {
        updateSelectedClip("تبديل تغبيش الوجوه التلقائي") {
            it.copy(faceBlurEnabled = !it.faceBlurEnabled)
        }
    }

    fun toggleFaceExclusion(faceId: Int) {
        updateSelectedClip("تحديث استثناءات تغبيش الوجوه") { clip ->
            clip.copy(
                faceTracks = clip.faceTracks.map { tr ->
                    if (tr.faceId == faceId) tr.copy(excludedFromBlur = !tr.excludedFromBlur) else tr
                }
            )
        }
    }

    fun pickBestSmilingFrames() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "تحليل الابتسامات والعيون لاختيار أفضل مصغّر...") }
            val candidates = MlKitVisionEngine.pickBestSmilingFrames(appContext, clip, maxCandidates = 5)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    smilingCandidates = candidates,
                    statusMessage = if (candidates.isEmpty()) {
                        "لم يتم العثور على وجوه مبتسمة في هذا المقطع"
                    } else "تم اختيار أفضل ${candidates.size} لقطات مبتسمة"
                )
            }
        }
    }

    fun insertSmilingFreezeFrame(candidate: SmilingFrameCandidate) {
        val clip = _uiState.value.selectedClip ?: return
        if (clip.isCompound || clip.isFreezeFrame) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "إدراج أفضل لقطة مبتسمة...") }
            val uri = EditorStage6Helper.captureFreezeImageUri(
                context = appContext,
                analyzerEngine = analyzerEngine,
                clipId = clip.id,
                sourceUri = clip.sourceUri,
                sourceMs = candidate.timestampMs
            )
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (uri != null) {
                mutateProject("تم إدراج اللقطة المبتسمة في الخط الزمني") { proj ->
                    TimelineEngine.insertFreezeFrame(
                        project = proj,
                        clipId = clip.id,
                        playheadTimelineMs = clip.timelineStartMs + (clip.effectiveDurationMs / 2L),
                        freezeDurationMs = 2_000L,
                        freezeImageUri = uri
                    )
                }
            }
        }
    }

    fun applySmartFaceReframe() {
        val clip = _uiState.value.selectedClip ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "إعادة التأطير الذكي بتتبع الوجه (16:9 ← 9:16)...") }
            val reframe = MlKitVisionEngine.computeSmartFaceReframe(appContext, clip)
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            mutateProject("تم تفعيل التأطير الذكي المتتبع للوجه 9:16") { proj ->
                val targetRatio = if (proj.aspectRatio == EditorAspectRatio.RATIO_16_9 || proj.aspectRatio == EditorAspectRatio.FREE) {
                    EditorAspectRatio.RATIO_9_16
                } else proj.aspectRatio
                proj.copy(
                    aspectRatio = targetRatio,
                    clips = proj.clips.map { if (it.id == clip.id) it.copy(smartReframe = reframe) else it }
                )
            }
        }
    }

    fun toggleSmartReframeEnabled() {
        updateSelectedClip("تبديل التأطير الذكي") { c ->
            c.copy(smartReframe = c.smartReframe.copy(enabled = !c.smartReframe.enabled))
        }
    }

    fun startObjectTrackPickMode(mode: ObjectAttachMode, overlayText: String) {
        _uiState.update {
            it.copy(
                isObjectTrackPickMode = true,
                isFreehandDrawMode = false,
                pendingObjectAttachMode = mode,
                pendingObjectOverlayText = overlayText.ifBlank { "عنصر متتبع" },
                statusMessage = "اضغط على الجسم المتحرك في المعاينة لبدء تتبعه"
            )
        }
    }

    fun cancelObjectTrackPickMode() {
        _uiState.update { it.copy(isObjectTrackPickMode = false) }
    }

    fun detectAndTrackObjectAt(normX: Float, normY: Float) {
        val clip = _uiState.value.selectedClip ?: return
        val mode = _uiState.value.pendingObjectAttachMode
        val label = _uiState.value.pendingObjectOverlayText
        _uiState.update { it.copy(isObjectTrackPickMode = false, isBusy = true, busyLabel = "تتبع الجسم المتحرك (ML Kit Object Tracking)...") }
        viewModelScope.launch {
            val attachment = MlKitVisionEngine.trackMovingObject(
                context = appContext,
                clip = clip,
                seedNormX = normX,
                seedNormY = normY,
                attachMode = mode,
                overlayText = label
            )
            _uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (attachment != null) {
                updateSelectedClip("تم ربط (${attachment.mode.labelAr}) بالجسم المتتبع") { c ->
                    c.copy(trackedObjects = c.trackedObjects + attachment)
                }
            } else {
                _uiState.update { it.copy(statusMessage = "لم يتم رصد جسم واضح عند هذه النقطة — حاول نقطة أخرى") }
            }
        }
    }

    fun removeTrackedObject(id: String) {
        updateSelectedClip("تم حذف التتبع") { c ->
            c.copy(trackedObjects = c.trackedObjects.filterNot { it.id == id })
        }
    }

    fun addManualBlurZone() {
        val clip = _uiState.value.selectedClip ?: return
        val localMs = (_uiState.value.playheadMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
        val zone = ManualBlurZone(
            id = UUID.randomUUID().toString().take(8),
            title = "منطقة طمس ${clip.manualBlurZones.size + 1}",
            keyframes = listOf(
                Keyframe(id = UUID.randomUUID().toString().take(8), timeOffsetMs = localMs, property = KeyframeProperty.POS_X, value = 0.5f, easing = EasingCurve.EASE_IN_OUT),
                Keyframe(id = UUID.randomUUID().toString().take(8), timeOffsetMs = localMs, property = KeyframeProperty.POS_Y, value = 0.5f, easing = EasingCurve.EASE_IN_OUT)
            )
        )
        updateSelectedClip("تمت إضافة منطقة تغبيش يدوية بالنقاط المفتاحية") { c ->
            c.copy(manualBlurZones = c.manualBlurZones + zone)
        }
    }

    fun addManualBlurKeyframe(zoneId: String, centerX: Float, centerY: Float, scale: Float) {
        val clip = _uiState.value.selectedClip ?: return
        val localMs = (_uiState.value.playheadMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
        updateSelectedClip("تم حفظ نقطة مفتاحية لمنطقة الطمس") { c ->
            c.copy(
                manualBlurZones = c.manualBlurZones.map { z ->
                    if (z.id == zoneId) {
                        val added = listOf(
                            Keyframe(UUID.randomUUID().toString().take(8), localMs, KeyframeProperty.POS_X, centerX.coerceIn(0.05f, 0.95f), EasingCurve.EASE_IN_OUT),
                            Keyframe(UUID.randomUUID().toString().take(8), localMs, KeyframeProperty.POS_Y, centerY.coerceIn(0.05f, 0.95f), EasingCurve.EASE_IN_OUT),
                            Keyframe(UUID.randomUUID().toString().take(8), localMs, KeyframeProperty.SCALE, scale.coerceIn(0.3f, 2.5f), EasingCurve.EASE_IN_OUT)
                        )
                        z.copy(keyframes = (z.keyframes + added).sortedBy { it.timeOffsetMs })
                    } else z
                }
            )
        }
    }

    fun removeManualBlurZone(zoneId: String) {
        updateSelectedClip("تم حذف منطقة الطمس") { c ->
            c.copy(manualBlurZones = c.manualBlurZones.filterNot { it.id == zoneId })
        }
    }

    fun toggleFreehandDrawMode() {
        _uiState.update {
            val next = !it.isFreehandDrawMode
            it.copy(
                isFreehandDrawMode = next,
                isObjectTrackPickMode = false,
                freehandPendingPoints = emptyList(),
                statusMessage = if (next) "ارسم مباشرة بإصبعك فوق شاشة المعاينة" else null
            )
        }
    }

    fun setFreehandDrawColor(colorArgb: Long) {
        _uiState.update { it.copy(freehandDrawColorArgb = colorArgb) }
    }

    fun appendFreehandPoint(normX: Float, normY: Float) {
        _uiState.update { st ->
            if (!st.isFreehandDrawMode) st
            else st.copy(freehandPendingPoints = st.freehandPendingPoints + NormalizedPathPoint(normX.coerceIn(0f, 1f), normY.coerceIn(0f, 1f)))
        }
    }

    fun finishFreehandStroke() {
        val pts = _uiState.value.freehandPendingPoints
        val color = _uiState.value.freehandDrawColorArgb
        _uiState.update { it.copy(freehandPendingPoints = emptyList(), isFreehandDrawMode = false) }
        if (pts.size < 2) return
        val start = _uiState.value.playheadMs
        val item = AnimatedPathOverlay(
            id = UUID.randomUUID().toString().take(8),
            title = "رسم حر",
            points = pts,
            colorArgb = color,
            strokeWidthPx = 8f,
            startMs = start,
            endMs = start + 4_500L,
            animateReveal = true
        )
        mutateProject("تمت إضافة الرسم الحر المتحرك") { it.copy(pathOverlays = it.pathOverlays + item) }
    }

    fun addAnimatedPresetPath(presetKey: String) {
        val item = EditorStage6Helper.buildPresetAnimatedPath(presetKey, _uiState.value.playheadMs)
        mutateProject("تمت إضافة ${item.title}") { it.copy(pathOverlays = it.pathOverlays + item) }
    }

    fun removePathOverlay(id: String) {
        mutateProject("تم حذف الرسم") { it.copy(pathOverlays = it.pathOverlays.filterNot { p -> p.id == id }) }
    }

    fun autoSyncAudioLayerWithClip() {
        val clip = _uiState.value.selectedClip ?: return
        val audio = _uiState.value.project.audioLayers.firstOrNull() ?: run {
            _uiState.update { it.copy(statusMessage = "أضف طبقة صوت خارجي (A1) أولاً للمزامنة") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "تحليل موجة PCM ومطابقة الصوت تلقائياً...") }
            val res = AudioSyncEngine.syncAudioTracks(
                context = appContext,
                referenceUri = clip.sourceUri,
                targetUri = audio.sourceUri,
                referenceTrimStartMs = clip.trimStartMs
            )
            _uiState.update { it.copy(isBusy = false, busyLabel = "", lastAudioSyncInfo = res) }
            if (res == null) {
                _uiState.update { it.copy(statusMessage = "تعذر استخراج الصوت من المقطع للمزامنة") }
            } else {
                val alignedStart = (clip.timelineStartMs + res.offsetMs).coerceAtLeast(0L)
                mutateProject("مزامنة الصوت: إزاحة ${res.offsetMs}ms (دقة ${(res.confidence * 100).toInt()}%)") { proj ->
                    proj.copy(
                        audioLayers = proj.audioLayers.map {
                            if (it.id == audio.id) it.copy(timelineStartMs = alignedStart) else it
                        }
                    )
                }
            }
        }
    }

    fun autoSyncSecondClipWithPrimary() {
        val clips = _uiState.value.project.clips
        if (clips.size < 2) {
            _uiState.update { it.copy(statusMessage = "أضف مقطعين كاميرا على الأقل للمزامنة") }
            return
        }
        val refClip = clips[0]
        val cam2 = clips[1]
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "مزامنة الكاميرا الثانية بالبصمة الصوتية...") }
            val res = AudioSyncEngine.syncAudioTracks(appContext, refClip.sourceUri, cam2.sourceUri, refClip.trimStartMs)
            _uiState.update { it.copy(isBusy = false, busyLabel = "", lastAudioSyncInfo = res) }
            if (res != null) {
                val trimShift = (-res.offsetMs).coerceIn(0L, (cam2.sourceDurationMs - 500L).coerceAtLeast(0L))
                mutateProject("تمت مزامنة الكاميرا #2 (إزاحة ${res.offsetMs}ms، ثقة ${(res.confidence * 100).toInt()}%)") { proj ->
                    TimelineEngine.trimClip(proj, cam2.id, trimShift, cam2.trimEndMs)
                }
            } else {
                _uiState.update { it.copy(statusMessage = "تعذر مزامنة الصوت بين الكاميرتين") }
            }
        }
    }

    fun addRichTextOverlay(
        text: String,
        font: EditorFontChoice,
        animation: TextAnimationStyle,
        colorArgb: Long,
        glowEnabled: Boolean,
        isVideoInsideTextMatte: Boolean
    ) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val start = _uiState.value.playheadMs
        val item = RichTextOverlay(
            id = UUID.randomUUID().toString().take(8),
            text = clean,
            font = font,
            animation = animation,
            colorArgb = colorArgb,
            glowEnabled = glowEnabled,
            posY = if (isVideoInsideTextMatte) 0.52f else 0.78f,
            fontSizeSp = if (isVideoInsideTextMatte) 52f else 36f,
            startMs = start,
            endMs = start + 4_500L,
            isVideoInsideTextMatte = isVideoInsideTextMatte
        )
        mutateProject(if (isVideoInsideTextMatte) "تمت إضافة قناع الفيديو داخل النص" else "تمت إضافة النص العربي") {
            it.copy(textOverlays = it.textOverlays + item)
        }
    }

    fun removeTextOverlay(id: String) {
        mutateProject("تم حذف النص") { it.copy(textOverlays = it.textOverlays.filterNot { t -> t.id == id }) }
    }

    fun addMotionTemplate(
        type: MotionTemplateType,
        primaryText: String,
        secondaryText: String,
        qrPayload: String = ""
    ) {
        val start = _uiState.value.playheadMs
        val item = MotionGraphicItem(
            id = UUID.randomUUID().toString().take(8),
            type = type,
            primaryText = primaryText.trim().ifBlank { type.labelAr },
            secondaryText = secondaryText.trim(),
            qrPayload = qrPayload.trim(),
            startMs = start,
            endMs = start + 4_500L,
            posX = if (type == MotionTemplateType.DYNAMIC_QR_CODE) 0.82f else 0.5f,
            posY = if (type == MotionTemplateType.DYNAMIC_QR_CODE) 0.25f else 0.80f
        )
        mutateProject("تمت إضافة قالب: ${type.labelAr}") { it.copy(motionGraphics = it.motionGraphics + item) }
    }

    fun removeMotionGraphic(id: String) {
        mutateProject("تم حذف القالب المتحرك") { it.copy(motionGraphics = it.motionGraphics.filterNot { g -> g.id == id }) }
    }

    fun addChapterAtPlayhead(title: String) {
        val clean = title.trim().ifBlank { "فصل ${_uiState.value.project.chapterMarkers.size + 1}" }
        val marker = ChapterMarker(
            id = UUID.randomUUID().toString().take(8),
            title = clean,
            startMs = _uiState.value.playheadMs
        )
        mutateProject("تمت إضافة فصل: $clean") { proj ->
            proj.copy(
                showChapterProgressBar = true,
                chapterMarkers = (proj.chapterMarkers + marker).sortedBy { it.startMs }
            )
        }
    }

    fun removeChapterMarker(id: String) {
        mutateProject("تم حذف الفصل") { it.copy(chapterMarkers = it.chapterMarkers.filterNot { ch -> ch.id == id }) }
    }

    fun toggleChapterProgressBar() {
        mutateProject("تبديل شريط تقدم الفصول داخل الفيديو") { it.copy(showChapterProgressBar = !it.showChapterProgressBar) }
    }

    fun getFormattedYouTubeChapters(): String =
        Stage6SubtitleEngine.formatYouTubeChapters(_uiState.value.project.chapterMarkers)

    fun updateStampWatermark(transform: (StampAndWatermarkConfig) -> StampAndWatermarkConfig) {
        mutateProject("تم تحديث العلامة المائية والختم الزمني") {
            it.copy(stampWatermark = transform(it.stampWatermark))
        }
    }

    fun importSrtUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val cues = EditorStage6Helper.readSrtCuesFromUri(appContext, uri)
            if (cues.isNullOrEmpty()) {
                _uiState.update { it.copy(statusMessage = "ملف الترجمة فارغ أو غير مدعوم") }
            } else {
                mutateProject("تم استيراد ${cues.size} سطر ترجمة") { proj ->
                    proj.copy(
                        subtitleCues = cues,
                        subtitleConfig = proj.subtitleConfig.copy(burnInEnabled = true)
                    )
                }
            }
        }
    }

    fun exportSrtToUri(uri: Uri?) {
        if (uri == null) return
        val cues = _uiState.value.project.subtitleCues
        viewModelScope.launch {
            val ok = EditorStage6Helper.writeSrtCuesToUri(appContext, uri, cues)
            _uiState.update {
                it.copy(statusMessage = if (ok) "تم تصدير ملف الترجمة .srt بنجاح" else "تعذر حفظ ملف .srt")
            }
        }
    }

    fun addSubtitleCue(text: String, durationMs: Long = 2_500L) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val cue = Stage6SubtitleEngine.newCue(_uiState.value.playheadMs, clean, durationMs)
        mutateProject("تمت إضافة سطر ترجمة") { proj ->
            proj.copy(
                subtitleCues = (proj.subtitleCues + cue).sortedBy { it.startMs },
                subtitleConfig = proj.subtitleConfig.copy(burnInEnabled = true)
            )
        }
    }

    fun updateSubtitleCue(cue: EditableSubtitleCue) {
        mutateProject(null) { proj ->
            proj.copy(subtitleCues = proj.subtitleCues.map { if (it.id == cue.id) cue else it }.sortedBy { it.startMs })
        }
    }

    fun deleteSubtitleCue(id: String) {
        mutateProject("تم حذف سطر الترجمة") { proj ->
            proj.copy(subtitleCues = proj.subtitleCues.filterNot { it.id == id })
        }
    }

    fun shiftAllSubtitles(deltaMs: Long) {
        mutateProject("إزاحة توقيت الترجمة (${deltaMs}ms)") { proj ->
            proj.copy(
                subtitleCues = proj.subtitleCues.map { cue ->
                    val ns = (cue.startMs + deltaMs).coerceAtLeast(0L)
                    val span = (cue.endMs - cue.startMs).coerceAtLeast(300L)
                    cue.copy(startMs = ns, endMs = ns + span)
                }
            )
        }
    }

    fun autoBreakSubtitleLines() {
        mutateProject("تم تقسيم السطور الطويلة تلقائياً") { proj ->
            proj.copy(subtitleCues = Stage6SubtitleEngine.autoBreakLongLines(proj.subtitleCues))
        }
    }

    fun fixSubtitleOverlaps() {
        mutateProject("تم إصلاح تداخل توقيت الترجمات") { proj ->
            proj.copy(subtitleCues = Stage6SubtitleEngine.fixOverlaps(proj.subtitleCues))
        }
    }

    fun updateSubtitleConfig(transform: (SubtitleConfig) -> SubtitleConfig) {
        mutateProject("تحديث مظهر الترجمة") { it.copy(subtitleConfig = transform(it.subtitleConfig)) }
    }

    fun setDictationListening(listening: Boolean, errorMsg: String? = null) {
        _uiState.update { st ->
            st.copy(
                isListeningDictation = listening,
                statusMessage = errorMsg ?: st.statusMessage
            )
        }
    }

    fun appendDictatedArabicSubtitle(spokenText: String) {
        addSubtitleCue(spokenText, durationMs = 3_000L)
        _uiState.update { it.copy(statusMessage = "تمت إضافة الترجمة بالإملاء الصوتي: $spokenText") }
    }

    override fun onCleared() {
        autoSaveJob?.cancel()
        exportJob?.cancel()
        _uiState.value.faceScanThumbnails.values.forEach { runCatching { it.recycle() } }
        _uiState.value.smilingCandidates.forEach { runCatching { it.thumbnail.recycle() } }
        previewPlayer.removeListener(playerListener)
        previewPlayer.release()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val mediaRepository: MediaRepository,
        private val studioRepository: StudioRepository,
        private val projectDraftDao: ProjectDraftDao,
        private val personalTemplateDao: PersonalTemplateDao,
        private val analyzerEngine: VideoAnalyzerEngine,
        private val editorEngine: Media3VideoEditorEngine,
        private val taskCenterManager: TaskCenterManager,
        private val thermalGuard: ThermalAndBatteryGuard? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditorViewModel(
                context = context,
                mediaRepository = mediaRepository,
                studioRepository = studioRepository,
                projectDraftDao = projectDraftDao,
                personalTemplateDao = personalTemplateDao,
                analyzerEngine = analyzerEngine,
                editorEngine = editorEngine,
                taskCenterManager = taskCenterManager,
                thermalGuard = thermalGuard
            ) as T
        }
    }
}
