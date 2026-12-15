package com.example.feature.editor

import android.net.Uri
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.editor.TimelineEngine
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.EasingCurve
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorClip
import com.example.data.model.EditorFontChoice
import com.example.data.model.EditorOverlayLayer
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.Keyframe
import com.example.data.model.KeyframeProperty
import com.example.data.model.ManualBlurZone
import com.example.data.model.MotionGraphicItem
import com.example.data.model.MotionTemplateType
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.PerspectiveWarpCorners
import com.example.data.model.RichTextOverlay
import com.example.data.model.SubtitleConfig
import com.example.data.model.TextAnimationStyle
import com.example.data.repository.EditorMediaGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

internal class EditorOverlayAndExportDelegate(
    private val editorGateway: EditorMediaGateway,
    private val projectDelegate: EditorProjectExportDelegate,
    private val visionDelegate: EditorVisionAndColorDelegate,
    private val uiState: MutableStateFlow<EditorUiState>,
    private val scope: CoroutineScope,
    private val mutateProject: (String?, (EditorProjectState) -> EditorProjectState) -> Unit,
    private val updateSelectedClip: (String?, (EditorClip) -> EditorClip) -> Unit,
    private val loadFilmstripForClip: (EditorClip) -> Unit
) {
    var exportJob: Job? = null
        private set

    fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long) {
        val clip = uiState.value.selectedClip ?: return
        if (clip.isFreezeFrame || clip.isCompound) return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "جاري التقاط إطار التجميد...") }
            val updated = projectDelegate.captureFreezeAndInsert(uiState.value.project, clip, uiState.value.playheadMs, freezeDurationMs)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (updated != null) mutateProject("تم إدراج تجميد لقطة") { updated }
            else uiState.update { it.copy(statusMessage = "تعذر استخراج إطار التجميد") }
        }
    }

    fun exportLosslessFastTrimSelected() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "قص فوري بدون إعادة ترميز (MediaMuxer)...") }
            val res = projectDelegate.exportLosslessFastTrim(clip)
            uiState.update {
                it.copy(
                    isBusy = false, busyLabel = "", lastExportedUri = res.outputUriString,
                    statusMessage = if (res.success) "تم القص السريع: ${res.outputName}" else res.errorMessage
                )
            }
        }
    }

    fun exportFullProject() {
        val project = uiState.value.project
        if (project.clips.isEmpty() || exportJob?.isActive == true) return
        exportJob = scope.launch {
            val (allowed, notice) = projectDelegate.evaluateExportGuard()
            if (!allowed) {
                uiState.update { it.copy(statusMessage = notice) }
                return@launch
            }
            uiState.update { it.copy(isBusy = true, busyLabel = "جاري التصيير...", exportProgressPercent = 0, statusMessage = notice ?: it.statusMessage) }
            val res = projectDelegate.exportFullComposition(project) { pct, lbl ->
                uiState.update { it.copy(exportProgressPercent = pct, busyLabel = lbl) }
            }
            uiState.update {
                it.copy(
                    isBusy = false, busyLabel = "", exportProgressPercent = 0, lastExportedUri = res.outputUriString,
                    statusMessage = if (res.success) "تم التصدير بنجاح: ${res.outputName}" else res.errorMessage
                )
            }
        }
    }

    fun saveAsPersonalTemplate(name: String, category: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        scope.launch {
            projectDelegate.savePersonalTemplate(uiState.value, clean, category)
            uiState.update { it.copy(statusMessage = "تم حفظ القالب: $clean") }
        }
    }

    fun applyPersonalTemplate(template: PersonalTemplateEntity) {
        projectDelegate.applyTemplatePayload(uiState.value.project, template)?.let { next ->
            mutateProject("تم تطبيق قالب: ${template.name}") { next }
        }
    }

    fun exportPortableBundleToUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val ok = projectDelegate.exportPortableBundle(uiState.value.project, uri)
            uiState.update {
                it.copy(statusMessage = if (ok) "تم تصدير حزمة المشروع المحمولة (.vhproj.json)" else "فشل تصدير الحزمة")
            }
        }
    }

    fun importPortableBundleFromUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val loaded = projectDelegate.importPortableBundle(uri)
            if (loaded != null) {
                mutateProject("تم استيراد حزمة: ${loaded.title}") { loaded }
                loaded.clips.forEach { loadFilmstripForClip(it) }
            } else uiState.update { it.copy(statusMessage = "ملف الحزمة غير صالح") }
        }
    }

    fun addPipLayerUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            editorGateway.takePersistableReadPermission(uri)
            val probed = editorGateway.probeVideoClip(uri)
            val id = UUID.randomUUID().toString().take(8)
            val pip = EditorPipLayer(
                id, probed.title, uri.toString(),
                uiState.value.playheadMs.coerceAtMost(uiState.value.project.totalTimelineDurationMs),
                probed.effectiveDurationMs.coerceAtLeast(1_500L)
            )
            mutateProject("تمت إضافة طبقة PIP: ${pip.title}") { it.copy(pipLayers = it.pipLayers + pip) }
            uiState.update { it.copy(selectedPipId = id) }
        }
    }

    fun updateSelectedPip(status: String? = null, transform: (EditorPipLayer) -> EditorPipLayer) {
        val id = uiState.value.selectedPip?.id ?: return
        mutateProject(status) { p -> p.copy(pipLayers = p.pipLayers.map { if (it.id == id) transform(it) else it }) }
    }

    fun updatePipWarpCorner(idx: Int, nx: Float, ny: Float) {
        val x = nx.coerceIn(-0.15f, 1.15f)
        val y = ny.coerceIn(-0.15f, 1.15f)
        updateSelectedPip(null) { pip ->
            val w = pip.perspectiveWarp.copy(enabled = true)
            pip.copy(
                perspectiveWarp = when (idx) {
                    0 -> w.copy(topLeftX = x, topLeftY = y)
                    1 -> w.copy(topRightX = x, topRightY = y)
                    2 -> w.copy(bottomLeftX = x, bottomLeftY = y)
                    else -> w.copy(bottomRightX = x, bottomRightY = y)
                }
            )
        }
    }

    fun addKeyframe(property: KeyframeProperty, value: Float, easing: EasingCurve, applyToPip: Boolean) {
        val playhead = uiState.value.playheadMs
        if (applyToPip) {
            val pip = uiState.value.selectedPip ?: return
            val kf = Keyframe(UUID.randomUUID().toString().take(8), (playhead - pip.timelineStartMs).coerceIn(0L, pip.durationMs), property, value, easing)
            updateSelectedPip("تمت إضافة نقطة مفتاحية للطبقة") { it.copy(keyframes = (it.keyframes + kf).sortedBy { k -> k.timeOffsetMs }) }
        } else {
            val clip = uiState.value.selectedClip ?: return
            val kf = Keyframe(UUID.randomUUID().toString().take(8), (playhead - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs), property, value, easing)
            updateSelectedClip("تمت إضافة نقطة مفتاحية للمقطع") { it.copy(keyframes = (it.keyframes + kf).sortedBy { k -> k.timeOffsetMs }) }
        }
    }

    fun importCubeLutUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val res = visionDelegate.importCubeLut(uri)
            if (res != null) {
                updateSelectedClip("تم استيراد 3D LUT: ${res.first.title} (${res.first.size}³)") {
                    it.copy(colorGrading = it.colorGrading.copy(lutPresetId = "", customLutName = res.first.title, customLutRaw = res.second, lutIntensity = 0.9f))
                }
            } else uiState.update { it.copy(statusMessage = "ملف .cube غير صالح أو غير مدعوم") }
        }
    }

    fun addManualBlurZone() {
        val c = uiState.value.selectedClip ?: return
        val ms = (uiState.value.playheadMs - c.timelineStartMs).coerceIn(0L, c.effectiveDurationMs)
        val z = ManualBlurZone(
            id = UUID.randomUUID().toString().take(8),
            title = "منطقة طمس ${c.manualBlurZones.size + 1}",
            keyframes = listOf(
                Keyframe(UUID.randomUUID().toString().take(8), ms, KeyframeProperty.POS_X, 0.5f, EasingCurve.EASE_IN_OUT),
                Keyframe(UUID.randomUUID().toString().take(8), ms, KeyframeProperty.POS_Y, 0.5f, EasingCurve.EASE_IN_OUT)
            )
        )
        updateSelectedClip("تمت إضافة منطقة تغبيش يدوية بالنقاط المفتاحية") { it.copy(manualBlurZones = it.manualBlurZones + z) }
    }

    fun addManualBlurKeyframe(zId: String, cx: Float, cy: Float, sc: Float) {
        val c = uiState.value.selectedClip ?: return
        val ms = (uiState.value.playheadMs - c.timelineStartMs).coerceIn(0L, c.effectiveDurationMs)
        updateSelectedClip("تم حفظ نقطة مفتاحية لمنطقة الطمس") { clip ->
            clip.copy(manualBlurZones = clip.manualBlurZones.map { z ->
                if (z.id == zId) z.copy(
                    keyframes = (z.keyframes + listOf(
                        Keyframe(UUID.randomUUID().toString().take(8), ms, KeyframeProperty.POS_X, cx.coerceIn(0.05f, 0.95f), EasingCurve.EASE_IN_OUT),
                        Keyframe(UUID.randomUUID().toString().take(8), ms, KeyframeProperty.POS_Y, cy.coerceIn(0.05f, 0.95f), EasingCurve.EASE_IN_OUT),
                        Keyframe(UUID.randomUUID().toString().take(8), ms, KeyframeProperty.SCALE, sc.coerceIn(0.3f, 2.5f), EasingCurve.EASE_IN_OUT)
                    )).sortedBy { it.timeOffsetMs }
                ) else z
            })
        }
    }

    fun finishFreehandStroke() {
        val pts = uiState.value.freehandPendingPoints
        val col = uiState.value.freehandDrawColorArgb
        uiState.update { it.copy(freehandPendingPoints = emptyList(), isFreehandDrawMode = false) }
        if (pts.size < 2) return
        val s = uiState.value.playheadMs
        mutateProject("تمت إضافة الرسم الحر المتحرك") {
            it.copy(pathOverlays = it.pathOverlays + AnimatedPathOverlay(UUID.randomUUID().toString().take(8), "رسم حر", pts, col, 8f, s, s + 4_500L, true))
        }
    }

    fun importSrtUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val cues = visionDelegate.readSrtCues(uri)
            if (cues.isNullOrEmpty()) uiState.update { it.copy(statusMessage = "ملف الترجمة فارغ أو غير مدعوم") }
            else mutateProject("تم استيراد ${cues.size} سطر ترجمة") {
                it.copy(subtitleCues = cues, subtitleConfig = it.subtitleConfig.copy(burnInEnabled = true))
            }
        }
    }

    fun exportSrtToUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val ok = visionDelegate.writeSrtCues(uri, uiState.value.project.subtitleCues)
            uiState.update { it.copy(statusMessage = if (ok) "تم تصدير ملف الترجمة .srt بنجاح" else "تعذر حفظ ملف .srt") }
        }
    }

    fun addRichTextOverlay(t: String, f: EditorFontChoice, a: TextAnimationStyle, c: Long, g: Boolean, m: Boolean) {
        val clean = t.trim(); if (clean.isBlank()) return
        val s = uiState.value.playheadMs
        mutateProject(if (m) "تمت إضافة قناع الفيديو داخل النص" else "تمت إضافة النص العربي") {
            it.copy(textOverlays = it.textOverlays + RichTextOverlay(
                id = UUID.randomUUID().toString().take(8),
                text = clean,
                font = f,
                animation = a,
                colorArgb = c,
                glowEnabled = g,
                posY = if (m) 0.52f else 0.78f,
                fontSizeSp = if (m) 52f else 36f,
                startMs = s,
                endMs = s + 4_500L,
                isVideoInsideTextMatte = m
            ))
        }
    }

    fun addMotionTemplate(t: MotionTemplateType, p: String, s: String, qr: String) {
        val st = uiState.value.playheadMs
        mutateProject("تمت إضافة قالب: ${t.labelAr}") {
            it.copy(motionGraphics = it.motionGraphics + MotionGraphicItem(
                UUID.randomUUID().toString().take(8), t, p.trim().ifBlank { t.labelAr },
                s.trim(), qr.trim(), startMs = st, endMs = st + 4_500L,
                posX = if (t == MotionTemplateType.DYNAMIC_QR_CODE) 0.82f else 0.5f,
                posY = if (t == MotionTemplateType.DYNAMIC_QR_CODE) 0.25f else 0.80f
            ))
        }
    }

    fun addChapterAtPlayhead(title: String) {
        val clean = title.trim().ifBlank { "فصل ${uiState.value.project.chapterMarkers.size + 1}" }
        mutateProject("تمت إضافة فصل: $clean") { p ->
            p.copy(
                showChapterProgressBar = true,
                chapterMarkers = (p.chapterMarkers + com.example.data.model.ChapterMarker(
                    UUID.randomUUID().toString().take(8), clean, uiState.value.playheadMs
                )).sortedBy { it.startMs }
            )
        }
    }

    fun addSubtitleCue(t: String, dur: Long) {
        val clean = t.trim(); if (clean.isBlank()) return
        mutateProject("تمت إضافة سطر ترجمة") {
            it.copy(
                subtitleCues = (it.subtitleCues + Stage6SubtitleEngine.newCue(uiState.value.playheadMs, clean, dur)).sortedBy { c -> c.startMs },
                subtitleConfig = it.subtitleConfig.copy(burnInEnabled = true)
            )
        }
    }

    fun shiftAllSubtitles(d: Long) = mutateProject("إزاحة توقيت الترجمة (${d}ms)") {
        it.copy(subtitleCues = it.subtitleCues.map { c ->
            val ns = (c.startMs + d).coerceAtLeast(0L)
            c.copy(startMs = ns, endMs = ns + (c.endMs - c.startMs).coerceAtLeast(300L))
        })
    }

    fun addVideoUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val (next, added) = projectDelegate.addVideoUris(uiState.value.project, uris)
            if (added.isNotEmpty()) {
                mutateProject("إضافة ${added.size} مقطع") { next }
                uiState.update { it.copy(selectedClipId = added.last().id) }
                added.forEach { loadFilmstripForClip(it) }
            }
        }
    }

    fun addAudioLayerUri(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val layer = editorGateway.probeAudioLayer(uri)
            mutateProject("إضافة طبقة صوتية: ${layer.title}") { proj ->
                proj.copy(audioLayers = proj.audioLayers + layer.copy(timelineStartMs = uiState.value.playheadMs.coerceAtMost(proj.totalTimelineDurationMs)))
            }
        }
    }

    fun cancelExport() { exportJob?.cancel() }
}
