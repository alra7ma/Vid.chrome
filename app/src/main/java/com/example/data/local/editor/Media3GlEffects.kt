package com.example.data.local.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.data.model.ClipTransition
import com.example.data.model.ColorGradingConfig
import com.example.data.model.CubeLut3D
import com.example.data.model.EditorPipLayer
import com.example.data.model.Keyframe
import com.example.data.model.KeyframeProperty
import com.example.data.model.ProceduralGeneratorType
import com.example.data.model.ShaderLayerConfig
import com.example.data.model.TransitionType
import kotlin.math.max

@OptIn(UnstableApi::class)
class ColorGradingGlEffect(
    private val config: ColorGradingConfig,
    private val splitCompareEnabled: Boolean = false,
    private val splitCompareX: Float = 0.5f,
    private val zebraWarningEnabled: Boolean = false
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return config == ColorGradingConfig() && !splitCompareEnabled && !zebraWarningEnabled
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return ColorGradingShaderProgram(context, useHdr, config, splitCompareEnabled, splitCompareX, zebraWarningEnabled)
    }
}

@OptIn(UnstableApi::class)
private class ColorGradingShaderProgram(
    context: Context,
    useHdr: Boolean,
    private val config: ColorGradingConfig,
    private val splitCompareEnabled: Boolean,
    private val splitCompareX: Float,
    private val zebraWarningEnabled: Boolean
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram = GlProgram(
        GlslShaderCatalog.STANDARD_VERTEX_SHADER,
        GlslShaderCatalog.COLOR_GRADING_FRAGMENT_SHADER
    )
    private var width = 1280
    private var height = 720
    private val lutTexId: Int
    private val lutSize: Int

    init {
        val lut: CubeLut3D? = when {
            config.customLutRaw.isNotBlank() -> CubeLutParser.parse(config.customLutRaw, config.customLutName)
            config.lutPresetId.isNotBlank() -> CubeLutParser.builtInPreset(config.lutPresetId)
            else -> null
        }
        if (lut != null) {
            val atlas = CubeLutParser.build2DAtlasBitmap(lut)
            lutTexId = GlUtil.createTexture(atlas)
            lutSize = lut.size
            atlas.recycle()
        } else {
            val fallback = Bitmap.createBitmap(intArrayOf(Color.WHITE), 1, 1, Bitmap.Config.ARGB_8888)
            lutTexId = GlUtil.createTexture(fallback)
            lutSize = 0
            fallback.recycle()
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = max(1, inputWidth)
        height = max(1, inputHeight)
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setSamplerTexIdUniform("uLutSampler", lutTexId, 1)
            glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / width.toFloat(), 1f / height.toFloat()))
            glProgram.setFloatUniform("uBrightness", config.brightness)
            glProgram.setFloatUniform("uContrast", config.contrast)
            glProgram.setFloatUniform("uSaturation", config.saturation)
            glProgram.setFloatUniform("uTemperature", config.temperature)
            glProgram.setFloatUniform("uTint", config.tint)
            glProgram.setFloatUniform("uVignette", config.vignette)
            glProgram.setFloatUniform("uClarity", config.clarity)

            val sh = ColorMatchEngine.wheelRgbOffset(config.shadowsWheel)
            val md = ColorMatchEngine.wheelRgbOffset(config.midtonesWheel)
            val hi = ColorMatchEngine.wheelRgbOffset(config.highlightsWheel)
            glProgram.setFloatsUniform("uShadowsShift", floatArrayOf(sh.first, sh.second, sh.third))
            glProgram.setFloatsUniform("uMidtonesShift", floatArrayOf(md.first, md.second, md.third))
            glProgram.setFloatsUniform("uHighlightsShift", floatArrayOf(hi.first, hi.second, hi.third))

            glProgram.setFloatUniform("uSplashEnabled", if (config.colorSplashEnabled) 1f else 0f)
            glProgram.setFloatUniform("uSplashHueDeg", config.colorSplashHueDeg)
            glProgram.setFloatUniform("uSplashTolDeg", config.colorSplashTolerance)

            glProgram.setFloatUniform("uDuotoneEnabled", if (config.duotoneEnabled) 1f else 0f)
            glProgram.setFloatsUniform("uDuotoneShadow", rgbLongToVec3(config.duotoneShadowRgb))
            glProgram.setFloatsUniform("uDuotoneHighlight", rgbLongToVec3(config.duotoneHighlightRgb))

            glProgram.setFloatUniform("uReinhardEnabled", if (config.reinhardApplied) 1f else 0f)
            glProgram.setFloatsUniform("uReinhardScale", floatArrayOf(config.reinhardScaleR, config.reinhardScaleG, config.reinhardScaleB))
            glProgram.setFloatsUniform("uReinhardShift", floatArrayOf(config.reinhardShiftR, config.reinhardShiftG, config.reinhardShiftB))

            glProgram.setFloatUniform("uLutEnabled", if (lutSize >= 2) 1f else 0f)
            glProgram.setFloatUniform("uLutSize", lutSize.toFloat())
            glProgram.setFloatUniform("uLutIntensity", config.lutIntensity)

            glProgram.setFloatUniform("uSplitEnabled", if (splitCompareEnabled) 1f else 0f)
            glProgram.setFloatUniform("uSplitX", splitCompareX.coerceIn(0.05f, 0.95f))

            glProgram.setFloatUniform("uZebraEnabled", if (zebraWarningEnabled) 1f else 0f)
            glProgram.setFloatUniform("uTimeSec", presentationTimeUs / 1_000_000f)

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (t: Throwable) {
            throw VideoFrameProcessingException(t)
        }
    }

    override fun release() {
        super.release()
        runCatching { GlUtil.deleteTexture(lutTexId) }
        runCatching { glProgram.delete() }
    }
}

