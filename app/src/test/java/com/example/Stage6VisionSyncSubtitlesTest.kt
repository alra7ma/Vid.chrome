package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AnimatedPathOverlay
import com.example.data.local.editor.AudioSyncEngine
import com.example.data.model.ChapterMarker
import com.example.data.model.EditableSubtitleCue
import com.example.data.model.EditorClip
import com.example.data.model.EditorFontChoice
import com.example.data.model.EditorJsonCodec
import com.example.data.model.EditorProjectState
import com.example.data.model.FaceTrackGroup
import com.example.data.local.editor.GlslShaderCatalog
import com.example.data.model.ManualBlurZone
import com.example.data.local.editor.MlKitVisionEngine
import com.example.data.model.MotionGraphicItem
import com.example.data.model.MotionTemplateType
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.ObjectAttachMode
import com.example.data.model.RichTextOverlay
import com.example.data.model.SmartReframeConfig
import com.example.data.model.SmartReframePoint
import com.example.data.local.editor.Stage6OverlayRenderer
import com.example.data.local.editor.Stage6SubtitleEngine
import com.example.data.model.StampAndWatermarkConfig
import com.example.data.model.SubtitleConfig
import com.example.data.model.TextAnimationStyle
import com.example.data.model.TimelineEditMode
import com.example.data.local.editor.TimelineEngine
import com.example.data.model.TrackedBoxFrame
import com.example.data.model.TrackedObjectAttachment
import com.example.data.model.WatermarkMotionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.exp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Stage6VisionSyncSubtitlesTest {

    @Test
    fun audio_sync_engine_cross_correlation_recovers_positive_and_negative_lags() {
        val len = 200 // 2000ms at 10ms bins
        val ref = FloatArray(len) { idx ->
            val t = idx.toFloat()
            val p1 = exp(-((t - 60f) * (t - 60f)) / 18f)
            val p2 = 0.8f * exp(-((t - 125f) * (t - 125f)) / 12f)
            p1 + p2
        }

        // targetDelayed[k] = ref[k - 35] -> ref[k] matches targetDelayed[k + 35] -> lag = -35 (-350ms)
        val targetDelayed = FloatArray(len) { idx ->
            val srcIdx = idx - 35
            if (srcIdx in 0 until len) ref[srcIdx] else 0.01f
        }
        val resNeg = AudioSyncEngine.computeBestLagMs(ref, targetDelayed, binMs = 10L, maxShiftMs = 1_000L)
        assertEquals(-350L, resNeg.offsetMs)
        assertTrue(resNeg.confidence > 0.85f)

        // targetAdvanced[k] = ref[k + 24] -> ref[24 + k] matches targetAdvanced[k] -> lag = +24 (+240ms)
        val targetAdvanced = FloatArray(len) { idx ->
            val srcIdx = idx + 24
            if (srcIdx in 0 until len) ref[srcIdx] else 0.01f
        }
        val resPos = AudioSyncEngine.computeBestLagMs(ref, targetAdvanced, binMs = 10L, maxShiftMs = 1_000L)
        assertEquals(240L, resPos.offsetMs)
        assertTrue(resPos.confidence > 0.85f)
    }

    @Test
    fun subtitle_engine_srt_roundtrip_auto_break_overlap_fix_karaoke_and_youtube_chapters() {
        val rawCues = listOf(
            EditableSubtitleCue(
                id = "s2",
                startMs = 2_800L,
                endMs = 5_000L,
                text = "هذه جملة طويلة جداً باللغة العربية لاختبار تقسيم الأسطر تلقائياً"
            ),
            EditableSubtitleCue(
                id = "s1",
                startMs = 1_000L,
                endMs = 3_200L, // overlaps with s2 (2_800..5_000)
                text = "مرحباً بكم في تطبيق فيديوهاتك الاحترافي"
            )
        )

        val fixed = Stage6SubtitleEngine.fixOverlaps(rawCues, minGapMs = 50L, minDurationMs = 450L)
        assertEquals(2, fixed.size)
        assertEquals("s1", fixed[0].id)
        assertTrue("Expected gap >= 50ms between cues", fixed[1].startMs >= fixed[0].endMs + 50L)

        val broken = Stage6SubtitleEngine.autoBreakLongLines(fixed, maxCharsPerLine = 26)
        assertTrue(broken[1].text.contains("\n"))
        assertTrue(broken[1].text.lines().all { it.length <= 36 })

        val srt = Stage6SubtitleEngine.exportToSrt(broken)
        assertTrue(srt.contains("00:00:01,000 -->"))
        val reparsed = Stage6SubtitleEngine.parseRawSubtitles(srt)
        assertEquals(2, reparsed.size)
        assertEquals(broken[0].startMs, reparsed[0].startMs)

        val karaokeCue = EditableSubtitleCue("k", 1_000L, 4_000L, "أهلاً بكم جميعاً الآن")
        val wStart = Stage6SubtitleEngine.activeWordIndexForKaraoke(karaokeCue, 1_050L)
        val wMid = Stage6SubtitleEngine.activeWordIndexForKaraoke(karaokeCue, 2_600L)
        val wEnd = Stage6SubtitleEngine.activeWordIndexForKaraoke(karaokeCue, 3_950L)
        assertEquals(0, wStart)
        assertTrue(wMid > wStart)
        assertEquals(3, wEnd)

        val chaptersText = Stage6SubtitleEngine.formatYouTubeChapters(
            listOf(
                ChapterMarker("c2", "المونتاج الذكي", 65_000L),
                ChapterMarker("c3", "التصدير النهائي", 190_000L)
            )
        )
        assertTrue(chaptersText.startsWith("00:00 المقدمة"))
        assertTrue(chaptersText.contains("01:05 المونتاج الذكي"))
        assertTrue(chaptersText.contains("03:10 التصدير النهائي"))
    }

    @Test
    fun mlkit_vision_interpolation_and_smart_reframe_smoothing_work() {
        val frames = listOf(
            TrackedBoxFrame(0L, 0.1f, 0.2f, 0.3f, 0.4f),
            TrackedBoxFrame(1_000L, 0.5f, 0.4f, 0.7f, 0.6f)
        )
        val mid = MlKitVisionEngine.interpolateBoxAt(frames, 500L)
        assertNotNull(mid)
        assertEquals(0.3f, mid!!.left, 0.001f)
        assertEquals(0.5f, mid.right, 0.001f)

        val reframePts = listOf(
            SmartReframePoint(0L, 0.20f),
            SmartReframePoint(500L, 0.80f),
            SmartReframePoint(1_000L, 0.60f)
        )
        val smoothed = MlKitVisionEngine.smoothReframeTrajectory(reframePts)
        assertEquals(3, smoothed.size)
        assertTrue(smoothed[1].focalCenterX in 0.18f..0.82f)
        val interpX = MlKitVisionEngine.interpolateReframeX(reframePts, 500L)
        assertEquals(0.80f, interpX, 0.001f)
    }

    @Test
    fun stage6_overlay_renderer_generates_text_matte_qr_watermark_chapters_and_karaoke() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val renderer = Stage6OverlayRenderer(context)
        val overlayBmp = Bitmap.createBitmap(720, 405, Bitmap.Config.ARGB_8888)
        val matteBmp = Bitmap.createBitmap(720, 405, Bitmap.Config.ARGB_8888)

        val rendered = renderer.renderFrame(
            overlayBitmap = overlayBmp,
            matteBitmap = matteBmp,
            timelineMs = 1_500L,
            clipLocalMs = 1_500L,
            totalTimelineMs = 6_000L,
            fps = 30,
            trackedObjects = listOf(
                TrackedObjectAttachment(
                    id = "obj1",
                    label = "سيارة",
                    mode = ObjectAttachMode.ARROW,
                    overlayText = "هدف مهم",
                    frames = listOf(TrackedBoxFrame(0L, 0.3f, 0.3f, 0.5f, 0.5f))
                )
            ),
            textOverlays = listOf(
                RichTextOverlay(
                    id = "t1",
                    text = "فيديوهاتك",
                    font = EditorFontChoice.CAIRO,
                    animation = TextAnimationStyle.TYPEWRITER,
                    startMs = 0L,
                    endMs = 4_000L,
                    isVideoInsideTextMatte = true
                ),
                RichTextOverlay(
                    id = "t2",
                    text = "عنوان جانبي متحرك",
                    font = EditorFontChoice.TAJAWAL,
                    animation = TextAnimationStyle.CURVED_ARC,
                    startMs = 0L,
                    endMs = 4_000L,
                    isVideoInsideTextMatte = false
                )
            ),
            motionGraphics = listOf(
                MotionGraphicItem(
                    id = "m1",
                    type = MotionTemplateType.DYNAMIC_QR_CODE,
                    primaryText = "امسح الرابط",
                    secondaryText = "https://vidyohatek.app",
                    qrPayload = "https://vidyohatek.app",
                    startMs = 0L,
                    endMs = 4_000L
                )
            ),
            chapterMarkers = listOf(
                ChapterMarker("c1", "المقدمة", 0L),
                ChapterMarker("c2", "الشرح", 3_000L)
            ),
            showChapterBar = true,
            pathOverlays = listOf(
                AnimatedPathOverlay(
                    id = "p1",
                    title = "سهم",
                    points = listOf(
                        NormalizedPathPoint(0.2f, 0.2f),
                        NormalizedPathPoint(0.6f, 0.5f)
                    ),
                    startMs = 500L,
                    endMs = 3_000L
                )
            ),
            stampWatermark = StampAndWatermarkConfig(
                burnedTimecodeEnabled = true,
                includeDateStamp = true,
                watermarkText = "@Vidyohatek",
                watermarkMode = WatermarkMotionMode.BOUNCING_ANTI_PIRACY
            ),
            subtitleCues = listOf(
                EditableSubtitleCue("sub1", 0L, 3_000L, "تجربة كاريوكي العربية")
            ),
            subtitleConfig = SubtitleConfig(
                burnInEnabled = true,
                karaokeEnabled = true,
                font = EditorFontChoice.CAIRO
            )
        )

        assertTrue(rendered.hasOverlay)
        assertTrue(rendered.hasTextMatte)

        val overlayPixels = IntArray(overlayBmp.width * overlayBmp.height)
        overlayBmp.getPixels(overlayPixels, 0, overlayBmp.width, 0, 0, overlayBmp.width, overlayBmp.height)
        assertTrue(overlayPixels.any { Color.alpha(it) > 0 })

        val mattePixels = IntArray(matteBmp.width * matteBmp.height)
        matteBmp.getPixels(mattePixels, 0, matteBmp.width, 0, 0, matteBmp.width, matteBmp.height)
        assertTrue(mattePixels.any { Color.alpha(it) > 0 })

        overlayBmp.recycle()
        matteBmp.recycle()
    }

    @Test
    fun timeline_ripple_shifts_stage6_layers_and_json_roundtrips_all_stage6_fields() {
        assertTrue(GlslShaderCatalog.STAGE6_COMPOSITOR_FRAGMENT_SHADER.contains("uBlurRect0"))
        assertTrue(GlslShaderCatalog.STAGE6_COMPOSITOR_FRAGMENT_SHADER.contains("uTextMatteSampler"))
        assertTrue(GlslShaderCatalog.STAGE6_COMPOSITOR_FRAGMENT_SHADER.contains("uOverlaySampler"))
        assertTrue(GlslShaderCatalog.STAGE6_COMPOSITOR_FRAGMENT_SHADER.contains("canvasUv"))

        val clip1 = EditorClip(
            id = "c1",
            title = "المشهد الأول",
            sourceUri = "file:///one.mp4",
            trimEndMs = 3_000L,
            sourceDurationMs = 3_000L,
            faceBlurEnabled = true,
            faceTracks = listOf(FaceTrackGroup(faceId = 7, labelAr = "وجه #1", excludedFromBlur = true)),
            manualBlurZones = listOf(ManualBlurZone(id = "mb1")),
            smartReframe = SmartReframeConfig(enabled = true, points = listOf(SmartReframePoint(0L, 0.42f)))
        )
        val clip2 = EditorClip(
            id = "c2",
            title = "المشهد الثاني",
            sourceUri = "file:///two.mp4",
            trimEndMs = 4_000L,
            sourceDurationMs = 4_000L,
            timelineStartMs = 3_000L
        )
        val proj = EditorProjectState(
            title = "مشروع المرحلة 6",
            editMode = TimelineEditMode.RIPPLE,
            clips = listOf(clip1, clip2),
            textOverlays = listOf(RichTextOverlay("t1", "نص", startMs = 4_000L, endMs = 6_000L)),
            motionGraphics = listOf(
                MotionGraphicItem(
                    id = "m1",
                    type = MotionTemplateType.STAT_COUNTER_CARD,
                    primaryText = "10K",
                    startMs = 3_500L,
                    endMs = 6_500L
                )
            ),
            chapterMarkers = listOf(ChapterMarker("ch1", "فصل 2", startMs = 3_000L)),
            showChapterProgressBar = true,
            pathOverlays = listOf(AnimatedPathOverlay("p1", startMs = 4_000L, endMs = 6_000L)),
            subtitleCues = listOf(EditableSubtitleCue("s1", 3_500L, 5_500L, "ترجمة")),
            subtitleConfig = SubtitleConfig(burnInEnabled = true, karaokeEnabled = true)
        )

        val encoded = EditorJsonCodec.encodeProject(proj)
        val decoded = EditorJsonCodec.decodeProject(encoded)
        assertNotNull(decoded)
        assertTrue(decoded!!.clips[0].faceBlurEnabled)
        assertFalse(decoded.clips[0].faceTracks.isEmpty())
        assertTrue(decoded.clips[0].faceTracks[0].excludedFromBlur)
        assertTrue(decoded.clips[0].smartReframe.enabled)
        assertTrue(decoded.showChapterProgressBar)
        assertTrue(decoded.subtitleConfig.karaokeEnabled)

        val afterDelete = TimelineEngine.deleteClip(proj, "c1")
        assertEquals(1, afterDelete.clips.size)
        assertEquals(1_000L, afterDelete.textOverlays[0].startMs)
        assertEquals(500L, afterDelete.motionGraphics[0].startMs)
        assertEquals(0L, afterDelete.chapterMarkers[0].startMs)
        assertEquals(1_000L, afterDelete.pathOverlays[0].startMs)
        assertEquals(500L, afterDelete.subtitleCues[0].startMs)
    }
}
