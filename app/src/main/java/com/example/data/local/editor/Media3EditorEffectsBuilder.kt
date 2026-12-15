package com.example.data.local.editor

import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import com.example.data.model.CameraMotionPreset
import com.example.data.model.ClipTransition
import com.example.data.model.EditorAspectRatio
import com.example.data.model.EditorClip
import com.example.data.model.EditorPipLayer
import com.example.data.model.EditorProjectState
import com.example.data.model.KeyframeProperty
import com.example.data.model.MotionOffsetSample
import com.example.data.model.ProceduralGeneratorType
import com.example.data.model.SpeedRampPreset
import com.example.data.model.TransitionType

@OptIn(UnstableApi::class)
internal object Media3EditorEffectsBuilder {

    fun buildPreviewVideoEffects(
        clip: EditorClip?,
        aspectRatio: EditorAspectRatio,
        bpm: Int = 120,
        pipLayers: List<EditorPipLayer> = emptyList(),
        splitCompareEnabled: Boolean = false,
        splitCompareX: Float = 0.5f,
        zebraWarningEnabled: Boolean = false,
        eisSamples: List<MotionOffsetSample> = emptyList(),
        project: EditorProjectState? = null
    ): List<Effect> {
        val list = mutableListOf<Effect>()
        if (clip != null) {
            list += buildClipVideoEffects(
                clip = clip,
                targetFps = 30,
                bpm = bpm,
                includeFrameRateDrop = false,
                splitCompareEnabled = splitCompareEnabled,
                splitCompareX = splitCompareX,
                zebraWarningEnabled = zebraWarningEnabled,
                eisSamples = eisSamples
            )
        }
        pipLayers.forEach { pip ->
            list += PipOverlayGlEffect(pip)
        }
        if (aspectRatio != EditorAspectRatio.FREE) {
            list += Presentation.createForAspectRatio(
                aspectRatio.ratioFloat,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
        }
        if (project != null) {
            val globalFx = Stage6GlobalOverlayGlEffect(
                project = project,
                previewTimelineOffsetMs = clip?.timelineStartMs ?: 0L
            )
            if (!globalFx.isNoOp(1280, 720)) {
                list += globalFx
            }
        }
        return list
    }

    fun buildClipVideoEffects(
        clip: EditorClip,
        targetFps: Int,
        bpm: Int,
        includeFrameRateDrop: Boolean,
        splitCompareEnabled: Boolean,
        splitCompareX: Float,
        zebraWarningEnabled: Boolean,
        eisSamples: List<MotionOffsetSample>
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        if (clip.isProcedural && clip.proceduralType != ProceduralGeneratorType.NONE) {
            effects += Presentation.createForHeight(if (clip.height >= 720) clip.height else 1080)
            effects += ProceduralShaderGlEffect(clip.proceduralType, clip.effectiveDurationMs)
        }

        if (clip.cropLeft > 0.01f || clip.cropTop > 0.01f || clip.cropRight < 0.99f || clip.cropBottom < 0.99f) {
            val glLeft = (-1f + 2f * clip.cropLeft).coerceIn(-1f, 0.8f)
            val glRight = (-1f + 2f * clip.cropRight).coerceIn(glLeft + 0.1f, 1f)
            val glBottom = (1f - 2f * clip.cropBottom).coerceIn(-1f, 0.8f)
            val glTop = (1f - 2f * clip.cropTop).coerceIn(glBottom + 0.1f, 1f)
            effects += Crop(glLeft, glRight, glBottom, glTop)
        }

        if (clip.rotationDegrees != 0f || clip.flipHorizontal || clip.flipVertical) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(if (clip.flipHorizontal) -1f else 1f, if (clip.flipVertical) -1f else 1f)
                .setRotationDegrees(clip.rotationDegrees)
                .build()
        }

        val hasMotionKeyframes = clip.keyframes.any { it.property != KeyframeProperty.OPACITY }
        val hasSmartReframe = clip.smartReframe.enabled && clip.smartReframe.points.isNotEmpty()
        if (clip.cameraMotion != CameraMotionPreset.NONE || eisSamples.isNotEmpty() || hasMotionKeyframes || hasSmartReframe) {
            val totalUs = (clip.sourceSpanMs * 1000L).coerceAtLeast(1_000_000L)
            effects += object : MatrixTransformation {
                override fun getMatrix(presentationTimeUs: Long): Matrix {
                    val matrix = Matrix()
                    val timeMs = presentationTimeUs / 1_000L
                    val t = (presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)

                    if (hasSmartReframe) {
                        val focalX = MlKitVisionEngine.interpolateReframeX(clip.smartReframe.points, timeMs)
                        val clampedFocal = focalX.coerceIn(0.18f, 0.82f)
                        val translateNdcX = ((0.5f - clampedFocal) * 1.45f).coerceIn(-0.62f, 0.62f)
                        matrix.postScale(1.12f, 1.12f)
                        matrix.postTranslate(translateNdcX, 0f)
                    }

                    if (hasMotionKeyframes) {
                        val kx = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.POS_X, timeMs, 0f)
                        val ky = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.POS_Y, timeMs, 0f)
                        val ks = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.SCALE, timeMs, 1f)
                        val kr = KeyframeEngine.evaluate(clip.keyframes, KeyframeProperty.ROTATION, timeMs, 0f)
                        if (ks != 1f) matrix.postScale(ks, ks)
                        if (kr != 0f) matrix.postRotate(kr)
                        if (kx != 0f || ky != 0f) matrix.postTranslate(kx, ky)
                    }

                    when (clip.cameraMotion) {
                        CameraMotionPreset.KEN_BURNS_ZOOM_IN -> {
                            val s = 1.0f + 0.22f * t
                            matrix.postScale(s, s)
                        }
                        CameraMotionPreset.KEN_BURNS_PAN_RIGHT -> {
                            val s = 1.15f
                            val tx = -0.10f + 0.20f * t
                            matrix.postScale(s, s)
                            matrix.postTranslate(tx, 0f)
                        }
                        CameraMotionPreset.JUMP_PUNCH_IN -> {
                            val sec = presentationTimeUs / 1_000_000L
                            val punched = (sec / 3L) % 2L == 1L
                            val s = if (punched) clip.punchInScale else 1.0f
                            matrix.postScale(s, s)
                        }
                        CameraMotionPreset.NONE -> Unit
                    }

                    if (eisSamples.isNotEmpty()) {
                        val (dx, dy) = interpolateEisOffset(eisSamples, presentationTimeUs)
                        val overscanScale = 1.0f + (clip.eisSmoothingStrength * 0.12f)
                        matrix.postScale(overscanScale, overscanScale)
                        matrix.postTranslate(dx, dy)
                    }
                    return matrix
                }
            }
        }

        effects += ColorGradingGlEffect(
            config = clip.colorGrading,
            splitCompareEnabled = splitCompareEnabled,
            splitCompareX = splitCompareX,
            zebraWarningEnabled = zebraWarningEnabled
        )

        val clipVisionFx = Stage6ClipVisionGlEffect(clip)
        if (!clipVisionFx.isNoOp(clip.width, clip.height)) {
            effects += clipVisionFx
        }

        val opacityKeyframes = clip.keyframes.filter { it.property == KeyframeProperty.OPACITY }
        if (clip.shaderEffects.isNotEmpty()) {
            clip.shaderEffects.forEachIndexed { idx, shaderCfg ->
                effects += ArtisticShaderGlEffect(
                    shaderLayer = shaderCfg,
                    bpm = bpm,
                    clipDurationMs = clip.effectiveDurationMs,
                    transitionOut = if (idx == clip.shaderEffects.lastIndex) clip.transitionOut else ClipTransition(),
                    opacityKeyframes = if (idx == clip.shaderEffects.lastIndex) opacityKeyframes else emptyList()
                )
            }
        } else if (clip.transitionOut.type != TransitionType.NONE || opacityKeyframes.isNotEmpty()) {
            effects += ArtisticShaderGlEffect(
                shaderLayer = null,
                bpm = bpm,
                clipDurationMs = clip.effectiveDurationMs,
                transitionOut = clip.transitionOut,
                opacityKeyframes = opacityKeyframes
            )
        }

        if (includeFrameRateDrop && (targetFps != 30 || (clip.speed < 1f && clip.frameBlendingSlowMo))) {
            effects += FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat())
        }

        return effects
    }

    fun buildSpeedProvider(clip: EditorClip): SpeedProvider {
        val totalUs = (clip.sourceSpanMs * 1000L).coerceAtLeast(500_000L)
        return object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float {
                val t = (timeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)
                return evaluateSpeedRampFactor(clip.speedRampPreset, clip.speed, t)
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                if (clip.speedRampPreset == SpeedRampPreset.NONE) return C.TIME_UNSET
                val stepUs = totalUs / 12L
                val next = timeUs + stepUs
                return if (next >= totalUs) C.TIME_UNSET else next
            }
        }
    }

    fun evaluateSpeedRampFactor(preset: SpeedRampPreset, baseSpeed: Float, normalizedTime: Float): Float {
        val t = normalizedTime.coerceIn(0f, 1f)
        return when (preset) {
            SpeedRampPreset.NONE -> baseSpeed.coerceIn(0.25f, 8.0f)
            SpeedRampPreset.HERO_DIP -> {
                when {
                    t < 0.25f -> 1.8f
                    t < 0.70f -> 0.4f
                    else -> 1.6f
                }
            }
            SpeedRampPreset.MONTAGE_BUILD -> 0.6f + (2.6f * t)
            SpeedRampPreset.FAST_IN_SLOW_OUT -> 2.8f - (2.3f * t)
            SpeedRampPreset.SLOW_IN_FAST_OUT -> 0.5f + (2.5f * t)
        }.coerceIn(0.25f, 8.0f)
    }

    fun interpolateEisOffset(samples: List<MotionOffsetSample>, timeUs: Long): Pair<Float, Float> {
        if (samples.isEmpty()) return 0f to 0f
        if (timeUs <= samples.first().timeUs) return samples.first().shiftXNorm to samples.first().shiftYNorm
        if (timeUs >= samples.last().timeUs) return samples.last().shiftXNorm to samples.last().shiftYNorm
        val idx = samples.indexOfLast { it.timeUs <= timeUs }.coerceIn(0, samples.lastIndex - 1)
        val a = samples[idx]
        val b = samples[idx + 1]
        val span = (b.timeUs - a.timeUs).coerceAtLeast(1L).toFloat()
        val alpha = ((timeUs - a.timeUs) / span).coerceIn(0f, 1f)
        val dx = a.shiftXNorm + (b.shiftXNorm - a.shiftXNorm) * alpha
        val dy = a.shiftYNorm + (b.shiftYNorm - a.shiftYNorm) * alpha
        return dx to dy
    }
}