@OptIn(UnstableApi::class)
class ArtisticShaderGlEffect(
    private val shaderLayer: ShaderLayerConfig?,
    private val bpm: Int,
    private val clipDurationMs: Long,
    private val transitionOut: ClipTransition = ClipTransition(),
    private val opacityKeyframes: List<Keyframe> = emptyList()
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return ArtisticShaderProgram(useHdr, shaderLayer, bpm, clipDurationMs, transitionOut, opacityKeyframes)
    }
}

@OptIn(UnstableApi::class)
private class ArtisticShaderProgram(
    useHdr: Boolean,
    private val shaderLayer: ShaderLayerConfig?,
    private val bpm: Int,
    private val clipDurationMs: Long,
    private val transitionOut: ClipTransition,
    private val opacityKeyframes: List<Keyframe>
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram = GlProgram(
        GlslShaderCatalog.STANDARD_VERTEX_SHADER,
        GlslShaderCatalog.ARTISTIC_FX_FRAGMENT_SHADER
    )

    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(max(1, inputWidth), max(1, inputHeight))

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val timeMs = presentationTimeUs / 1_000L
            val opacity = KeyframeEngine.evaluate(opacityKeyframes, KeyframeProperty.OPACITY, timeMs, 1f)
            val transDur = transitionOut.durationMs.coerceIn(200L, max(250L, clipDurationMs / 2L))
            val remaining = clipDurationMs - timeMs
            val transProgress = if (transitionOut.type != TransitionType.NONE && remaining in 0L..transDur) {
                (remaining.toFloat() / transDur.toFloat()).coerceIn(0f, 1f)
            } else 1f

            glProgram.use()
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setIntUniform("uEffectCode", shaderLayer?.type?.code ?: 0)
            glProgram.setFloatUniform("uIntensity", shaderLayer?.intensity ?: 0f)
            glProgram.setFloatUniform("uTimeSec", presentationTimeUs / 1_000_000f)
            glProgram.setFloatUniform("uBpm", bpm.toFloat())
            glProgram.setFloatUniform("uOpacity", opacity)
            glProgram.setIntUniform("uTransitionType", transitionOut.type.ordinal)
            glProgram.setFloatUniform("uTransitionProgress", transProgress)

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (t: Throwable) {
            throw VideoFrameProcessingException(t)
        }
    }

    override fun release() {
        super.release()
        runCatching { glProgram.delete() }
    }
}

@OptIn(UnstableApi::class)
class ProceduralShaderGlEffect(
    private val generatorType: ProceduralGeneratorType,
    private val durationMs: Long
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return ProceduralShaderProgram(useHdr, generatorType, durationMs)
    }
}

@OptIn(UnstableApi::class)
private class ProceduralShaderProgram(
    useHdr: Boolean,
    private val generatorType: ProceduralGeneratorType,
    private val durationMs: Long
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram = GlProgram(
        GlslShaderCatalog.STANDARD_VERTEX_SHADER,
        GlslShaderCatalog.PROCEDURAL_BG_FRAGMENT_SHADER
    )

    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(max(1, inputWidth), max(1, inputHeight))

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setIntUniform("uGeneratorCode", generatorType.code)
            glProgram.setFloatUniform("uTimeSec", presentationTimeUs / 1_000_000f)
            glProgram.setFloatUniform("uDurationSec", durationMs / 1_000f)

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (t: Throwable) {
            throw VideoFrameProcessingException(t)
        }
    }

    override fun release() {
        super.release()
        runCatching { glProgram.delete() }
    }
}

