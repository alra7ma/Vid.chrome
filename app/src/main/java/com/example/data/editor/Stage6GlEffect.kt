package com.example.data.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.max

/**
 * Per-clip OpenGL shader effect applying ML Kit face privacy blur, tracked-object blur/arrow/label,
 * and manual keyframed blur zones in clip-local presentationTimeUs.
 */
@OptIn(UnstableApi::class)
class Stage6ClipVisionGlEffect(
    private val clip: EditorClip
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val hasFaces = clip.faceBlurEnabled && clip.faceTracks.any { !it.excludedFromBlur && it.frames.isNotEmpty() }
        val hasObjects = clip.trackedObjects.any { it.frames.isNotEmpty() }
        val hasManual = clip.manualBlurZones.isNotEmpty()
        return !hasFaces && !hasObjects && !hasManual
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return Stage6ShaderProgram(
            context = context,
            useHdr = useHdr,
            clip = clip,
            project = null,
            previewTimelineOffsetMs = 0L
        )
    }
}

/**
 * Composition-level (or preview-level) OpenGL shader effect rendering Stage 6 overlays:
 * Rich Arabic Typography, Video-Inside-Text Matte, Animated Motion Templates, Chapter Progress Bar,
 * Animated/Freehand Paths, Timecode/Date Stamp, Anti-Piracy Watermark, and Karaoke Subtitles.
 */
@OptIn(UnstableApi::class)
class Stage6GlobalOverlayGlEffect(
    private val project: EditorProjectState,
    private val previewTimelineOffsetMs: Long = 0L
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val hasText = project.textOverlays.isNotEmpty()
        val hasGraphics = project.motionGraphics.isNotEmpty()
        val hasChapters = project.showChapterProgressBar && project.chapterMarkers.isNotEmpty()
        val hasPaths = project.pathOverlays.isNotEmpty()
        val hasStamp = project.stampWatermark.burnedTimecodeEnabled ||
            (project.stampWatermark.watermarkMode != WatermarkMotionMode.NONE &&
                project.stampWatermark.watermarkText.isNotBlank())
        val hasSubtitles = project.subtitleConfig.burnInEnabled && project.subtitleCues.isNotEmpty()
        return !hasText && !hasGraphics && !hasChapters && !hasPaths && !hasStamp && !hasSubtitles
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return Stage6ShaderProgram(
            context = context,
            useHdr = useHdr,
            clip = null,
            project = project,
            previewTimelineOffsetMs = previewTimelineOffsetMs
        )
    }
}

