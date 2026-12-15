package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.db.VidyohatekDatabase
import com.example.data.local.stage10.CameraAndSensorTelemetryEngine
import com.example.data.model.SelfieSegMode
import com.example.data.local.stage10.SelfieSegmentationEngine
import com.example.service.ScreenRecordService
import com.example.core.ui.VidyohatekRoadmapStages
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage10CameraRecorderTest {

    @Test
    fun histogramZebraAndSobelFocusPeaking_detectHighlightsAndSharpEdges() {
        val w = 32
        val h = 32
        val yPlane = ByteArray(w * h)
        // Left half dark (20), right half clipped bright white (252) -> strong vertical edge + 50% zebra
        for (y in 0 until h) {
            for (x in 0 until w) {
                yPlane[y * w + x] = if (x >= w / 2) 252.toByte() else 20.toByte()
            }
        }

        val telemetry = CameraAndSensorTelemetryEngine.analyzeLumaHistogramZebraAndSobelFocus(
            yPlane = yPlane,
            width = w,
            height = h,
            enableZebra = true,
            enableFocusPeaking = true,
            zebraThreshold = 245,
            sobelEdgeThreshold = 100,
            generateOverlayBitmap = true
        )

        assertEquals(w * h, telemetry.histogramBins.sum())
        assertEquals(w * h / 2, telemetry.histogramBins[20])
        assertEquals(w * h / 2, telemetry.histogramBins[252])
        assertEquals(50.0f, telemetry.overexposedPercent, 0.5f)
        assertTrue("Expected noticeable Sobel edge energy at sharp vertical boundary", telemetry.meanEdgeEnergy > 25f)
        assertNotNull(telemetry.overlayBitmap)
        telemetry.overlayBitmap?.recycle()
    }

    @Test
    fun voiceAndClapDetector_separatesSilenceVoiceAndImpulseClap() {
        val sampleCount = 1024
        val silence = ShortArray(sampleCount) { 0 }
        val silenceRes = CameraAndSensorTelemetryEngine.detectClapOrVoiceActivity(silence)
        assertFalse(silenceRes.isVoiceActive)
        assertFalse(silenceRes.isClapImpulse)

        // Sustained steady tone (voice level ~0.18 RMS, low crest factor ~1.41)
        val steadyVoice = ShortArray(sampleCount) { i ->
            (sin(2.0 * PI * 220.0 * i / 16000.0) * 8000.0).roundToInt().toShort()
        }
        val voiceRes = CameraAndSensorTelemetryEngine.detectClapOrVoiceActivity(steadyVoice)
        assertTrue("Expected voice activity to trigger scroll", voiceRes.isVoiceActive)
        assertFalse("Steady sine wave should NOT trigger clap impulse", voiceRes.isClapImpulse)

        // Sharp short transient spike (high crest factor > 4)
        val clap = ShortArray(sampleCount) { 80 }
        clap[200] = 30000
        clap[201] = -29000
        clap[202] = 24000
        val clapRes = CameraAndSensorTelemetryEngine.detectClapOrVoiceActivity(clap)
        assertTrue("Expected transient impulse to trigger clap", clapRes.isClapImpulse)
        assertTrue(clapRes.crestFactor >= 3.2f)
    }

    @Test
    fun synthesize1KhzTone_producesAccurate1000HzSineBurst() {
        val sr = 44100
        val pcm = CameraAndSensorTelemetryEngine.synthesize1KhzTone(sampleRateHz = sr, durationMs = 100, frequencyHz = 1000.0)
        assertEquals(4410, pcm.size)

        // Count rising zero crossings in middle steady portion (indices 1000..3400)
        var risingCrossings = 0
        for (i in 1000 until 3400) {
            if (pcm[i - 1] < 0 && pcm[i] >= 0) risingCrossings++
        }
        val windowSec = 2400.0 / sr.toDouble()
        val measuredHz = risingCrossings / windowSec
        assertEquals(1000.0, measuredHz, 25.0)
    }

    @Test
    fun selfieSegmentationComposite_outputsTransparentCutoutAndBlendedModes() {
        val fg = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val bg = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
        }
        val maskW = 16
        val maskH = 16
        val mask = FloatArray(maskW * maskH) { idx ->
            val x = idx % maskW
            if (x < 8) 1.0f else 0.0f // Left half = person, Right half = background
        }

        val cutout = SelfieSegmentationEngine.applyMaskComposite(
            foreground = fg,
            maskConfidences = mask,
            maskWidth = maskW,
            maskHeight = maskH,
            mode = SelfieSegMode.TRANSPARENT_CUTOUT
        )
        assertEquals(255, Color.alpha(cutout.getPixel(2, 8)))
        assertEquals(0, Color.alpha(cutout.getPixel(12, 8)))

        val customReplaced = SelfieSegmentationEngine.applyMaskComposite(
            foreground = fg,
            maskConfidences = mask,
            maskWidth = maskW,
            maskHeight = maskH,
            mode = SelfieSegMode.CUSTOM_BACKGROUND,
            customBackground = bg
        )
        assertEquals(Color.RED, customReplaced.getPixel(2, 8))
        assertEquals(Color.BLUE, customReplaced.getPixel(12, 8))

        fg.recycle()
        bg.recycle()
        cutout.recycle()
        customReplaced.recycle()
    }

    @Test
    fun roomPrompterDao_persistsScriptsAndMultiTakeScenes() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, VidyohatekDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.prompterDao()
            val scriptId = dao.insertScript(
                PrompterScriptEntity(
                    title = "حلقة اختبار الملقن",
                    scrollSpeedWpm = 140,
                    fontSizeSp = 32,
                    mirrorMode = true
                )
            )
            val s1 = dao.insertScene(
                PrompterSceneEntity(scriptId = scriptId, orderIndex = 0, heading = "المقدمة", bodyText = "نص البداية")
            )
            dao.insertScene(
                PrompterSceneEntity(scriptId = scriptId, orderIndex = 1, heading = "الخاتمة", bodyText = "نص الختام")
            )

            val loadedScenes = dao.getScenesOnce(scriptId)
            assertEquals(2, loadedScenes.size)
            assertEquals("المقدمة", loadedScenes[0].heading)

            dao.updateScene(loadedScenes[0].copy(bodyText = "نص محدث"))
            assertEquals("نص محدث", dao.getScenesOnce(scriptId)[0].bodyText)

            dao.deleteSceneById(s1)
            assertEquals(1, dao.getScenesOnce(scriptId).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun manifestAndRoadmap_declareScreenRecordFgsAndCompleteStage10() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val svcInfo = ctx.packageManager.getServiceInfo(
            ComponentName(ctx, ScreenRecordService::class.java),
            PackageManager.GET_META_DATA
        )
        assertNotNull(svcInfo)
        assertTrue(
            (svcInfo.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) != 0
        )

        val stage10 = VidyohatekRoadmapStages.first { it.stageNumber == 10 }
        assertTrue(stage10.isCompleted)
        assertTrue(stage10.title.contains("التصوير"))
    }
}