@OptIn(UnstableApi::class)
class PipOverlayGlEffect(
    private val pipLayer: EditorPipLayer
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return PipOverlayShaderProgram(context, useHdr, pipLayer)
    }
}

@OptIn(UnstableApi::class)
private class PipOverlayShaderProgram(
    private val context: Context,
    useHdr: Boolean,
    private val pip: EditorPipLayer
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram = GlProgram(
        GlslShaderCatalog.STANDARD_VERTEX_SHADER,
        GlslShaderCatalog.PIP_COMPOSITOR_FRAGMENT_SHADER
    )
    private val retriever = MediaMetadataRetriever()
    private var retrieverReady = false
    private var pipTexId = 0
    private var lastSampleBucketMs = -1L

    init {
        runCatching {
            retriever.setDataSource(context, Uri.parse(pip.sourceUri))
            retrieverReady = true
        }
        val emptyBmp = Bitmap.createBitmap(intArrayOf(Color.TRANSPARENT), 1, 1, Bitmap.Config.ARGB_8888)
        pipTexId = GlUtil.createTexture(emptyBmp)
        emptyBmp.recycle()
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(max(1, inputWidth), max(1, inputHeight))

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val timeMs = presentationTimeUs / 1_000L
            val active = timeMs in pip.timelineStartMs..(pip.timelineStartMs + pip.durationMs)
            val localMs = (timeMs - pip.timelineStartMs).coerceAtLeast(0L)

            if (active && retrieverReady) {
                val bucketMs = (localMs / 66L) * 66L
                if (bucketMs != lastSampleBucketMs) {
                    lastSampleBucketMs = bucketMs
                    val raw = retriever.getFrameAtTime(localMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (raw != null) {
                        val scaled = Bitmap.createScaledBitmap(raw, 480, 270, true)
                        if (scaled !== raw) raw.recycle()
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, pipTexId)
                        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, scaled, 0)
                        scaled.recycle()
                    }
                }
            }

            val px = KeyframeEngine.evaluate(pip.keyframes, KeyframeProperty.POS_X, localMs, pip.posX)
            val py = KeyframeEngine.evaluate(pip.keyframes, KeyframeProperty.POS_Y, localMs, pip.posY)
            val pScale = KeyframeEngine.evaluate(pip.keyframes, KeyframeProperty.SCALE, localMs, pip.scale)
            val pRot = KeyframeEngine.evaluate(pip.keyframes, KeyframeProperty.ROTATION, localMs, pip.rotationDegrees)
            val pOp = if (active) KeyframeEngine.evaluate(pip.keyframes, KeyframeProperty.OPACITY, localMs, pip.opacity) else 0f
            val homography = PerspectiveMath.computeInverseHomography3x3(pip.perspectiveWarp)

            glProgram.use()
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setSamplerTexIdUniform("uPipSampler", pipTexId, 1)
            glProgram.setFloatsUniform("uPipRect", floatArrayOf(px, py, pScale, pScale))
            glProgram.setFloatUniform("uPipRotationRad", Math.toRadians(pRot.toDouble()).toFloat())
            glProgram.setFloatUniform("uPipOpacity", pOp)
            glProgram.setIntUniform("uBlendMode", pip.blendMode.shaderIndex)
            glProgram.setIntUniform("uMaskType", pip.shapeMask.ordinal)
            glProgram.setFloatUniform("uMaskFeather", pip.maskFeather)
            glProgram.setFloatUniform("uMaskInvert", if (pip.maskInvert) 1f else 0f)

            glProgram.setFloatUniform("uChromaEnabled", if (pip.chromaKey.enabled) 1f else 0f)
            glProgram.setFloatsUniform("uKeyColor", rgbLongToVec3(pip.chromaKey.keyColorRgb))
            glProgram.setFloatUniform("uChromaSim", pip.chromaKey.similarity)
            glProgram.setFloatUniform("uChromaSmooth", pip.chromaKey.smoothness)
            glProgram.setFloatUniform("uChromaSpill", pip.chromaKey.spillSuppression)
            glProgram.setFloatsUniform("uInvHomography", homography)

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (t: Throwable) {
            throw VideoFrameProcessingException(t)
        }
    }

    override fun release() {
        super.release()
        runCatching { retriever.release() }
        runCatching { GlUtil.deleteTexture(pipTexId) }
        runCatching { glProgram.delete() }
    }
}

private fun rgbLongToVec3(argb: Long): FloatArray {
    val c = argb.toInt()
    return floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)
}