@OptIn(UnstableApi::class)
private class Stage6ShaderProgram(
    context: Context,
    useHdr: Boolean,
    private val clip: EditorClip?,
    private val project: EditorProjectState?,
    private val previewTimelineOffsetMs: Long
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram = GlProgram(
        GlslShaderCatalog.STANDARD_VERTEX_SHADER,
        GlslShaderCatalog.STAGE6_COMPOSITOR_FRAGMENT_SHADER
    )
    private val renderer = Stage6OverlayRenderer(context)

    private var frameWidth = 1280
    private var frameHeight = 720
    private var overlayBitmap: Bitmap? = null
    private var matteBitmap: Bitmap? = null
    private var overlayTexId = 0
    private var matteTexId = 0
    private var lastBucketMs = -1L
    private var lastFrameState = Stage6RenderedFrame(hasOverlay = false, hasTextMatte = false)

    init {
        val stub = Bitmap.createBitmap(intArrayOf(Color.TRANSPARENT), 1, 1, Bitmap.Config.ARGB_8888)
        overlayTexId = GlUtil.createTexture(stub)
        matteTexId = GlUtil.createTexture(stub)
        stub.recycle()
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        frameWidth = max(1, inputWidth)
        frameHeight = max(1, inputHeight)
        ensureOverlayBitmaps(frameWidth, frameHeight)
        lastBucketMs = -1L
        return Size(frameWidth, frameHeight)
    }

    private fun ensureOverlayBitmaps(targetW: Int, targetH: Int) {
        // Cap canvas overlay dimensions around 1280px max edge for smooth real-time texture upload
        val maxEdge = max(targetW, targetH).toFloat()
        val scale = if (maxEdge > 1280f) 1280f / maxEdge else 1f
        val bmpW = (targetW * scale).toInt().coerceAtLeast(64)
        val bmpH = (targetH * scale).toInt().coerceAtLeast(64)
        if (overlayBitmap?.width != bmpW || overlayBitmap?.height != bmpH) {
            overlayBitmap?.recycle()
            matteBitmap?.recycle()
            overlayBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            matteBitmap = if (project?.textOverlays?.any { it.isVideoInsideTextMatte } == true) {
                Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            } else null
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val localMs = (presentationTimeUs / 1_000L).coerceAtLeast(0L)
            val timelineMs = previewTimelineOffsetMs + localMs
            val blurRects = collectActiveBlurRects(localMs)
            val blurStrength = clip?.manualBlurZones?.firstOrNull()?.blurStrength ?: 0.86f

            val bucketMs = (localMs / 50L) * 50L
            val ovBmp = overlayBitmap
            if (ovBmp != null && bucketMs != lastBucketMs) {
                lastBucketMs = bucketMs
                lastFrameState = renderer.renderFrame(
                    overlayBitmap = ovBmp,
                    matteBitmap = matteBitmap,
                    timelineMs = timelineMs,
                    clipLocalMs = localMs,
                    totalTimelineMs = project?.totalTimelineDurationMs ?: clip?.effectiveDurationMs ?: 10_000L,
                    fps = project?.targetFps ?: 30,
                    trackedObjects = clip?.trackedObjects.orEmpty(),
                    textOverlays = project?.textOverlays.orEmpty(),
                    motionGraphics = project?.motionGraphics.orEmpty(),
                    chapterMarkers = project?.chapterMarkers.orEmpty(),
                    showChapterBar = project?.showChapterProgressBar ?: false,
                    pathOverlays = project?.pathOverlays.orEmpty(),
                    stampWatermark = project?.stampWatermark ?: StampAndWatermarkConfig(),
                    subtitleCues = project?.subtitleCues.orEmpty(),
                    subtitleConfig = project?.subtitleConfig ?: SubtitleConfig()
                )
                if (lastFrameState.hasOverlay) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTexId)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, ovBmp, 0)
                }
                val mtBmp = matteBitmap
                if (lastFrameState.hasTextMatte && mtBmp != null) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, matteTexId)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, mtBmp, 0)
                }
            }

            glProgram.use()
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setSamplerTexIdUniform("uOverlaySampler", overlayTexId, 1)
            glProgram.setSamplerTexIdUniform("uTextMatteSampler", matteTexId, 2)
            glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / frameWidth.toFloat(), 1f / frameHeight.toFloat()))
            glProgram.setIntUniform("uBlurCount", blurRects.size.coerceAtMost(8))
            glProgram.setFloatUniform("uBlurStrength", blurStrength)
            glProgram.setFloatUniform("uHasOverlay", if (lastFrameState.hasOverlay) 1f else 0f)
            glProgram.setFloatUniform("uHasTextMatte", if (lastFrameState.hasTextMatte) 1f else 0f)

            for (slot in 0 until 8) {
                val rect = blurRects.getOrNull(slot) ?: floatArrayOf(0f, 0f, 0f, 0f)
                glProgram.setFloatsUniform("uBlurRect$slot", rect)
            }

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (t: Throwable) {
            throw VideoFrameProcessingException(t)
        }
    }

    private fun collectActiveBlurRects(clipLocalMs: Long): List<FloatArray> {
        val currentClip = clip ?: return emptyList()
        val rects = mutableListOf<FloatArray>()
        if (currentClip.faceBlurEnabled) {
            currentClip.faceTracks.filterNot { it.excludedFromBlur }.forEach { face ->
                val box = MlKitVisionEngine.interpolateBoxAt(face.frames, clipLocalMs)
                if (box != null) {
                    rects += floatArrayOf(box.left, box.top, box.right, box.bottom)
                }
            }
        }
        currentClip.trackedObjects.filter { it.mode == ObjectAttachMode.BLUR }.forEach { obj ->
            val box = MlKitVisionEngine.interpolateBoxAt(obj.frames, clipLocalMs)
            if (box != null) {
                rects += floatArrayOf(box.left, box.top, box.right, box.bottom)
            }
        }
        currentClip.manualBlurZones.forEach { zone ->
            val cx = KeyframeEngine.evaluate(zone.keyframes, KeyframeProperty.POS_X, clipLocalMs, zone.centerX)
            val cy = KeyframeEngine.evaluate(zone.keyframes, KeyframeProperty.POS_Y, clipLocalMs, zone.centerY)
            val sc = KeyframeEngine.evaluate(zone.keyframes, KeyframeProperty.SCALE, clipLocalMs, 1f)
            val hw = (zone.width * sc * 0.5f).coerceIn(0.03f, 0.45f)
            val hh = (zone.height * sc * 0.5f).coerceIn(0.03f, 0.45f)
            rects += floatArrayOf(
                (cx - hw).coerceIn(0f, 1f),
                (cy - hh).coerceIn(0f, 1f),
                (cx + hw).coerceIn(0f, 1f),
                (cy + hh).coerceIn(0f, 1f)
            )
        }
        return rects.take(8)
    }

    override fun release() {
        super.release()
        overlayBitmap?.recycle()
        overlayBitmap = null
        matteBitmap?.recycle()
        matteBitmap = null
        runCatching { GlUtil.deleteTexture(overlayTexId) }
        runCatching { GlUtil.deleteTexture(matteTexId) }
        runCatching { glProgram.delete() }
    }
}
