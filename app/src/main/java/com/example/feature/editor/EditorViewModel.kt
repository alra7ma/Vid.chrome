package com.example.feature.editor

import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.PersonalTemplateDao
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.editor.EditorHistoryManager
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.local.editor.RenderEstimator
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.editor.TimelineEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.stage11.ThermalAndBatteryGuard
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.CameraMotionPreset
import com.example.data.model.ColorGradingConfig
import com.example.data.model.EasingCurve
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorFontChoice
import com.example.data.model.EditorOverlayLayer
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.GlShaderEffectType
import com.example.data.model.KeyframeProperty
import com.example.data.model.MotionTemplateType
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.ObjectAttachMode
import com.example.data.model.PerspectiveWarpCorners
import com.example.data.model.ProceduralGeneratorType
import com.example.data.model.SafeZoneOverlayMode
import com.example.data.model.ShaderLayerConfig
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.SpeedRampPreset
import com.example.data.model.StampAndWatermarkConfig
import com.example.data.model.SubtitleConfig
import com.example.data.model.TextAnimationStyle
import com.example.data.model.TimelineEditMode
import com.example.data.model.TransitionType
import com.example.data.model.VideoItem
import com.example.data.repository.EditorMediaGateway
import com.example.data.repository.MediaRepository
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(UnstableApi::class)
class EditorViewModel(
    mediaRepository: MediaRepository,
    studioRepository: StudioRepository,
    private val editorGateway: EditorMediaGateway,
    projectDraftDao: ProjectDraftDao,
    personalTemplateDao: PersonalTemplateDao,
    analyzerEngine: VideoAnalyzerEngine,
    private val editorEngine: Media3VideoEditorEngine,
    taskCenterManager: TaskCenterManager,
    thermalGuard: ThermalAndBatteryGuard? = null
) : ViewModel() {

    private val projectDelegate = EditorProjectExportDelegate(
        editorGateway, studioRepository, projectDraftDao, personalTemplateDao,
        analyzerEngine, editorEngine, taskCenterManager, thermalGuard
    )
    private val visionDelegate = EditorVisionAndColorDelegate(editorGateway)
    private val history = EditorHistoryManager(maxSteps = 40)

    private var autoSaveJob: Job? = null
    private var initializedKey: String = ""

    val previewPlayer: ExoPlayer = editorGateway.createPreviewPlayer()

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val opsDelegate = EditorOperationsDelegate(
        editorGateway, analyzerEngine, editorEngine, visionDelegate, projectDelegate,
        _uiState, previewPlayer, viewModelScope, ::mutateProject, ::updateSelectedClip
    )
    private val overlayExportDelegate = EditorOverlayAndExportDelegate(
        editorGateway, projectDelegate, visionDelegate, _uiState, viewModelScope,
        ::mutateProject, ::updateSelectedClip, opsDelegate::loadFilmstripForClip
    )

    val savedTemplates: StateFlow<List<PersonalTemplateEntity>> = personalTemplateDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val libraryVideos: StateFlow<List<VideoItem>> = mediaRepository.indexedVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { _uiState.update { it.copy(isPlaying = isPlaying) } }
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) { previewPlayer.pause(); _uiState.update { it.copy(isPlaying = false) } }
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
            val loaded = projectDelegate.loadInitialProject(projectId, initialVideoUri) ?: return@launch
            applyNewProject(loaded, recordHistory = false)
            loaded.clips.forEach { opsDelegate.loadFilmstripForClip(it) }
        }
    }

    fun addVideoUris(uris: List<Uri>) = overlayExportDelegate.addVideoUris(uris)

    fun addLibraryVideo(video: VideoItem) = addVideoUris(listOf(Uri.parse(video.uriString)))

    fun addAudioLayerUri(uri: Uri?) = overlayExportDelegate.addAudioLayerUri(uri)

    fun addLinkedOverlayMarker(label: String) {
        val clip = _uiState.value.selectedClip ?: return
        val layer = EditorOverlayLayer(UUID.randomUUID().toString().take(8), label.trim().ifBlank { "نص توضيحي" }, clip.timelineStartMs, minOf(3_000L, clip.effectiveDurationMs), clip.id)
        mutateProject("إضافة طبقة مرتبطة بالمقطع") { it.copy(overlayLayers = it.overlayLayers + layer) }
    }

    fun selectClip(clipId: String) {
        val clip = _uiState.value.project.clips.firstOrNull { it.id == clipId } ?: return
        _uiState.update { it.copy(selectedClipId = clipId, sceneAnalysis = null) }
        seekToTimelineMs(clip.timelineStartMs)
        opsDelegate.syncPreviewEffectsOnly()
    }

    fun toggleMultiSelectClip(clipId: String) = _uiState.update { st ->
        val next = st.multiSelectedClipIds.toMutableSet(); if (!next.add(clipId)) next.remove(clipId)
        st.copy(multiSelectedClipIds = next)
    }

    fun setActiveTab(tab: EditorToolTab) = _uiState.update { it.copy(activeTab = tab) }
    fun setTimelineZoom(pxPerSec: Float) = _uiState.update { it.copy(timelinePxPerSec = pxPerSec.coerceIn(24f, 180f)) }

    fun togglePlayPause() {
        if (_uiState.value.project.clips.isEmpty()) return
        if (previewPlayer.isPlaying) previewPlayer.pause() else {
            if (previewPlayer.playbackState == Player.STATE_ENDED) previewPlayer.seekTo(0, 0L)
            previewPlayer.play()
        }
    }

    fun seekToTimelineMs(timelineMs: Long) {
        val total = _uiState.value.project.totalTimelineDurationMs.coerceAtLeast(1L)
        val target = timelineMs.coerceIn(0L, total)
        val snapped = if (_uiState.value.beatSnapEnabled && !previewPlayer.isPlaying) {
            TimelineEngine.snapToBeatGrid(target, _uiState.value.project.bpm, _uiState.value.project.beatOffsetMs, 90L)
        } else target
        _uiState.update { it.copy(playheadMs = snapped) }
        val spans = opsDelegate.previewSpans
        val idx = spans.indexOfFirst { (_, start, dur) -> snapped in start..(start + dur) }
        if (idx >= 0) runCatching { previewPlayer.seekTo(idx, (snapped - spans[idx].second).coerceAtLeast(0L)) }
        if (_uiState.value.showVideoScopes && !previewPlayer.isPlaying) opsDelegate.refreshLiveScopesAtPlayhead()
    }

    fun undo() { history.undo(_uiState.value.project)?.let { applyNewProject(it, false, "تم التراجع") } }
    fun redo() { history.redo(_uiState.value.project)?.let { applyNewProject(it, false, "تمت الإعادة") } }
    fun toggleEditMode() {
        val next = if (_uiState.value.project.editMode == TimelineEditMode.RIPPLE) TimelineEditMode.OVERWRITE else TimelineEditMode.RIPPLE
        mutateProject("وضع الخط الزمني: ${next.labelAr}") { it.copy(editMode = next) }
    }
    fun toggleBeatSnap() = _uiState.update { it.copy(beatSnapEnabled = !it.beatSnapEnabled) }
    fun setBpm(bpm: Int) = mutateProject("ضبط الإيقاع $bpm BPM") { it.copy(bpm = bpm.coerceIn(40, 240)) }
    fun cycleSafeZoneMode() = _uiState.update { st ->
        val entries = SafeZoneOverlayMode.entries
        val next = entries[(entries.indexOf(st.safeZoneMode) + 1) % entries.size]
        st.copy(safeZoneMode = next, statusMessage = "شبكة المعاينة: ${next.labelAr}")
    }

    fun trimSelectedClip(start: Long, end: Long) { val id = _uiState.value.selectedClip?.id ?: return; mutateProject("تم تحديث حدود القص") { TimelineEngine.trimClip(it, id, start, end) } }
    fun splitSelectedClipAtPlayhead() { val id = _uiState.value.selectedClip?.id ?: return; mutateProject("تم تقسيم المقطع عند المؤشر") { TimelineEngine.splitClipAt(it, id, _uiState.value.playheadMs, _uiState.value.beatSnapEnabled) } }
    fun deleteSelectedClip() { val id = _uiState.value.selectedClip?.id ?: return; mutateProject("تم حذف المقطع") { TimelineEngine.deleteClip(it, id) } }
    fun deleteMiddleRangeOfSelected(s: Long, e: Long) { val id = _uiState.value.selectedClip?.id ?: return; mutateProject("تم قص الجزء الأوسط") { TimelineEngine.deleteMiddleRange(it, id, s, e) } }
    fun autoCutSelected(useBeat: Boolean, intervalMs: Long = 2_000L) { val id = _uiState.value.selectedClip?.id ?: return; mutateProject(if (useBeat) "تم التقطيع التلقائي على الإيقاع" else "تم التقطيع الزمني") { TimelineEngine.autoCutByBeatOrInterval(it, id, useBeat, intervalMs) } }
    fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2_000L) = overlayExportDelegate.insertFreezeFrameAtPlayhead(freezeDurationMs)
    fun moveSelectedClip(earlier: Boolean) { val id = _uiState.value.selectedClip?.id ?: return; mutateProject("تم إعادة ترتيب المقطع") { TimelineEngine.moveClipOrder(it, id, earlier) } }

    fun createCompoundClipFromSelectionOrAll() {
        val targets = if (_uiState.value.multiSelectedClipIds.size >= 2) _uiState.value.multiSelectedClipIds.toList() else _uiState.value.project.clips.take(2).map { it.id }
        if (targets.size < 2) { _uiState.update { it.copy(statusMessage = "اختر مقطعين على الأقل لتكوين مقطع مركب") }; return }
        mutateProject("تم دمج المقاطع في Compound Clip") { TimelineEngine.createCompoundClip(it, targets) }
        _uiState.update { it.copy(multiSelectedClipIds = emptySet()) }
    }
    fun expandSelectedCompoundClip() { val c = _uiState.value.selectedClip ?: return; if (c.isCompound) mutateProject("تم فك المقطع المركب") { TimelineEngine.expandCompoundClip(it, c.id) } }
    fun copySelectedClipAttributes() = _uiState.value.selectedClip?.let { c -> _uiState.update { it.copy(copiedAttributes = TimelineEngine.copyAttributes(c), statusMessage = "تم نسخ خصائص المقطع") } }
    fun pasteAttributesToSelected() { val c = _uiState.value.selectedClip ?: return; val a = _uiState.value.copiedAttributes ?: return; mutateProject("تم لصق الخصائص على المقطع") { TimelineEngine.pasteAttributes(it, c.id, a) } }

    fun updateSelectedClipSpeed(speed: Float) = updateSelectedClip("تعديل السرعة إلى ${String.format(Locale.US, "%.2fx", speed)}") { it.copy(speed = speed.coerceIn(0.25f, 8.0f)) }
    fun toggleFrameBlendingSlowMo() = updateSelectedClip("تبديل سلاسة الإطارات") { it.copy(frameBlendingSlowMo = !it.frameBlendingSlowMo) }
    fun setSpeedRampPreset(preset: SpeedRampPreset) = updateSelectedClip("تدرج السرعة: ${preset.labelAr}") { it.copy(speedRampPreset = preset) }
    fun toggleReverseSelected() = updateSelectedClip("تبديل عكس المقطع") { it.copy(isReversed = !it.isReversed, isBoomerang = false) }
    fun toggleBoomerangSelected() = updateSelectedClip("تبديل وضع Boomerang") { it.copy(isBoomerang = !it.isBoomerang, isReversed = false) }
    fun rotateSelectedClip90() = updateSelectedClip("تدوير 90°") { it.copy(rotationDegrees = (it.rotationDegrees + 90f) % 360f) }
    fun toggleFlipHorizontal() = updateSelectedClip("قلب أفقي") { it.copy(flipHorizontal = !it.flipHorizontal) }
    fun toggleFlipVertical() = updateSelectedClip("قلب عمودي") { it.copy(flipVertical = !it.flipVertical) }
    fun toggleMuteSelected() = updateSelectedClip("كتم/إلغاء كتم الصوت") { it.copy(isMuted = !it.isMuted) }
    fun setSelectedCameraMotion(p: CameraMotionPreset) = updateSelectedClip("حركة الكاميرا: ${p.labelAr}") { it.copy(cameraMotion = p) }
    fun setSelectedEisStrength(s: Float) = updateSelectedClip("تثبيت الاهتزاز ${(s * 100).toInt()}%") { it.copy(eisSmoothingStrength = s.coerceIn(0f, 1f)) }
    fun setAspectRatio(r: EditorAspectRatio) = mutateProject("نسبة العرض: ${r.labelAr}") { it.copy(aspectRatio = r) }
    fun setTargetFps(fps: Int) = mutateProject("معدل الإطارات ${fps}fps") { it.copy(targetFps = fps) }
    fun toggleHdrToSdr() = mutateProject("تبديل تحويل HDR → SDR") { it.copy(hdrToSdr = !it.hdrToSdr) }

    fun autoCropBlackBarsSelected() = opsDelegate.autoCropBlackBarsSelected()
    fun resetClipCrop() = updateSelectedClip("إلغاء القص الحر") { it.copy(cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f) }
    fun analyzeSelectedScenesAndBlackFrames() = opsDelegate.analyzeSelectedScenesAndBlackFrames()
    fun applySuggestedCleanTrim() { val c = _uiState.value.selectedClip ?: return; val a = _uiState.value.sceneAnalysis ?: return; mutateProject("تم قص الإطارات السوداء/المتجمدة") { TimelineEngine.trimClip(it, c.id, a.suggestedActiveStartMs, a.suggestedActiveEndMs) } }
    fun autoSplitAtDetectedSceneCuts() = opsDelegate.autoSplitAtDetectedSceneCuts()
    fun generate720pProxyForSelected() = opsDelegate.generate720pProxyForSelected()
    fun toggleProxyEditing() = mutateProject("تبديل وضع البروكسي 720p") { it.copy(useProxyEditing = !it.useProxyEditing) }
    fun exportLosslessFastTrimSelected() = overlayExportDelegate.exportLosslessFastTrimSelected()
    fun exportFullProject() = overlayExportDelegate.exportFullProject()
    fun saveAsPersonalTemplate(name: String, category: String = "مونتاج شخصي") = overlayExportDelegate.saveAsPersonalTemplate(name, category)
    fun applyPersonalTemplate(template: PersonalTemplateEntity) = overlayExportDelegate.applyPersonalTemplate(template)
    fun exportPortableBundleToUri(uri: Uri?) = overlayExportDelegate.exportPortableBundleToUri(uri)
    fun importPortableBundleFromUri(uri: Uri?) = overlayExportDelegate.importPortableBundleFromUri(uri)
    fun renameProject(newTitle: String) { val clean = newTitle.trim(); if (clean.isNotBlank()) mutateProject("تم تغيير اسم المشروع") { it.copy(title = clean) } }
    fun saveProjectNow() { viewModelScope.launch { persistProjectToRoom(_uiState.value.project, silent = false) } }
    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    fun addKeyframe(property: KeyframeProperty, value: Float, easing: EasingCurve, applyToPip: Boolean) = overlayExportDelegate.addKeyframe(property, value, easing, applyToPip)
    fun removeKeyframe(kfId: String, fromPip: Boolean) = if (fromPip) updateSelectedPip("تم حذف النقطة المفتاحية") { it.copy(keyframes = it.keyframes.filterNot { k -> k.id == kfId }) } else updateSelectedClip("تم حذف النقطة المفتاحية") { it.copy(keyframes = it.keyframes.filterNot { k -> k.id == kfId }) }
    fun setSelectedClipTransition(t: TransitionType, d: Long) = updateSelectedClip("انتقال المقطع: ${t.labelAr}") { it.copy(transitionOut = it.transitionOut.copy(type = t, durationMs = d.coerceIn(250L, 2_500L))) }
    fun addPipLayerUri(uri: Uri?) = overlayExportDelegate.addPipLayerUri(uri)
    fun selectPipLayer(id: String) = _uiState.update { it.copy(selectedPipId = id) }
    fun deleteSelectedPip() { val t = _uiState.value.selectedPip ?: return; mutateProject("تم حذف طبقة PIP") { it.copy(pipLayers = it.pipLayers.filterNot { p -> p.id == t.id }) } }
    fun updateSelectedPip(status: String? = null, transform: (EditorPipLayer) -> EditorPipLayer) = overlayExportDelegate.updateSelectedPip(status, transform)
    fun toggleCornerWarpEdit() { val pip = _uiState.value.selectedPip ?: return; val next = !_uiState.value.isCornerWarpEditActive; if (next && !pip.perspectiveWarp.enabled) updateSelectedPip("تفعيل التشويه المنظوري 4 زوايا") { it.copy(perspectiveWarp = it.perspectiveWarp.copy(enabled = true)) }; _uiState.update { it.copy(isCornerWarpEditActive = next) } }
    fun updatePipWarpCorner(idx: Int, nx: Float, ny: Float) = overlayExportDelegate.updatePipWarpCorner(idx, nx, ny)
    fun resetPipPerspectiveCorners() { updateSelectedPip("إعادة ضبط التشويه المنظوري") { it.copy(perspectiveWarp = PerspectiveWarpCorners(enabled = false)) }; _uiState.update { it.copy(isCornerWarpEditActive = false) } }

    fun updateColorGrading(status: String? = null, transform: (ColorGradingConfig) -> ColorGradingConfig) = updateSelectedClip(status) { it.copy(colorGrading = transform(it.colorGrading)) }
    fun resetColorGrading() = updateSelectedClip("تمت إعادة ضبط ألوان المقطع") { it.copy(colorGrading = ColorGradingConfig()) }
    fun setLutPreset(id: String) = updateColorGrading(if (id.isBlank()) "إلغاء فلتر LUT" else "تطبيق LUT: $id") { it.copy(lutPresetId = id, customLutRaw = "", customLutName = "") }
    fun importCubeLutUri(uri: Uri?) = overlayExportDelegate.importCubeLutUri(uri)
    fun applyReinhardColorMatch(refUri: Uri?) = opsDelegate.applyReinhardColorMatch(refUri)
    fun toggleEyedropperMode() = _uiState.update { val n = !it.isEyedropperActive; it.copy(isEyedropperActive = n, statusMessage = if (n) "اضغط على أي منطقة بيضاء/رمادية في الفيديو لموازنة اللون الأبيض" else null) }
    fun applyEyedropperWhiteBalanceAt(nx: Float, ny: Float) = opsDelegate.applyEyedropperWhiteBalanceAt(nx, ny)
    fun toggleBeforeAfterSplit() { _uiState.update { val n = !it.splitCompareEnabled; it.copy(splitCompareEnabled = n, statusMessage = if (n) "مقارنة قبل/بعد مفعلة — اسحب الفاصل على المعاينة" else "تم إيقاف مقارنة قبل/بعد") }; opsDelegate.syncPreviewEffectsOnly() }
    fun setBeforeAfterSplitX(x: Float) { _uiState.update { it.copy(splitCompareX = x.coerceIn(0.08f, 0.92f)) }; opsDelegate.syncPreviewEffectsOnly() }
    fun toggleZebraWarning() { _uiState.update { val n = !it.zebraWarningEnabled; it.copy(zebraWarningEnabled = n, statusMessage = if (n) "تحذير البث الآمن Zebra مفعّل (أحمر: تشبع فائق، أزرق: ظل ساقط)" else "تم إيقاف تحذير Zebra") }; opsDelegate.syncPreviewEffectsOnly() }
    fun toggleVideoScopes() { val n = !_uiState.value.showVideoScopes; _uiState.update { it.copy(showVideoScopes = n) }; if (n) opsDelegate.refreshLiveScopesAtPlayhead() }

    fun addProceduralClip(type: ProceduralGeneratorType, durationMs: Long = 4_000L) {
        if (type == ProceduralGeneratorType.NONE) return
        val id = UUID.randomUUID().toString().take(8); val dur = durationMs.coerceIn(1_500L, 20_000L)
        val clip = EditorClip(id = id, title = type.labelAr, sourceUri = editorEngine.ensureProceduralBlankUri(), trimStartMs = 0L, trimEndMs = dur, sourceDurationMs = dur, width = 1920, height = 1080, isMuted = true, isProcedural = true, proceduralType = type)
        mutateProject("تمت إضافة خلفية مولّدة: ${type.labelAr}") { TimelineEngine.addClipAtEnd(it, clip) }; _uiState.update { it.copy(selectedClipId = id) }
    }
    fun toggleShaderEffect(type: GlShaderEffectType) { val clip = _uiState.value.selectedClip ?: return; val exists = clip.shaderEffects.any { it.type == type }; updateSelectedClip(if (exists) "إزالة فلتر ${type.labelAr}" else "تفعيل فلتر ${type.labelAr}") { c -> c.copy(shaderEffects = if (exists) c.shaderEffects.filterNot { it.type == type } else c.shaderEffects + ShaderLayerConfig(type, 0.72f)) } }
    fun setShaderEffectIntensity(t: GlShaderEffectType, v: Float) = updateSelectedClip(null) { c -> c.copy(shaderEffects = c.shaderEffects.map { if (it.type == t) it.copy(intensity = v.coerceIn(0.05f, 1f)) else it }) }
    fun clearShaderEffects() = updateSelectedClip("تم مسح فلاتر Shaders") { it.copy(shaderEffects = emptyList()) }

    fun scanFacesForAutoBlur() = opsDelegate.scanFacesForAutoBlur()
    fun toggleClipFaceBlur() = updateSelectedClip("تبديل تغبيش الوجوه التلقائي") { it.copy(faceBlurEnabled = !it.faceBlurEnabled) }
    fun toggleFaceExclusion(faceId: Int) = updateSelectedClip("تحديث استثناءات تغبيش الوجوه") { c -> c.copy(faceTracks = c.faceTracks.map { if (it.faceId == faceId) it.copy(excludedFromBlur = !it.excludedFromBlur) else it }) }
    fun pickBestSmilingFrames() = opsDelegate.pickBestSmilingFrames()
    fun insertSmilingFreezeFrame(cand: SmilingFrameCandidate) = opsDelegate.insertSmilingFreezeFrame(cand)
    fun applySmartFaceReframe() = opsDelegate.applySmartFaceReframe()
    fun toggleSmartReframeEnabled() = updateSelectedClip("تبديل التأطير الذكي") { it.copy(smartReframe = it.smartReframe.copy(enabled = !it.smartReframe.enabled)) }
    fun startObjectTrackPickMode(mode: ObjectAttachMode, text: String) = _uiState.update { it.copy(isObjectTrackPickMode = true, isFreehandDrawMode = false, pendingObjectAttachMode = mode, pendingObjectOverlayText = text.ifBlank { "عنصر متتبع" }, statusMessage = "اضغط على الجسم المتحرك في المعاينة لبدء تتبعه") }
    fun cancelObjectTrackPickMode() = _uiState.update { it.copy(isObjectTrackPickMode = false) }
    fun detectAndTrackObjectAt(nx: Float, ny: Float) = opsDelegate.detectAndTrackObjectAt(nx, ny)
    fun removeTrackedObject(id: String) = updateSelectedClip("تم حذف التتبع") { it.copy(trackedObjects = it.trackedObjects.filterNot { o -> o.id == id }) }
    fun addManualBlurZone() = overlayExportDelegate.addManualBlurZone()
    fun addManualBlurKeyframe(zId: String, cx: Float, cy: Float, sc: Float) = overlayExportDelegate.addManualBlurKeyframe(zId, cx, cy, sc)
    fun removeManualBlurZone(id: String) = updateSelectedClip("تم حذف منطقة الطمس") { it.copy(manualBlurZones = it.manualBlurZones.filterNot { z -> z.id == id }) }
    fun toggleFreehandDrawMode() = _uiState.update { val n = !it.isFreehandDrawMode; it.copy(isFreehandDrawMode = n, isObjectTrackPickMode = false, freehandPendingPoints = emptyList(), statusMessage = if (n) "ارسم مباشرة بإصبعك فوق شاشة المعاينة" else null) }
    fun setFreehandDrawColor(argb: Long) = _uiState.update { it.copy(freehandDrawColorArgb = argb) }
    fun appendFreehandPoint(nx: Float, ny: Float) = _uiState.update { if (!it.isFreehandDrawMode) it else it.copy(freehandPendingPoints = it.freehandPendingPoints + NormalizedPathPoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))) }
    fun finishFreehandStroke() = overlayExportDelegate.finishFreehandStroke()
    fun addAnimatedPresetPath(key: String) { val item = visionDelegate.buildPresetAnimatedPath(key, _uiState.value.playheadMs); mutateProject("تمت إضافة ${item.title}") { it.copy(pathOverlays = it.pathOverlays + item) } }
    fun removePathOverlay(id: String) = mutateProject("تم حذف الرسم") { it.copy(pathOverlays = it.pathOverlays.filterNot { p -> p.id == id }) }
    fun autoSyncAudioLayerWithClip() = opsDelegate.autoSyncAudioLayerWithClip()
    fun autoSyncSecondClipWithPrimary() = opsDelegate.autoSyncSecondClipWithPrimary()

    fun addRichTextOverlay(t: String, f: EditorFontChoice, a: TextAnimationStyle, c: Long, g: Boolean, m: Boolean) = overlayExportDelegate.addRichTextOverlay(t, f, a, c, g, m)
    fun removeTextOverlay(id: String) = mutateProject("تم حذف النص") { it.copy(textOverlays = it.textOverlays.filterNot { t -> t.id == id }) }
    fun addMotionTemplate(t: MotionTemplateType, p: String, s: String, qr: String = "") = overlayExportDelegate.addMotionTemplate(t, p, s, qr)
    fun removeMotionGraphic(id: String) = mutateProject("تم حذف القالب المتحرك") { it.copy(motionGraphics = it.motionGraphics.filterNot { g -> g.id == id }) }
    fun addChapterAtPlayhead(title: String) = overlayExportDelegate.addChapterAtPlayhead(title)
    fun removeChapterMarker(id: String) = mutateProject("تم حذف الفصل") { it.copy(chapterMarkers = it.chapterMarkers.filterNot { ch -> ch.id == id }) }
    fun toggleChapterProgressBar() = mutateProject("تبديل شريط تقدم الفصول داخل الفيديو") { it.copy(showChapterProgressBar = !it.showChapterProgressBar) }
    fun getFormattedYouTubeChapters(): String = Stage6SubtitleEngine.formatYouTubeChapters(_uiState.value.project.chapterMarkers)
    fun updateStampWatermark(transform: (StampAndWatermarkConfig) -> StampAndWatermarkConfig) = mutateProject("تم تحديث العلامة المائية والختم الزمني") { it.copy(stampWatermark = transform(it.stampWatermark)) }

    fun importSrtUri(uri: Uri?) = overlayExportDelegate.importSrtUri(uri)
    fun exportSrtToUri(uri: Uri?) = overlayExportDelegate.exportSrtToUri(uri)
    fun addSubtitleCue(t: String, dur: Long = 2_500L) = overlayExportDelegate.addSubtitleCue(t, dur)
    fun updateSubtitleCue(cue: EditableSubtitleCue) = mutateProject(null) { it.copy(subtitleCues = it.subtitleCues.map { c -> if (c.id == cue.id) cue else c }.sortedBy { c -> c.startMs }) }
    fun deleteSubtitleCue(id: String) = mutateProject("تم حذف سطر الترجمة") { it.copy(subtitleCues = it.subtitleCues.filterNot { c -> c.id == id }) }
    fun shiftAllSubtitles(d: Long) = overlayExportDelegate.shiftAllSubtitles(d)
    fun autoBreakSubtitleLines() = mutateProject("تم تقسيم السطور الطويلة تلقائياً") { it.copy(subtitleCues = Stage6SubtitleEngine.autoBreakLongLines(it.subtitleCues)) }
    fun fixSubtitleOverlaps() = mutateProject("تم إصلاح تداخل توقيت الترجمات") { it.copy(subtitleCues = Stage6SubtitleEngine.fixOverlaps(it.subtitleCues)) }
    fun updateSubtitleConfig(t: (SubtitleConfig) -> SubtitleConfig) = mutateProject("تحديث مظهر الترجمة") { it.copy(subtitleConfig = t(it.subtitleConfig)) }
    fun setDictationListening(l: Boolean, err: String? = null) = _uiState.update { it.copy(isListeningDictation = l, statusMessage = err ?: it.statusMessage) }
    fun appendDictatedArabicSubtitle(txt: String) { addSubtitleCue(txt, 3_000L); _uiState.update { it.copy(statusMessage = "تمت إضافة الترجمة بالإملاء الصوتي: $txt") } }

    private fun updateSelectedClip(status: String?, transform: (EditorClip) -> EditorClip) {
        val id = _uiState.value.selectedClip?.id ?: return
        mutateProject(status) { proj ->
            val upd = proj.clips.map { if (it.id == id) transform(it) else it }
            proj.copy(clips = if (proj.editMode == TimelineEditMode.RIPPLE) TimelineEngine.recomputeSequentialPositions(upd) else upd)
        }
    }

    private fun mutateProject(status: String? = null, mutator: (EditorProjectState) -> EditorProjectState) {
        val cur = _uiState.value.project; history.pushBeforeMutation(cur)
        applyNewProject(mutator(cur).copy(updatedAt = System.currentTimeMillis()), false, status)
    }

    private fun applyNewProject(next: EditorProjectState, recordHistory: Boolean = false, status: String? = null) {
        if (recordHistory) history.pushBeforeMutation(_uiState.value.project)
        val sel = _uiState.value.selectedClipId.takeIf { id -> next.clips.any { it.id == id } } ?: next.clips.firstOrNull()?.id
        val pip = _uiState.value.selectedPipId.takeIf { id -> next.pipLayers.any { it.id == id } } ?: next.pipLayers.firstOrNull()?.id
        _uiState.update { it.copy(project = next, selectedClipId = sel, selectedPipId = pip, canUndo = history.canUndo, canRedo = history.canRedo, fullExportEstimate = RenderEstimator.estimate(next, false), proxyEstimate = RenderEstimator.estimate(next, true), statusMessage = status ?: it.statusMessage) }
        opsDelegate.rebuildPreviewPlaylistIfNeeded(next); scheduleAutoSave(next); if (_uiState.value.showVideoScopes) opsDelegate.refreshLiveScopesAtPlayhead()
    }

    private fun startPlayheadTicker() = viewModelScope.launch {
        while (isActive) {
            val spans = opsDelegate.previewSpans
            if (previewPlayer.isPlaying && spans.isNotEmpty()) {
                spans.getOrNull(previewPlayer.currentMediaItemIndex)?.let { (_, start, _) ->
                    _uiState.update { it.copy(playheadMs = start + previewPlayer.currentPosition.coerceAtLeast(0L)) }
                }
            }
            delay(80L)
        }
    }

    private fun scheduleAutoSave(project: EditorProjectState) { autoSaveJob?.cancel(); autoSaveJob = viewModelScope.launch { delay(1_200L); persistProjectToRoom(project, true) } }
    private suspend fun persistProjectToRoom(project: EditorProjectState, silent: Boolean) {
        val id = projectDelegate.persistProjectToRoom(project)
        if (project.projectId == 0L || !silent) _uiState.update { st -> st.copy(project = st.project.copy(projectId = id), statusMessage = if (silent) st.statusMessage else "تم حفظ المشروع في Room") }
    }

    override fun onCleared() {
        autoSaveJob?.cancel(); overlayExportDelegate.cancelExport()
        _uiState.value.faceScanThumbnails.values.forEach { runCatching { it.recycle() } }
        _uiState.value.smilingCandidates.forEach { runCatching { it.thumbnail.recycle() } }
        previewPlayer.removeListener(playerListener); previewPlayer.release(); super.onCleared()
    }

    class Factory(
        private val mediaRepository: MediaRepository,
        private val studioRepository: StudioRepository,
        private val editorGateway: EditorMediaGateway,
        private val projectDraftDao: ProjectDraftDao,
        private val personalTemplateDao: PersonalTemplateDao,
        private val analyzerEngine: VideoAnalyzerEngine,
        private val editorEngine: Media3VideoEditorEngine,
        private val taskCenterManager: TaskCenterManager,
        private val thermalGuard: ThermalAndBatteryGuard? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = EditorViewModel(
            mediaRepository, studioRepository, editorGateway, projectDraftDao,
            personalTemplateDao, analyzerEngine, editorEngine, taskCenterManager, thermalGuard
        ) as T
    }
}
