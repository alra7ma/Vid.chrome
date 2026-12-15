package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.BlendMode
import com.example.data.model.ChromaKeyConfig
import com.example.data.model.ClipTransition
import com.example.data.model.ColorGradingConfig
import com.example.data.local.editor.ColorMatchEngine
import com.example.data.model.ColorWheelValue
import com.example.data.local.editor.CubeLutParser
import com.example.data.model.EasingCurve
import com.example.data.model.EditorClip
import com.example.data.model.EditorJsonCodec
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.GlShaderEffectType
import com.example.data.local.editor.GlslShaderCatalog
import com.example.data.model.Keyframe
import com.example.data.local.editor.KeyframeEngine
import com.example.data.model.KeyframeProperty
import com.example.data.local.editor.PerspectiveMath
import com.example.data.model.PerspectiveWarpCorners
import com.example.data.model.ProceduralGeneratorType
import com.example.data.model.ShaderLayerConfig
import com.example.data.model.ShapeMaskType
import com.example.data.model.TimelineEditMode
import com.example.data.local.editor.TimelineEngine
import com.example.data.model.TransitionType
import com.example.data.local.editor.VideoScopesEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage5ShadersColorTest {

    @Test
    fun keyframe_engine_evaluates_all_easing_curves_accurately() {
        val k1 = Keyframe("k1", 0L, KeyframeProperty.SCALE, 1.0f, EasingCurve.LINEAR)
        val k2 = Keyframe("k2", 1_000L, KeyframeProperty.SCALE, 2.0f, EasingCurve.LINEAR)
        assertEquals(1.0f, KeyframeEngine.evaluate(listOf(k1, k2), KeyframeProperty.SCALE, 0L), 0.001f)
        assertEquals(1.5f, KeyframeEngine.evaluate(listOf(k1, k2), KeyframeProperty.SCALE, 500L), 0.001f)
        assertEquals(2.0f, KeyframeEngine.evaluate(listOf(k1, k2), KeyframeProperty.SCALE, 1_500L), 0.001f)

        val easeMid = KeyframeEngine.evaluateEasing(EasingCurve.EASE_IN_OUT, 0.5f)
        assertEquals(0.5f, easeMid, 0.001f)
        assertTrue(KeyframeEngine.evaluateEasing(EasingCurve.EASE_IN_OUT, 0.25f) < 0.25f)

        assertEquals(0f, KeyframeEngine.evaluateEasing(EasingCurve.BOUNCE, 0f), 0.001f)
        assertEquals(1f, KeyframeEngine.evaluateEasing(EasingCurve.BOUNCE, 1f), 0.02f)

        // Spring overshoots above 1f at its first crest (t = 0.15f) and lands on 1f
        assertEquals(0f, KeyframeEngine.evaluateEasing(EasingCurve.SPRING, 0f), 0.001f)
        assertEquals(1f, KeyframeEngine.evaluateEasing(EasingCurve.SPRING, 1f), 0.001f)
        assertTrue(KeyframeEngine.evaluateEasing(EasingCurve.SPRING, 0.15f) > 1.0f)
    }

    @Test
    fun perspective_warp_homography_maps_corners_accurately() {
        val identity = PerspectiveMath.computeInverseHomography3x3(PerspectiveWarpCorners(enabled = false))
        assertEquals(1f, identity[0], 0.0001f)
        assertEquals(1f, identity[4], 0.0001f)
        assertEquals(1f, identity[8], 0.0001f)

        val warped = PerspectiveWarpCorners(
            enabled = true,
            topLeftX = 0.1f, topLeftY = 0.15f,
            topRightX = 0.9f, topRightY = 0.05f,
            bottomLeftX = 0.05f, bottomLeftY = 0.92f,
            bottomRightX = 0.95f, bottomRightY = 0.88f
        )
        val h = PerspectiveMath.computeInverseHomography3x3(warped)
        // Verify warped topRight (0.9, 0.05) maps back to unit quad (1.0, 0.0)
        // Column-major h: [0,1,2 | 3,4,5 | 6,7,8]
        val sx = warped.topRightX
        val sy = warped.topRightY
        val rx = h[0] * sx + h[3] * sy + h[6]
        val ry = h[1] * sx + h[4] * sy + h[7]
        val rz = h[2] * sx + h[5] * sy + h[8]
        assertEquals(1f, rx / rz, 0.001f)
        assertEquals(0f, ry / rz, 0.001f)
    }

    @Test
    fun cube_lut_parser_and_2d_atlas_builder_work() {
        val cubeText = """
            # Sample 2x2x2 LUT
            TITLE "Cinematic Gold"
            LUT_3D_SIZE 2
            0.0 0.0 0.0
            1.0 0.1 0.1
            0.1 1.0 0.1
            1.0 1.0 0.2
            0.0 0.1 1.0
            1.0 0.2 1.0
            0.1 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val parsed = CubeLutParser.parse(cubeText)
        assertNotNull(parsed)
        assertEquals("Cinematic Gold", parsed?.title)
        assertEquals(2, parsed?.size)
        assertEquals(2 * 2 * 2 * 3, parsed?.dataRgb?.size)

        val atlas = CubeLutParser.build2DAtlasBitmap(parsed!!)
        assertEquals(4, atlas.width)
        assertEquals(2, atlas.height)
        atlas.recycle()

        val tealOrange = CubeLutParser.builtInPreset("TEAL_ORANGE")
        assertNotNull(tealOrange)
        assertEquals(17, tealOrange?.size)
        val presetAtlas = CubeLutParser.build2DAtlasBitmap(tealOrange!!)
        assertEquals(17 * 17, presetAtlas.width)
        assertEquals(17, presetAtlas.height)
        presetAtlas.recycle()
    }

    @Test
    fun color_match_reinhard_eyedropper_and_video_scopes_compute_real_metrics() {
        val srcBmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(60, 80, 120))
        }
        val refBmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(180, 150, 90))
        }

        val matched = ColorMatchEngine.computeReinhardMatch(srcBmp, refBmp)
        assertTrue(matched.reinhardApplied)
        assertTrue(matched.reinhardShiftR > 0f)
        assertTrue(matched.reinhardShiftB < 0f)

        // Warm cast pixel (high red, low blue) -> cool negative temperature shift
        val (tempFix, _) = ColorMatchEngine.computeWhiteBalanceCorrection(240, 200, 140)
        assertTrue(tempFix < 0f)

        // Clipped white bitmap triggers highlight clipped % > 90%
        val brightBmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(252, 252, 252))
        }
        val scopes = VideoScopesEngine.computeScopes(brightBmp)
        assertTrue(scopes.highlightClippedPct > 95f)
        assertEquals(64, scopes.redHistogram.size)
        assertEquals(48, scopes.lumaWaveformColumns.size)

        srcBmp.recycle()
        refBmp.recycle()
        brightBmp.recycle()
    }

    @Test
    fun glsl_catalog_23_shaders_6_generators_ripple_pip_and_json_roundtrip_work() {
        assertEquals(23, GlShaderEffectType.entries.size)
        assertEquals(6, ProceduralGeneratorType.entries.count { it != ProceduralGeneratorType.NONE })
        assertTrue(GlslShaderCatalog.COLOR_GRADING_FRAGMENT_SHADER.contains("uLutSampler"))
        assertTrue(GlslShaderCatalog.COLOR_GRADING_FRAGMENT_SHADER.contains("uZebraEnabled"))
        assertTrue(GlslShaderCatalog.ARTISTIC_FX_FRAGMENT_SHADER.contains("uTransitionType"))
        assertTrue(GlslShaderCatalog.PROCEDURAL_BG_FRAGMENT_SHADER.contains("uGeneratorCode == 6"))
        assertTrue(GlslShaderCatalog.PIP_COMPOSITOR_FRAGMENT_SHADER.contains("uInvHomography"))

        val c1 = EditorClip(
            id = "c1",
            title = "Main",
            sourceUri = "file:///a.mp4",
            trimEndMs = 4_000L,
            sourceDurationMs = 4_000L,
            keyframes = listOf(Keyframe("k1", 500L, KeyframeProperty.OPACITY, 0.8f, EasingCurve.SPRING)),
            transitionOut = ClipTransition(TransitionType.CROSS_DISSOLVE, 700L),
            colorGrading = ColorGradingConfig(
                contrast = 1.25f,
                shadowsWheel = ColorWheelValue(hueDeg = 210f, saturation = 0.4f, lift = -0.05f),
                lutPresetId = "TEAL_ORANGE"
            ),
            shaderEffects = listOf(ShaderLayerConfig(GlShaderEffectType.BEAT_ZOOM_PULSE, 0.8f))
        )
        val c2 = EditorClip(
            id = "c2",
            title = "Countdown 3-2-1",
            sourceUri = "file:///blank.png",
            trimEndMs = 3_000L,
            sourceDurationMs = 3_000L,
            timelineStartMs = 4_000L,
            isProcedural = true,
            proceduralType = ProceduralGeneratorType.CINEMA_COUNTDOWN
        )
        val pip = EditorPipLayer(
            id = "pip1",
            title = "Green Screen Overlay",
            sourceUri = "file:///pip.mp4",
            timelineStartMs = 5_000L,
            durationMs = 2_000L,
            blendMode = BlendMode.SCREEN,
            shapeMask = ShapeMaskType.STAR,
            chromaKey = ChromaKeyConfig(enabled = true, spillSuppression = 0.7f),
            perspectiveWarp = PerspectiveWarpCorners(enabled = true, topLeftX = 0.1f)
        )

        val proj = EditorProjectState(
            title = "Stage 5 Project",
            editMode = TimelineEditMode.RIPPLE,
            clips = listOf(c1, c2),
            pipLayers = listOf(pip)
        )

        val afterDelete = TimelineEngine.deleteClip(proj, "c1")
        assertEquals(1, afterDelete.clips.size)
        assertEquals(1_000L, afterDelete.pipLayers[0].timelineStartMs)

        val encoded = EditorJsonCodec.encodeProject(proj)
        val decoded = EditorJsonCodec.decodeProject(encoded)
        assertNotNull(decoded)
        assertEquals(TransitionType.CROSS_DISSOLVE, decoded?.clips?.get(0)?.transitionOut?.type)
        assertEquals(GlShaderEffectType.BEAT_ZOOM_PULSE, decoded?.clips?.get(0)?.shaderEffects?.get(0)?.type)
        assertEquals(ProceduralGeneratorType.CINEMA_COUNTDOWN, decoded?.clips?.get(1)?.proceduralType)
        assertEquals(ShapeMaskType.STAR, decoded?.pipLayers?.get(0)?.shapeMask)
        assertEquals(BlendMode.SCREEN, decoded?.pipLayers?.get(0)?.blendMode)
        assertTrue(decoded?.pipLayers?.get(0)?.chromaKey?.enabled == true)
    }
}
