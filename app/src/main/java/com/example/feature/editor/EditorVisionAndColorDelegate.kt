package com.example.feature.editor

import android.net.Uri
import com.example.data.local.editor.TimelineEngine
import com.example.data.model.AnimatedPathOverlay
import com.example.data.model.AudioSyncResult
import com.example.data.model.ColorGradingConfig
import com.example.data.model.CubeLut3D
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorClip
import com.example.data.model.EditorProjectState
import com.example.data.model.FaceScanResult
import com.example.data.model.ObjectAttachMode
import com.example.data.model.SmartReframeConfig
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.TrackedObjectAttachment
import com.example.data.model.VideoScopeData
import com.example.data.repository.EditorMediaGateway

class EditorVisionAndColorDelegate(
    private val editorGateway: EditorMediaGateway
) {
    suspend fun importCubeLut(uri: Uri): Pair<CubeLut3D, String>? =
        editorGateway.importCubeLut(uri)

    suspend fun computeReinhardMatch(
        clip: EditorClip,
        playheadMs: Long,
        refImageUri: Uri
    ): ColorGradingConfig? = editorGateway.computeReinhardMatchMerged(
        clip = clip,
        timelineMs = playheadMs,
        referenceImageUri = refImageUri,
        existingConfig = clip.colorGrading
    )

    suspend fun computeWhiteBalanceAt(
        clip: EditorClip,
        playheadMs: Long,
        normX: Float,
        normY: Float
    ): Pair<Float, Float>? = editorGateway.computeWhiteBalanceAtPoint(clip, playheadMs, normX, normY)

    suspend fun computeScopes(clip: EditorClip, playheadMs: Long): VideoScopeData? =
        editorGateway.computeScopesForClip(clip, playheadMs)

    suspend fun scanFacesForBlur(clip: EditorClip): FaceScanResult =
        editorGateway.scanFacesForPrivacyBlur(clip)

    suspend fun pickBestSmilingFrames(clip: EditorClip): List<SmilingFrameCandidate> =
        editorGateway.pickBestSmilingFrames(clip, maxCandidates = 5)

    suspend fun insertSmilingFreezeFrame(
        project: EditorProjectState,
        clip: EditorClip,
        candidate: SmilingFrameCandidate
    ): EditorProjectState? {
        val uri = editorGateway.captureFreezeImageUri(clip.id, clip.sourceUri, candidate.timestampMs) ?: return null
        return TimelineEngine.insertFreezeFrame(
            project = project,
            clipId = clip.id,
            playheadTimelineMs = clip.timelineStartMs + (clip.effectiveDurationMs / 2L),
            freezeDurationMs = 2_000L,
            freezeImageUri = uri
        )
    }

    suspend fun computeSmartFaceReframe(clip: EditorClip): SmartReframeConfig =
        editorGateway.computeSmartFaceReframe(clip)

    suspend fun trackMovingObject(
        clip: EditorClip,
        normX: Float,
        normY: Float,
        mode: ObjectAttachMode,
        overlayText: String
    ): TrackedObjectAttachment? = editorGateway.trackMovingObject(clip, normX, normY, mode, overlayText)

    fun buildPresetAnimatedPath(presetKey: String, startMs: Long): AnimatedPathOverlay =
        editorGateway.buildPresetAnimatedPath(presetKey, startMs)

    suspend fun syncAudioTracks(refUri: String, targetUri: String, refTrimStartMs: Long): AudioSyncResult? =
        editorGateway.syncAudioTracks(refUri, targetUri, refTrimStartMs)

    suspend fun readSrtCues(uri: Uri): List<EditableSubtitleCue>? =
        editorGateway.readSrtCuesFromUri(uri)

    suspend fun writeSrtCues(uri: Uri, cues: List<EditableSubtitleCue>): Boolean =
        editorGateway.writeSrtCuesToUri(uri, cues)
}
