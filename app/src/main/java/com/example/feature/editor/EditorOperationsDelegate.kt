package com.example.feature.editor

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.local.editor.RenderEstimator
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.local.editor.TimelineEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.EasingCurve
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorProjectState
import com.example.data.model.Keyframe
import com.example.data.model.KeyframeProperty
import com.example.data.model.ManualBlurZone
import com.example.data.model.ObjectAttachMode
import com.example.data.model.SmilingFrameCandidate
import com.example.data.repository.EditorMediaGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToLong

@OptIn(UnstableApi::class)
internal class EditorOperationsDelegate(
    private val editorGateway: EditorMediaGateway,
    private val analyzerEngine: VideoAnalyzerEngine,
    private val editorEngine: Media3VideoEditorEngine,
    private val visionDelegate: EditorVisionAndColorDelegate,
    private val projectDelegate: EditorProjectExportDelegate,
    private val uiState: MutableStateFlow<EditorUiState>,
    private val previewPlayer: ExoPlayer,
    private val scope: CoroutineScope,
    private val mutateProject: (String?, (EditorProjectState) -> EditorProjectState) -> Unit,
    private val updateSelectedClip: (String?, (EditorClip) -> EditorClip) -> Unit
) {
    private var lastPlaylistSignature: String = ""
    private var lastEffectsSignature: String = ""
    var previewSpans: List<Triple<String, Long, Long>> = emptyList()
        private set

    fun rebuildPreviewPlaylistIfNeeded(project: EditorProjectState) {
        val expanded = project.clips.flatMap {
            if (it.isCompound && it.compoundChildren.isNotEmpty()) it.compoundChildren else listOf(it)
        }
        val sig = expanded.joinToString("|") {
            "${it.id}:${if (project.useProxyEditing && it.proxyUri.isNotBlank()) it.proxyUri else it.sourceUri}:${it.trimStartMs}:${it.trimEndMs}:${it.isFreezeFrame}:${it.freezeImageUri}:${it.isProcedural}:${it.proceduralType}"
        }
        var cursor = 0L
        previewSpans = expanded.map { c -> Triple(c.id, cursor, c.effectiveDurationMs).also { cursor += c.effectiveDurationMs } }
        if (sig != lastPlaylistSignature) {
            lastPlaylistSignature = sig
            previewPlayer.setMediaItems(expanded.map { c ->
                val uri = when {
                    c.isProcedural -> editorEngine.ensureProceduralBlankUri()
                    c.isFreezeFrame && c.freezeImageUri.isNotBlank() -> c.freezeImageUri
                    project.useProxyEditing && c.proxyUri.isNotBlank() -> c.proxyUri
                    else -> c.sourceUri
                }
                MediaItem.Builder().setUri(Uri.parse(uri)).apply {
                    if (c.isFreezeFrame || c.isProcedural) setImageDurationMs(c.effectiveDurationMs)
                    else setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(c.trimStartMs.coerceAtLeast(0L))
                            .setEndPositionMs(c.trimEndMs.coerceAtLeast(c.trimStartMs + 250L))
                            .build()
                    )
                }.build()
            }, true)
            previewPlayer.prepare()
        }
        syncPreviewEffectsOnly()
    }

    fun syncPreviewEffectsOnly() {
        val st = uiState.value
        val clip = st.selectedClip
        val sig = listOf(
            clip?.id, clip?.rotationDegrees, clip?.flipHorizontal, clip?.flipVertical,
            clip?.cropLeft, clip?.cropTop, clip?.cropRight, clip?.cropBottom, clip?.cameraMotion,
            clip?.colorGrading, clip?.shaderEffects, clip?.transitionOut, clip?.keyframes,
            clip?.isProcedural, clip?.proceduralType, clip?.faceBlurEnabled, clip?.faceTracks,
            clip?.trackedObjects, clip?.manualBlurZones, clip?.smartReframe, st.project.aspectRatio,
            st.project.bpm, st.project.pipLayers, st.project.textOverlays, st.project.motionGraphics,
            st.project.chapterMarkers, st.project.showChapterProgressBar, st.project.pathOverlays,
            st.project.stampWatermark, st.project.subtitleCues, st.project.subtitleConfig,
            st.splitCompareEnabled, st.splitCompareX, st.zebraWarningEnabled
        ).joinToString(":")
        if (sig != lastEffectsSignature) {
            lastEffectsSignature = sig
            runCatching {
                previewPlayer.setVideoEffects(
                    editorEngine.buildPreviewVideoEffects(
                        clip = clip,
                        aspectRatio = st.project.aspectRatio,
                        bpm = st.project.bpm,
                        pipLayers = st.project.pipLayers,
                        splitCompareEnabled = st.splitCompareEnabled,
                        splitCompareX = st.splitCompareX,
                        zebraWarningEnabled = st.zebraWarningEnabled,
                        project = st.project
                    )
                )
            }
        }
        previewPlayer.playbackParameters = PlaybackParameters(clip?.speed?.coerceIn(0.25f, 4.0f) ?: 1.0f)
        previewPlayer.volume = if (clip?.isMuted == true) 0f else (clip?.volume ?: 1f)
    }

    fun loadFilmstripForClip(clip: EditorClip) {
        if (clip.isFreezeFrame || clip.isCompound || uiState.value.thumbnailsByClipId.containsKey(clip.id)) return
        scope.launch {
            val thumbs = analyzerEngine.extractFilmstripThumbnails(clip.sourceUri, clip.trimStartMs, clip.trimEndMs, 6)
            if (thumbs.isNotEmpty()) uiState.update { it.copy(thumbnailsByClipId = it.thumbnailsByClipId + (clip.id to thumbs)) }
        }
    }

    fun autoCropBlackBarsSelected() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "فحص الأشرطة السوداء للقص التلقائي...") }
            val crop = analyzerEngine.detectBlackBarsForAutoCrop(clip.sourceUri, clip.sourceDurationMs)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (crop.left > 0.01f || crop.top > 0.01f || crop.right < 0.99f || crop.bottom < 0.99f) {
                updateSelectedClip("تم قص الأشرطة السوداء تلقائياً") {
                    it.copy(cropLeft = crop.left, cropTop = crop.top, cropRight = crop.right, cropBottom = crop.bottom)
                }
            } else uiState.update { it.copy(statusMessage = "الفيديو خالٍ من الأشرطة السوداء الظاهرة") }
        }
    }

    fun analyzeSelectedScenesAndBlackFrames() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "تحليل تغير المشاهد والإطارات السوداء...") }
            val res = analyzerEngine.detectSceneCutsAndBlackFrozenFrames(clip.sourceUri, clip.sourceDurationMs)
            uiState.update {
                it.copy(
                    isBusy = false, busyLabel = "", sceneAnalysis = res,
                    statusMessage = "تم رصد ${res.sceneCutTimestampsMs.size} قطع مشهد و ${res.badSegments.size} مقاطع سوداء/متجمدة"
                )
            }
        }
    }

    fun autoSplitAtDetectedSceneCuts() {
        val clip = uiState.value.selectedClip ?: return
        val cuts = uiState.value.sceneAnalysis?.sceneCutTimestampsMs.orEmpty()
        if (cuts.isEmpty()) return
        mutateProject("تم تقسيم ${cuts.size} مشهد تلقائياً") { proj ->
            var upd = proj
            cuts.sortedDescending().forEach { cutMs ->
                upd.clips.firstOrNull { it.sourceUri == clip.sourceUri && cutMs in (it.trimStartMs + 250L)..(it.trimEndMs - 250L) }?.let { tc ->
                    val ratio = (cutMs - tc.trimStartMs).toDouble() / tc.sourceSpanMs.toDouble()
                    upd = TimelineEngine.splitClipAt(upd, tc.id, tc.timelineStartMs + (tc.effectiveDurationMs * ratio).roundToLong(), false)
                }
            }
            upd
        }
    }

    fun generate720pProxyForSelected() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "جاري توليد نسخة البروكسي 720p...") }
            val res = editorEngine.generate720pProxy(clip.sourceUri, clip.id)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            res.onSuccess { uri ->
                mutateProject("تفعيل البروكسي 720p للتحرير السلس") { p ->
                    p.copy(useProxyEditing = true, clips = p.clips.map { if (it.id == clip.id) it.copy(proxyUri = uri) else it })
                }
            }.onFailure { err -> uiState.update { it.copy(statusMessage = err.localizedMessage ?: "تعذر إنشاء البروكسي") } }
        }
    }

    fun scanFacesForAutoBlur() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "رصد الوجوه محلياً لحماية الخصوصية (ML Kit)...") }
            val result = visionDelegate.scanFacesForBlur(clip)
            uiState.update { it.copy(isBusy = false, busyLabel = "", faceScanThumbnails = result.faceThumbnails) }
            if (result.tracks.isEmpty()) uiState.update { it.copy(statusMessage = "لم يتم رصد وجوه واضحة في هذا المقطع") }
            else updateSelectedClip("تم رصد ${result.tracks.size} وجه وتفعيل تغبيش الخصوصية") { it.copy(faceBlurEnabled = true, faceTracks = result.tracks) }
        }
    }

    fun pickBestSmilingFrames() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "تحليل الابتسامات والعيون لاختيار أفضل مصغّر...") }
            val cands = visionDelegate.pickBestSmilingFrames(clip)
            uiState.update {
                it.copy(
                    isBusy = false, busyLabel = "", smilingCandidates = cands,
                    statusMessage = if (cands.isEmpty()) "لم يتم العثور على وجوه مبتسمة في هذا المقطع" else "تم اختيار أفضل ${cands.size} لقطات مبتسمة"
                )
            }
        }
    }

    fun insertSmilingFreezeFrame(cand: SmilingFrameCandidate) {
        val clip = uiState.value.selectedClip ?: return
        if (clip.isCompound || clip.isFreezeFrame) return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "إدراج أفضل لقطة مبتسمة...") }
            val next = visionDelegate.insertSmilingFreezeFrame(uiState.value.project, clip, cand)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (next != null) mutateProject("تم إدراج اللقطة المبتسمة في الخط الزمني") { next }
        }
    }

    fun applySmartFaceReframe() {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "إعادة التأطير الذكي بتتبع الوجه (16:9 ← 9:16)...") }
            val reframe = visionDelegate.computeSmartFaceReframe(clip)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            mutateProject("تم تفعيل التأطير الذكي المتتبع للوجه 9:16") { p ->
                val ratio = if (p.aspectRatio == EditorAspectRatio.RATIO_16_9 || p.aspectRatio == EditorAspectRatio.FREE) EditorAspectRatio.RATIO_9_16 else p.aspectRatio
                p.copy(aspectRatio = ratio, clips = p.clips.map { if (it.id == clip.id) it.copy(smartReframe = reframe) else it })
            }
        }
    }

    fun detectAndTrackObjectAt(nx: Float, ny: Float) {
        val clip = uiState.value.selectedClip ?: return
        val m = uiState.value.pendingObjectAttachMode
        val l = uiState.value.pendingObjectOverlayText
        uiState.update { it.copy(isObjectTrackPickMode = false, isBusy = true, busyLabel = "تتبع الجسم المتحرك (ML Kit Object Tracking)...") }
        scope.launch {
            val att = visionDelegate.trackMovingObject(clip, nx, ny, m, l)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (att != null) updateSelectedClip("تم ربط (${att.mode.labelAr}) بالجسم المتتبع") { it.copy(trackedObjects = it.trackedObjects + att) }
            else uiState.update { it.copy(statusMessage = "لم يتم رصد جسم واضح عند هذه النقطة — حاول نقطة أخرى") }
        }
    }

    fun autoSyncAudioLayerWithClip() {
        val clip = uiState.value.selectedClip ?: return
        val audio = uiState.value.project.audioLayers.firstOrNull() ?: run {
            uiState.update { it.copy(statusMessage = "أضف طبقة صوت خارجي (A1) أولاً للمزامنة") }
            return
        }
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "تحليل موجة PCM ومطابقة الصوت تلقائياً...") }
            val res = visionDelegate.syncAudioTracks(clip.sourceUri, audio.sourceUri, clip.trimStartMs)
            uiState.update { it.copy(isBusy = false, busyLabel = "", lastAudioSyncInfo = res) }
            if (res == null) uiState.update { it.copy(statusMessage = "تعذر استخراج الصوت من المقطع للمزامنة") }
            else mutateProject("مزامنة الصوت: إزاحة ${res.offsetMs}ms (دقة ${(res.confidence * 100).toInt()}%)") { p ->
                p.copy(audioLayers = p.audioLayers.map { if (it.id == audio.id) it.copy(timelineStartMs = (clip.timelineStartMs + res.offsetMs).coerceAtLeast(0L)) else it })
            }
        }
    }

    fun autoSyncSecondClipWithPrimary() {
        val clips = uiState.value.project.clips
        if (clips.size < 2) {
            uiState.update { it.copy(statusMessage = "أضف مقطعين كاميرا على الأقل للمزامنة") }
            return
        }
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "مزامنة الكاميرا الثانية بالبصمة الصوتية...") }
            val res = visionDelegate.syncAudioTracks(clips[0].sourceUri, clips[1].sourceUri, clips[0].trimStartMs)
            uiState.update { it.copy(isBusy = false, busyLabel = "", lastAudioSyncInfo = res) }
            if (res != null) mutateProject("تمت مزامنة الكاميرا #2 (إزاحة ${res.offsetMs}ms، ثقة ${(res.confidence * 100).toInt()}%)") {
                TimelineEngine.trimClip(it, clips[1].id, (-res.offsetMs).coerceIn(0L, (clips[1].sourceDurationMs - 500L).coerceAtLeast(0L)), clips[1].trimEndMs)
            } else uiState.update { it.copy(statusMessage = "تعذر مزامنة الصوت بين الكاميرتين") }
        }
    }

    fun applyReinhardColorMatch(refUri: Uri?) {
        val clip = uiState.value.selectedClip ?: return
        if (refUri == null) return
        scope.launch {
            uiState.update { it.copy(isBusy = true, busyLabel = "جاري مطابقة الألوان الإحصائية (Reinhard)...") }
            val merged = visionDelegate.computeReinhardMatch(clip, uiState.value.playheadMs, refUri)
            uiState.update { it.copy(isBusy = false, busyLabel = "") }
            if (merged != null) updateSelectedClip("تمت مطابقة ألوان الصورة المرجعية بنجاح") { it.copy(colorGrading = merged) }
            else uiState.update { it.copy(statusMessage = "تعذر تحليل إطار الفيديو أو الصورة المرجعية") }
        }
    }

    fun applyEyedropperWhiteBalanceAt(nx: Float, ny: Float) {
        val clip = uiState.value.selectedClip ?: return
        scope.launch {
            val corr = visionDelegate.computeWhiteBalanceAt(clip, uiState.value.playheadMs, nx, ny)
            uiState.update { it.copy(isEyedropperActive = false) }
            if (corr != null) updateSelectedClip("تم تصحيح توازن الأبيض بالقطّارة") { it.copy(colorGrading = it.colorGrading.copy(temperature = corr.first, tint = corr.second)) }
            else uiState.update { it.copy(statusMessage = "تعذر قراءة اللون من الإطار الحالي") }
        }
    }

    fun refreshLiveScopesAtPlayhead() {
        val clip = uiState.value.selectedClip ?: return
        val ph = uiState.value.playheadMs
        scope.launch { visionDelegate.computeScopes(clip, ph)?.let { d -> uiState.update { it.copy(liveScopes = d) } } }
    }
}
