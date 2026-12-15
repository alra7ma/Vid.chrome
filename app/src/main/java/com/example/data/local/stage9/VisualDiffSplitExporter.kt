package com.example.data.local.stage9

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.stage8.CanvasVideoCreationEngine
import com.example.data.model.LosslessOperationOutput
import kotlin.math.PI
import kotlin.math.cos

internal object VisualDiffSplitExporter {

    suspend fun exportBeforeAfterSplitVideo(
        context: Context,
        canvasEngine: CanvasVideoCreationEngine,
        beforeUriString: String,
        afterUriString: String,
        beforeLabel: String,
        afterLabel: String,
        durationMs: Long,
        fps: Int,
        saveFolderUri: String,
        onProgress: (Int) -> Unit
    ): LosslessOperationOutput {
        val safeDur = durationMs.coerceIn(2_000L, 20_000L)
        val safeFps = fps.coerceIn(10, 30)
        val sampleSteps = ((safeDur / 250L).toInt()).coerceIn(8, 36)
        val framesA = mutableListOf<Bitmap>()
        val framesB = mutableListOf<Bitmap>()

        val mmrA = MediaMetadataRetriever()
        val mmrB = MediaMetadataRetriever()
        return try {
            mmrA.setDataSource(context, Uri.parse(beforeUriString))
            mmrB.setDataSource(context, Uri.parse(afterUriString))
            val first = mmrA.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            val isPortrait = (first?.height ?: 720) > (first?.width ?: 1280)
            first?.recycle()
            val outW = if (isPortrait) 720 else 1280
            val outH = if (isPortrait) 1280 else 720

            for (i in 0 until sampleSteps) {
                onProgress(((i * 35) / sampleSteps).coerceIn(2, 35))
                val tUs = ((i.toLong() * safeDur) / sampleSteps.coerceAtLeast(1)) * 1000L
                val rawA = mmrA.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val rawB = mmrB.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (rawA != null && rawB != null) {
                    val sA = Bitmap.createScaledBitmap(rawA, outW, outH, true)
                    val sB = Bitmap.createScaledBitmap(rawB, outW, outH, true)
                    if (sA !== rawA) rawA.recycle()
                    if (sB !== rawB) rawB.recycle()
                    framesA += sA
                    framesB += sB
                } else {
                    rawA?.recycle()
                    rawB?.recycle()
                }
            }
            if (framesA.isEmpty() || framesB.isEmpty()) {
                throw IllegalStateException("تعذر استخراج إطارات المقارنة من أحد الفيديوهين")
            }

            val cairo = runCatching { ResourcesCompat.getFont(context, R.font.cairo) }.getOrNull()
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 6f }
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5A3.toInt(); strokeWidth = 12f }
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBB0A0F1A.toInt() }
            val badgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = outW * 0.032f; textAlign = Paint.Align.CENTER; typeface = cairo ?: Typeface.DEFAULT_BOLD
            }

            canvasEngine.renderCanvasVideoToStorage(
                fileName = "BeforeAfterSplit_${System.currentTimeMillis()}.mp4",
                width = outW,
                height = outH,
                fps = safeFps,
                totalDurationMs = safeDur,
                optionalAudioUri = afterUriString,
                optionalPcmAudio = null,
                saveFolderUri = saveFolderUri,
                onProgress = { pct -> onProgress(35 + (pct * 65) / 100) }
            ) { canvas, timeMs ->
                val progress = (timeMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
                val idx = ((progress * (framesA.size - 1)).toInt()).coerceIn(0, framesA.lastIndex)
                val bmpA = framesA[idx]
                val bmpB = framesB[idx]

                val sweep = 0.5f + 0.38f * cos(progress * 2.0 * PI).toFloat()
                val splitX = (outW * sweep).coerceIn(40f, outW - 40f)

                canvas.drawBitmap(bmpB, 0f, 0f, null)
                canvas.save()
                canvas.clipRect(0f, 0f, splitX, outH.toFloat())
                canvas.drawBitmap(bmpA, 0f, 0f, null)
                canvas.restore()

                canvas.drawLine(splitX, 0f, splitX, outH.toFloat(), glowPaint)
                canvas.drawLine(splitX, 0f, splitX, outH.toFloat(), linePaint)
                canvas.drawCircle(splitX, outH * 0.5f, 22f, glowPaint)
                canvas.drawCircle(splitX, outH * 0.5f, 16f, badgeBg)

                val pad = 24f; val pillW = outW * 0.18f; val pillH = outW * 0.055f
                val leftRect = RectF(pad, pad, pad + pillW, pad + pillH)
                val rightRect = RectF(outW - pad - pillW, pad, outW - pad, pad + pillH)
                canvas.drawRoundRect(leftRect, 14f, 14f, badgeBg)
                canvas.drawRoundRect(rightRect, 14f, 14f, badgeBg)
                canvas.drawText(beforeLabel, leftRect.centerX(), leftRect.centerY() + badgeTxt.textSize * 0.35f, badgeTxt)
                canvas.drawText(afterLabel, rightRect.centerX(), rightRect.centerY() + badgeTxt.textSize * 0.35f, badgeTxt)
            }
        } finally {
            runCatching { mmrA.release() }
            runCatching { mmrB.release() }
            framesA.forEach { if (!it.isRecycled) it.recycle() }
            framesB.forEach { if (!it.isRecycled) it.recycle() }
        }
    }
}
