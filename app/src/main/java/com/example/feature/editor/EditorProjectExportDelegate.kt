package com.example.feature.editor

import android.net.Uri
import com.example.data.local.db.PersonalTemplateDao
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.local.editor.TimelineEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.stage11.ThermalAndBatteryGuard
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.CameraMotionPreset
import com.example.data.model.ClipExportResult
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorJsonCodec
import com.example.data.model.EditorProjectState
import com.example.data.model.ExportGuardLevel
import com.example.data.model.TaskCategory
import com.example.data.repository.EditorMediaGateway
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlin.math.roundToLong

class EditorProjectExportDelegate(
    private val editorGateway: EditorMediaGateway,
    private val studioRepository: StudioRepository,
    private val projectDraftDao: ProjectDraftDao,
    private val personalTemplateDao: PersonalTemplateDao,
    private val analyzerEngine: VideoAnalyzerEngine,
    private val editorEngine: Media3VideoEditorEngine,
    private val taskCenterManager: TaskCenterManager,
    private val thermalGuard: ThermalAndBatteryGuard?
) {
    suspend fun loadInitialProject(projectId: Long, initialVideoUri: String): EditorProjectState? {
        if (projectId > 0L) {
            val draft = projectDraftDao.getById(projectId)
            if (draft != null) {
                val decoded = EditorJsonCodec.decodeProject(draft.timelineJson)
                if (decoded != null && decoded.clips.isNotEmpty()) {
                    return decoded.copy(projectId = draft.id, title = draft.title)
                } else if (draft.sourceUri.isNotBlank()) {
                    val clip = editorGateway.probeVideoClip(Uri.parse(draft.sourceUri))
                    return EditorProjectState(
                        projectId = draft.id,
                        title = draft.title,
                        aspectRatio = parseAspectRatio(draft.aspectRatio),
                        clips = listOf(clip)
                    )
                }
            }
        }
        if (initialVideoUri.isNotBlank()) {
            val clip = editorGateway.probeVideoClip(Uri.parse(initialVideoUri))
            return EditorProjectState(title = "مونتاج: ${clip.title.take(24)}", clips = listOf(clip))
        }
        return null
    }

    suspend fun addVideoUris(project: EditorProjectState, uris: List<Uri>): Pair<EditorProjectState, List<EditorClip>> {
        var current = project
        val newClips = mutableListOf<EditorClip>()
        uris.forEach { uri ->
            editorGateway.takePersistableReadPermission(uri)
            val probed = editorGateway.probeVideoClip(uri)
            current = TimelineEngine.addClipAtEnd(current, probed)
            newClips += probed
        }
        return current to newClips
    }

    suspend fun captureFreezeAndInsert(
        project: EditorProjectState,
        clip: EditorClip,
        playheadMs: Long,
        freezeDurationMs: Long
    ): EditorProjectState? {
        val localOffset = (playheadMs - clip.timelineStartMs).coerceIn(0L, clip.effectiveDurationMs)
        val sourceMs = clip.trimStartMs + (localOffset * clip.speed).roundToLong()
        val uri = editorGateway.captureFreezeImageUri(clip.id, clip.sourceUri, sourceMs) ?: return null
        return TimelineEngine.insertFreezeFrame(project, clip.id, playheadMs, freezeDurationMs, uri)
    }

    suspend fun exportLosslessFastTrim(clip: EditorClip): ClipExportResult {
        val settings = studioRepository.settings.first()
        val result = editorEngine.exportLosslessFastTrim(clip, clip.title.take(20), settings.saveFolderUri)
        studioRepository.logTask(
            type = "LOSSLESS_TRIM",
            title = "قص فوري بدون ترميز",
            detail = if (result.success) "تم حفظ ${result.outputName}" else (result.errorMessage ?: "فشل"),
            status = if (result.success) "SUCCESS" else "ERROR"
        )
        return result
    }

    suspend fun evaluateExportGuard(): Pair<Boolean, String?> {
        val settings = studioRepository.settings.first()
        val guard = thermalGuard?.evaluateExportSafety(
            thermalSafeGuardEnabled = settings.thermalSafeGuardEnabled,
            chargingOnlyMode = settings.heavyExportChargingOnly,
            isHeavyTask = true
        ) ?: return true to null
        if (!guard.allowed) return false to guard.messageAr
        val notice = if (guard.level == ExportGuardLevel.WARNING) guard.messageAr else null
        return true to notice
    }

    suspend fun exportFullComposition(
        project: EditorProjectState,
        onProgress: (Int, String) -> Unit
    ): ClipExportResult {
        val settings = studioRepository.settings.first()
        val taskId = "editor_export_${System.currentTimeMillis()}"
        taskCenterManager.startTask(taskId, "تصدير: ${project.title}", "تجهيز Media3 Transformer...", TaskCategory.CLIP_EXPORT, indeterminate = false)
        val result = editorEngine.exportProjectComposition(project, settings.saveFolderUri) { pct, label ->
            taskCenterManager.updateTask(taskId, pct / 100f, label)
            onProgress(pct, label)
        }
        taskCenterManager.finishTask(
            id = taskId,
            taskType = "EDITOR_EXPORT",
            title = "تصدير ${project.title}",
            detail = if (result.success) "تم التصدير إلى ${result.outputName}" else (result.errorMessage ?: "فشل التصدير"),
            success = result.success
        )
        return result
    }

    suspend fun savePersonalTemplate(state: EditorUiState, cleanName: String, category: String) {
        val st = state.project
        val clip = state.selectedClip
        val payload = EditorTemplatePayload(
            aspectRatio = st.aspectRatio,
            targetFps = st.targetFps,
            hdrToSdr = st.hdrToSdr,
            bpm = st.bpm,
            speed = clip?.speed ?: 1.0f,
            cameraMotion = clip?.cameraMotion ?: CameraMotionPreset.NONE,
            eisSmoothingStrength = clip?.eisSmoothingStrength ?: 0f
        )
        personalTemplateDao.insert(
            PersonalTemplateEntity(
                name = cleanName,
                category = category,
                targetCodec = "H.264",
                targetResolution = st.aspectRatio.labelAr,
                targetFps = st.targetFps,
                configJson = EditorJsonCodec.json.encodeToString(payload)
            )
        )
    }

    fun applyTemplatePayload(project: EditorProjectState, template: PersonalTemplateEntity): EditorProjectState? {
        val payload = runCatching {
            EditorJsonCodec.json.decodeFromString<EditorTemplatePayload>(template.configJson)
        }.getOrNull() ?: return null
        return project.copy(
            aspectRatio = payload.aspectRatio,
            targetFps = payload.targetFps,
            hdrToSdr = payload.hdrToSdr,
            bpm = payload.bpm,
            clips = project.clips.map {
                it.copy(speed = payload.speed, cameraMotion = payload.cameraMotion, eisSmoothingStrength = payload.eisSmoothingStrength)
            }
        )
    }

    suspend fun exportPortableBundle(project: EditorProjectState, uri: Uri): Boolean =
        editorGateway.writeUtf8Text(uri, EditorJsonCodec.encodePortableBundle(project))

    suspend fun importPortableBundle(uri: Uri): EditorProjectState? =
        editorGateway.readUtf8Text(uri)?.let { EditorJsonCodec.decodePortableBundle(it)?.project }

    suspend fun persistProjectToRoom(project: EditorProjectState): Long = projectDraftDao.insert(
        ProjectDraftEntity(
            id = project.projectId,
            title = project.title,
            sourceUri = project.clips.firstOrNull()?.sourceUri.orEmpty(),
            aspectRatio = project.aspectRatio.labelAr.substringBefore(" "),
            durationMs = project.totalTimelineDurationMs,
            timelineJson = EditorJsonCodec.encodeProject(project),
            status = "DRAFT",
            updatedAt = System.currentTimeMillis()
        )
    )

    private fun parseAspectRatio(raw: String): EditorAspectRatio = when {
        raw.contains("9:16") -> EditorAspectRatio.RATIO_9_16
        raw.contains("1:1") -> EditorAspectRatio.RATIO_1_1
        raw.contains("4:5") -> EditorAspectRatio.RATIO_4_5
        raw.contains("2.35") -> EditorAspectRatio.RATIO_2_35_1
        else -> EditorAspectRatio.RATIO_16_9
    }
}
