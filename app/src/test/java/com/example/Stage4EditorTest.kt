package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.CameraMotionPreset
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorAudioLayer
import com.example.data.model.EditorClip
import com.example.data.local.editor.EditorHistoryManager
import com.example.data.model.EditorJsonCodec
import com.example.data.model.EditorOverlayLayer
import com.example.data.model.EditorProjectState
import com.example.data.local.editor.Media3VideoEditorEngine
import com.example.data.model.MotionOffsetSample
import com.example.data.local.editor.RenderEstimator
import com.example.data.model.SpeedRampPreset
import com.example.data.model.TimelineEditMode
import com.example.data.local.editor.TimelineEngine
import com.example.data.local.editor.VideoAnalyzerEngine
import com.example.data.local.db.PersonalTemplateEntity
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.VidyohatekDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage4EditorTest {

    private lateinit var context: Context
    private lateinit var database: VidyohatekDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun ripple_and_overwrite_modes_handle_linked_layers_and_subsequent_clips() {
        val c1 = EditorClip(id = "c1", title = "Clip 1", sourceUri = "file:///1.mp4", trimStartMs = 0L, trimEndMs = 4_000L, sourceDurationMs = 4_000L, timelineStartMs = 0L)
        val c2 = EditorClip(id = "c2", title = "Clip 2", sourceUri = "file:///2.mp4", trimStartMs = 0L, trimEndMs = 4_000L, sourceDurationMs = 4_000L, timelineStartMs = 4_000L)
        val overlay = EditorOverlayLayer(id = "ov1", label = "Label", timelineStartMs = 4_500L, durationMs = 1_500L, linkedClipId = "c2")
        val audio = EditorAudioLayer(id = "au1", title = "Music", sourceUri = "file:///m.mp3", timelineStartMs = 4_000L, durationMs = 5_000L)

        val rippleProject = EditorProjectState(
            editMode = TimelineEditMode.RIPPLE,
            clips = listOf(c1, c2),
            overlayLayers = listOf(overlay),
            audioLayers = listOf(audio)
        )

        // Delete c1 in Ripple mode: c2, overlay, and audio all shift earlier by 4000ms
        val afterRippleDelete = TimelineEngine.deleteClip(rippleProject, "c1")
        assertEquals(1, afterRippleDelete.clips.size)
        assertEquals(0L, afterRippleDelete.clips[0].timelineStartMs)
        assertEquals(500L, afterRippleDelete.overlayLayers[0].timelineStartMs)
        assertEquals(0L, afterRippleDelete.audioLayers[0].timelineStartMs)

        // Delete c1 in Overwrite mode: c2 stays at 4000ms and audio stays at 4000ms
        val overwriteProject = rippleProject.copy(editMode = TimelineEditMode.OVERWRITE)
        val afterOverwriteDelete = TimelineEngine.deleteClip(overwriteProject, "c1")
        assertEquals(1, afterOverwriteDelete.clips.size)
        assertEquals(4_000L, afterOverwriteDelete.clips[0].timelineStartMs)
        assertEquals(4_000L, afterOverwriteDelete.audioLayers[0].timelineStartMs)
    }

    @Test
    fun split_beat_snap_middle_cut_freeze_autocut_compound_and_copy_paste_work() {
        val c1 = EditorClip(
            id = "c1",
            title = "Intro",
            sourceUri = "file:///intro.mp4",
            trimStartMs = 0L,
            trimEndMs = 6_000L,
            sourceDurationMs = 6_000L,
            speed = 1.5f,
            cameraMotion = CameraMotionPreset.KEN_BURNS_ZOOM_IN,
            rotationDegrees = 90f
        )
        val c2 = EditorClip(
            id = "c2",
            title = "Main",
            sourceUri = "file:///main.mp4",
            trimStartMs = 0L,
            trimEndMs = 4_000L,
            sourceDurationMs = 4_000L,
            timelineStartMs = 4_000L
        )
        val base = EditorProjectState(bpm = 120, clips = listOf(c1, c2))

        // At 120 BPM, beat interval is 500ms; 1920ms snaps to 2000ms
        val snapped = TimelineEngine.snapToBeatGrid(1_920L, bpm = 120)
        assertEquals(2_000L, snapped)

        // Split c2 at timeline 5000ms
        val split = TimelineEngine.splitClipAt(base, "c2", splitTimelineMs = 5_000L, snapToBeat = true)
        assertEquals(3, split.clips.size)

        // Delete middle 1000..3000ms of c1
        val middleCut = TimelineEngine.deleteMiddleRange(base, "c1", 1_000L, 3_000L)
        assertEquals(3, middleCut.clips.size)
        assertEquals(1_000L, middleCut.clips[0].sourceSpanMs)
        assertEquals(3_000L, middleCut.clips[1].sourceSpanMs)

        // Insert Freeze Frame
        val frozen = TimelineEngine.insertFreezeFrame(base, "c2", 5_000L, 2_000L, "file:///freeze.png")
        assertTrue(frozen.clips.any { it.isFreezeFrame && it.effectiveDurationMs == 2_000L })

        // Auto-Beat cut on c2
        val autoBeat = TimelineEngine.autoCutByBeatOrInterval(base, "c2", useBeatInterval = true)
        assertTrue(autoBeat.clips.size > 4)

        // Compound clip create + expand
        val compounded = TimelineEngine.createCompoundClip(base, listOf("c1", "c2"))
        assertEquals(1, compounded.clips.size)
        assertTrue(compounded.clips[0].isCompound)
        val expanded = TimelineEngine.expandCompoundClip(compounded, compounded.clips[0].id)
        assertEquals(2, expanded.clips.size)

        // Copy / Paste attributes
        val attrs = TimelineEngine.copyAttributes(c1)
        val pasted = TimelineEngine.pasteAttributes(base, "c2", attrs)
        assertEquals(1.5f, pasted.clips[1].speed, 0.001f)
        assertEquals(90f, pasted.clips[1].rotationDegrees, 0.001f)
        assertEquals(CameraMotionPreset.KEN_BURNS_ZOOM_IN, pasted.clips[1].cameraMotion)
    }

    @Test
    fun history_manager_undo_redo_and_render_estimator_are_accurate() {
        val history = EditorHistoryManager()
        val s0 = EditorProjectState(title = "Step 0", aspectRatio = EditorAspectRatio.RATIO_16_9)
        val s1 = s0.copy(
            title = "Step 1",
            clips = listOf(EditorClip(id = "a", title = "A", sourceUri = "file:///a.mp4", trimEndMs = 10_000L, sourceDurationMs = 10_000L))
        )
        history.pushBeforeMutation(s0)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        val undone = history.undo(s1)
        assertEquals("Step 0", undone?.title)
        assertTrue(history.canRedo)

        val redone = history.redo(undone!!)
        assertEquals("Step 1", redone?.title)

        val fullEst = RenderEstimator.estimate(s1, isProxyPreview = false)
        val proxyEst = RenderEstimator.estimate(s1, isProxyPreview = true)
        assertEquals(10_000L, fullEst.estimatedDurationMs)
        assertTrue(fullEst.estimatedSizeBytes > proxyEst.estimatedSizeBytes)
    }

    @Test
    fun video_analyzer_detects_black_frozen_scene_cuts_and_eis_smoothing() {
        val blackFrame = IntArray(24 * 16) { 5 }
        val normalA = IntArray(24 * 16) { 90 }
        val normalB = IntArray(24 * 16) { 180 }

        val samples = listOf(
            0L to blackFrame,
            500L to normalA,
            1_000L to normalA.copyOf(), // frozen repeat
            1_500L to normalB          // sharp scene cut (diff = 90 > 38)
        )
        val result = VideoAnalyzerEngine.analyzeLumaSequence(samples, totalDurationMs = 2_000L)
        assertTrue(result.badSegments.any { it.reasonAr.contains("أسود") })
        assertTrue(result.badSegments.any { it.reasonAr.contains("متجمدة") })
        assertEquals(listOf(1_500L), result.sceneCutTimestampsMs)
        assertEquals(500L, result.suggestedActiveStartMs)

        // Software EIS smoothing reduces peak jitter amplitude
        val noisy = floatArrayOf(0f, 4f, -3f, 5f, -2f, 0f)
        val smoothed = VideoAnalyzerEngine.smoothMovingAverage(noisy, radius = 1)
        assertTrue(kotlin.math.abs(smoothed[1]) < kotlin.math.abs(noisy[1]))
        assertTrue(kotlin.math.abs(smoothed[3]) < kotlin.math.abs(noisy[3]))

        val eisCurve = listOf(
            MotionOffsetSample(0L, 0.0f, 0.0f),
            MotionOffsetSample(1_000_000L, 0.04f, -0.02f)
        )
        val (midX, midY) = Media3VideoEditorEngine.interpolateEisOffset(eisCurve, 500_000L)
        assertEquals(0.02f, midX, 0.001f)
        assertEquals(-0.01f, midY, 0.001f)

        assertTrue(Media3VideoEditorEngine.evaluateSpeedRampFactor(SpeedRampPreset.HERO_DIP, 1f, 0.5f) < 0.6f)
        assertTrue(Media3VideoEditorEngine.evaluateSpeedRampFactor(SpeedRampPreset.MONTAGE_BUILD, 1f, 0.9f) > 2.5f)
    }

    @Test
    fun portable_bundle_serialization_and_room_project_template_persistence_work() = runBlocking {
        val clip = EditorClip(id = "x1", title = "4K Clip", sourceUri = "content://media/1", trimEndMs = 8_000L, sourceDurationMs = 8_000L)
        val project = EditorProjectState(
            title = "مشروع تجريبي",
            aspectRatio = EditorAspectRatio.RATIO_9_16,
            targetFps = 60,
            hdrToSdr = true,
            bpm = 128,
            clips = listOf(clip)
        )
        val portableJson = EditorJsonCodec.encodePortableBundle(project)
        val decodedBundle = EditorJsonCodec.decodePortableBundle(portableJson)
        assertNotNull(decodedBundle)
        assertEquals("مشروع تجريبي", decodedBundle?.project?.title)
        assertEquals(EditorAspectRatio.RATIO_9_16, decodedBundle?.project?.aspectRatio)
        assertEquals(128, decodedBundle?.project?.bpm)

        val draftId = database.projectDraftDao().insert(
            ProjectDraftEntity(
                title = project.title,
                sourceUri = clip.sourceUri,
                aspectRatio = "9:16",
                durationMs = project.totalTimelineDurationMs,
                timelineJson = EditorJsonCodec.encodeProject(project)
            )
        )
        val loadedDraft = database.projectDraftDao().getById(draftId)
        assertNotNull(loadedDraft)
        assertEquals("مشروع تجريبي", loadedDraft?.title)

        database.personalTemplateDao().insert(
            PersonalTemplateEntity(
                name = "قالب الريلز 60fps",
                category = "سريع",
                targetCodec = "H.264",
                targetResolution = "9:16",
                targetFps = 60
            )
        )
        val templates = database.personalTemplateDao().observeAll().first()
        assertEquals(1, templates.size)
        assertEquals("قالب الريلز 60fps", templates[0].name)
    }
}
