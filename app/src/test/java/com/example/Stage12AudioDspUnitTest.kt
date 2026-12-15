package com.example

import com.example.data.local.audio.AudioDspProcessor
import com.example.data.local.audio.AudioFftAndAnalysisEngine
import com.example.data.model.HumNotchMode
import com.example.data.model.MonoFixMode
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.StereoProcessMode
import com.example.data.local.editor.AudioSyncEngine
import com.example.data.local.stage8.BeatSyncDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class Stage12AudioDspUnitTest {

    private fun sine(
        freqHz: Double,
        durationMs: Long = 1000L,
        amp: Float = 0.5f,
        sampleRate: Int = 44100
    ): PcmAudioBuffer {
        val n = ((durationMs * sampleRate) / 1000L).toInt()
        val ch = FloatArray(n) { i -> (amp * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat() }
        return PcmAudioBuffer(ch, ch.copyOf(), sampleRate, 2)
    }

    private fun rms(samples: FloatArray, start: Int = 0, end: Int = samples.size): Double {
        val s = start.coerceIn(0, samples.size)
        val e = end.coerceIn(s, samples.size)
        if (e <= s) return 0.0
        var sq = 0.0
        for (i in s until e) sq += samples[i] * samples[i]
        return sqrt(sq / (e - s))
    }

    // 1. PCM Silence Remover
    @Test
    fun pcmSilenceRemover_removesLongQuietGapsWhilePreservingContinuousSpeech() {
        val sr = 44100
        val continuous = sine(320.0, 1200L, amp = 0.45f, sampleRate = sr)
        val untouched = AudioDspProcessor.removeSilence(continuous, thresholdDb = -40f, minSilenceMs = 280)
        assertTrue(abs(untouched.durationMs - continuous.durationMs) <= 40L)

        // Inject 900ms interior silence inside 2200ms audio
        val withGap = sine(320.0, 2200L, amp = 0.45f, sampleRate = sr)
        for (i in (sr * 6 / 10) until (sr * 15 / 10)) {
            withGap.left[i] = 0.0002f
            withGap.right[i] = 0.0002f
        }
        val trimmed = AudioDspProcessor.removeSilence(withGap, thresholdDb = -40f, minSilenceMs = 300)
        assertTrue("Expected duration reduced by >650ms, was ${trimmed.durationMs}", trimmed.durationMs < withGap.durationMs - 650L)

        // All-silence guard does not produce empty crash
        val allSilent = PcmAudioBuffer(FloatArray(sr), FloatArray(sr), sr, 2)
        val safeSilent = AudioDspProcessor.removeSilence(allSilent, thresholdDb = -40f, minSilenceMs = 300)
        assertEquals(sr, safeSilent.frameCount)
    }

    // 2. Auto Crossfade Join
    @Test
    fun autoCrossfadeJoin_computesExactOverlapLengthAndSmoothBoundary() {
        val c1 = sine(250.0, 1000L, amp = 0.5f)
        val c2 = sine(500.0, 1000L, amp = 0.5f)
        val c3 = sine(750.0, 1000L, amp = 0.5f)
        val joined = AudioDspProcessor.applyAutoCrossfadeJoin(listOf(c1, c2, c3), crossfadeMs = 200)
        // 3 * 1000 - 2 * 200 = 2600ms
        assertEquals(2600L, joined.durationMs)

        // Step discontinuity at crossfade start/end must stay small & bounded
        val seamStart = ((800L * 44100L) / 1000L).toInt()
        val maxStep = (seamStart until seamStart + 400).maxOf { i -> abs(joined.left[i] - joined.left[i - 1]) }
        assertTrue("Expected smooth equal-power transition without spike, maxStep=$maxStep", maxStep < 0.15f)
    }

    // 3. De-Click / De-Pop filter
    @Test
    fun deClickDePop_repairsSuddenImpulseSpikesWhileLeavingSmoothSignalIntact() {
        val sig = sine(220.0, 500L, amp = 0.12f)
        val cleanBefore = rms(sig.left)
        sig.left[5000] = 0.96f
        sig.left[5001] = -0.94f
        sig.right[5000] = 0.96f

        val repaired = AudioDspProcessor.applyDeClickDePop(sig, strength = 1.0f)
        assertTrue("Impulse spike at 5000 must drop below 0.3", abs(repaired.left[5000]) < 0.30f)
        // Unaffected region preserves original sine amplitude closely
        val intactRms = rms(repaired.left, 10000, 18000)
        assertEquals(cleanBefore, intactRms, 0.025)
    }

    // 4. Beat Peak Detection & Slide Alignment
    @Test
    fun beatPeakDetector_detects90And140BpmAndHandlesSilenceSafely() {
        fun buildPulseTrain(bpm: Int, durationSec: Int): PcmAudioBuffer {
            val sr = 44100
            val periodSec = 60.0 / bpm
            val n = sr * durationSec
            val l = FloatArray(n) { i ->
                val t = i.toDouble() / sr
                val phase = t % periodSec
                val env = if (phase < 0.07) exp(-phase * 50.0) else 0.0
                (0.9 * env * sin(2.0 * PI * 80.0 * t)).toFloat()
            }
            return PcmAudioBuffer(l, l.copyOf(), sr, 2)
        }

        val beat90 = BeatSyncDetector.detectBeatsFromPcm(buildPulseTrain(90, 8))
        assertTrue("Expected ~90 BPM, got ${beat90.detectedBpm}", abs(beat90.detectedBpm - 90) <= 10)
        assertTrue(beat90.beatTimestampsMs.size >= 5)

        val beat140 = BeatSyncDetector.detectBeatsFromPcm(buildPulseTrain(140, 8))
        assertTrue("Expected ~140 BPM, got ${beat140.detectedBpm}", abs(beat140.detectedBpm - 140) <= 14)

        val aligned = BeatSyncDetector.alignSlideDurationsToBeats(4, beat140.beatTimestampsMs)
        assertEquals(4, aligned.size)
        assertTrue(aligned.all { it in 900L..4_500L })

        val silentBeats = BeatSyncDetector.detectBeatsFromPcm(PcmAudioBuffer(FloatArray(44100), FloatArray(44100), 44100, 2))
        assertTrue(silentBeats.beatTimestampsMs.isEmpty())
    }

    // 5. FFT & Spectral Noise Subtraction
    @Test
    fun fftRoundtripSpectrumAndSpectralNoiseSubtraction_reduceBackgroundNoise() {
        // Exact FFT -> IFFT roundtrip test
        val nFft = 256
        val re = FloatArray(nFft) { i -> sin(2.0 * PI * 7.0 * i / nFft).toFloat() }
        val orig = re.copyOf()
        val im = FloatArray(nFft)
        AudioFftAndAnalysisEngine.fft(re, im, inverse = false)
        // Magnitude should peak cleanly at bin 7 (and mirror 249)
        val mag7 = sqrt(re[7] * re[7] + im[7] * im[7])
        assertTrue(mag7 > 100f)

        AudioFftAndAnalysisEngine.fft(re, im, inverse = true)
        for (i in 0 until nFft) {
            assertEquals(orig[i], re[i], 0.001f)
            assertEquals(0f, im[i], 0.001f)
        }

        // Spectral Noise Subtraction on speech + broadband floor
        val sr = 44100
        val rng = Random(123)
        val l = FloatArray(sr * 2) { i ->
            val floor = (rng.nextFloat() * 2f - 1f) * 0.035f
            val voice = if (i in (sr * 7 / 10)..(sr * 15 / 10)) (0.55f * sin(2.0 * PI * 520.0 * i / sr)).toFloat() else 0f
            (floor + voice).coerceIn(-1f, 1f)
        }
        val noisy = PcmAudioBuffer(l, l.copyOf(), sr, 2)
        val cleaned = AudioDspProcessor.applySpectralNoiseSubtraction(noisy, strength = 0.9f)

        val noiseBefore = rms(noisy.left, 2000, sr / 2)
        val noiseAfter = rms(cleaned.left, 2000, sr / 2)
        val speechAfter = rms(cleaned.left, sr * 8 / 10, sr * 14 / 10)
        assertTrue("Noise floor must drop sharply ($noiseAfter vs $noiseBefore)", noiseAfter < noiseBefore * 0.55)
        assertTrue("Speech energy must remain strong ($speechAfter)", speechAfter > 0.28)
    }

    // 6. IIR Notch 50Hz / 60Hz Electrical Hum
    @Test
    fun iirHumNotch_attenuates50HzAnd60HzWhilePassing1kHz() {
        val hum50 = sine(50.0, 1200L, amp = 0.6f)
        val hum60 = sine(60.0, 1200L, amp = 0.6f)
        val clean1k = sine(1000.0, 1200L, amp = 0.6f)

        val out50 = AudioDspProcessor.applyIirHumNotch(hum50, HumNotchMode.HZ_50)
        val out60 = AudioDspProcessor.applyIirHumNotch(hum60, HumNotchMode.HZ_60)
        val outBoth50 = AudioDspProcessor.applyIirHumNotch(hum50, HumNotchMode.BOTH_50_60)
        val outBoth60 = AudioDspProcessor.applyIirHumNotch(hum60, HumNotchMode.BOTH_50_60)
        val out1k = AudioDspProcessor.applyIirHumNotch(clean1k, HumNotchMode.BOTH_50_60)

        assertTrue(rms(out50.left, 6000) < rms(hum50.left, 6000) * 0.12)
        assertTrue(rms(out60.left, 6000) < rms(hum60.left, 6000) * 0.12)
        assertTrue(rms(outBoth50.left, 6000) < rms(hum50.left, 6000) * 0.15)
        assertTrue(rms(outBoth60.left, 6000) < rms(hum60.left, 6000) * 0.15)
        assertTrue(rms(out1k.left, 6000) > rms(clean1k.left, 6000) * 0.88)
    }

    // 7. De-Esser 5kHz - 8kHz
    @Test
    fun deEsser_reduces6500HzSibilanceWithoutCutting400HzVowel() {
        val sibilance = sine(6500.0, 800L, amp = 0.7f)
        val vowel = sine(400.0, 800L, amp = 0.5f)

        val deEssedSib = AudioDspProcessor.applyDeEsser(sibilance, strength = 1.0f)
        val deEssedVowel = AudioDspProcessor.applyDeEsser(vowel, strength = 1.0f)

        assertTrue(rms(deEssedSib.left, 2000) < rms(sibilance.left, 2000) * 0.75)
        assertTrue(rms(deEssedVowel.left, 2000) > rms(vowel.left, 2000) * 0.94)
    }

    // 8. Mid-Side Stereo (Karaoke L-R cancel with Bass < 140Hz preservation + Center Vocal Boost)
    @Test
    fun midSideStereo_cancelsCenterVocalsPreservesBassAndSideAndBoostsMid() {
        val sr = 44100
        val centerVocal = sine(1000.0, 1000L, amp = 0.45f, sampleRate = sr)
        val centerBass = sine(75.0, 1000L, amp = 0.45f, sampleRate = sr)
        val sideL = FloatArray(sr) { i -> (0.35f * sin(2.0 * PI * 2400.0 * i / sr)).toFloat() }
        val sideOnly = PcmAudioBuffer(sideL, FloatArray(sr) { -sideL[it] }, sr, 2)

        val karaokeVocal = AudioDspProcessor.applyMidSideStereo(centerVocal, StereoProcessMode.KARAOKE_VOCAL_REMOVE)
        val karaokeBass = AudioDspProcessor.applyMidSideStereo(centerBass, StereoProcessMode.KARAOKE_VOCAL_REMOVE)
        val karaokeSide = AudioDspProcessor.applyMidSideStereo(sideOnly, StereoProcessMode.KARAOKE_VOCAL_REMOVE)

        assertTrue("Centered 1kHz vocal should be strongly attenuated", rms(karaokeVocal.left, 4000) < rms(centerVocal.left, 4000) * 0.18)
        assertTrue("Sub-140Hz centered bass should be largely preserved", rms(karaokeBass.left, 4000) > rms(centerBass.left, 4000) * 0.65)
        assertTrue("Stereo side signal should survive karaoke cancel", rms(karaokeSide.left, 4000) > rms(sideOnly.left, 4000) * 0.95)

        val boostedCenter = AudioDspProcessor.applyMidSideStereo(centerVocal, StereoProcessMode.CENTER_VOCAL_BOOST)
        assertTrue("Center vocal boost must amplify Mid signal", rms(boostedCenter.left, 4000) > rms(centerVocal.left, 4000) * 1.25)
    }

    // 9. K-Weighted LUFS Loudness & Normalization
    @Test
    fun kWeightedLufs_measuresSilenceAndNormalizesAccuratelyToTargets() {
        val silent = PcmAudioBuffer(FloatArray(44100), FloatArray(44100), 44100, 2)
        assertEquals(-70f, AudioFftAndAnalysisEngine.measureKWeightedLufs(silent), 0.1f)

        val quiet = sine(1000.0, 1500L, amp = 0.04f)
        val lufs14 = AudioDspProcessor.normalizeLoudnessLufs(quiet, targetLufs = -14f, limiterCeilingDb = -0.5f)
        val lufs12 = AudioDspProcessor.normalizeLoudnessLufs(quiet, targetLufs = -12f, limiterCeilingDb = -0.5f)

        assertEquals(-14f, AudioFftAndAnalysisEngine.measureKWeightedLufs(lufs14), 0.8f)
        assertEquals(-12f, AudioFftAndAnalysisEngine.measureKWeightedLufs(lufs12), 0.8f)
    }

    // 10. Compressor + Brickwall Limiter & Clipping Detector
    @Test
    fun compressorAndBrickwallLimiter_enforceCeilingAndCompressLoudPeaks() {
        val hotSignal = sine(500.0, 1000L, amp = 1.4f)
        val ceilingDb = -1.0f
        val ceilingLin = 10f.pow(ceilingDb / 20f)

        val limited = AudioDspProcessor.applyCompressorAndLimiter(
            buffer = hotSignal,
            compressorEnabled = true,
            thresholdDb = -18f,
            ratio = 4.0f,
            limiterCeilingDb = ceilingDb
        )
        val maxOut = maxOf(limited.left.maxOf { abs(it) }, limited.right.maxOf { abs(it) })
        assertTrue("Brickwall limiter must strictly hold <= $ceilingLin, got $maxOut", maxOut <= ceilingLin + 0.0005f)

        // Verify clipping detector reports exact clipped count when >= 0.992f
        val clipTest = sine(440.0, 400L, amp = 0.3f)
        for (k in 1000 until 1035) clipTest.left[k] = 0.999f
        val clipReport = AudioFftAndAnalysisEngine.detectClipping(clipTest)
        assertTrue(clipReport.hasClipping)
        assertEquals(35, clipReport.clippedSamplesCount)
    }

    // 11. Dual-Mono Fix
    @Test
    fun dualMonoFix_autoDetectsDeadChannelAndRespectsExplicitModes() {
        val sr = 44100
        val active = FloatArray(sr / 2) { i -> (0.4f * sin(2.0 * PI * 440.0 * i / sr)).toFloat() }
        val dead = FloatArray(sr / 2)

        val deadRight = PcmAudioBuffer(active.copyOf(), dead.copyOf(), sr, 2)
        val fixedRight = AudioDspProcessor.applyDualMonoFix(deadRight, MonoFixMode.AUTO_DETECT)
        assertEquals(rms(active), rms(fixedRight.right), 0.001)

        val deadLeft = PcmAudioBuffer(dead.copyOf(), active.copyOf(), sr, 2)
        val fixedLeft = AudioDspProcessor.applyDualMonoFix(deadLeft, MonoFixMode.AUTO_DETECT)
        assertEquals(rms(active), rms(fixedLeft.left), 0.001)

        // Stereo balanced audio should stay unchanged under AUTO_DETECT
        val stereo = PcmAudioBuffer(active.copyOf(), FloatArray(sr / 2) { active[it] * 0.6f }, sr, 2)
        val unchanged = AudioDspProcessor.applyDualMonoFix(stereo, MonoFixMode.AUTO_DETECT)
        assertTrue(rms(unchanged.left) > rms(unchanged.right) * 1.4)

        // Explicit override copies right -> left
        val forced = AudioDspProcessor.applyDualMonoFix(stereo, MonoFixMode.RIGHT_TO_DUAL_MONO)
        assertEquals(rms(stereo.right), rms(forced.left), 0.001)
    }

    // 12. Audio Sync Cross-Correlation
    @Test
    fun audioSyncCrossCorrelation_recoversPositiveNegativeZeroAndRejectsSilence() {
        val len = 250 // 2.5s @ 10ms bins
        val ref = FloatArray(len) { idx ->
            val t = idx.toFloat()
            exp(-((t - 70f) * (t - 70f)) / 15f) + 0.7f * exp(-((t - 150f) * (t - 150f)) / 12f)
        }

        // Exact 0ms lag
        val resZero = AudioSyncEngine.computeBestLagMs(ref, ref.copyOf(), binMs = 10L, maxShiftMs = 1_000L)
        assertEquals(0L, resZero.offsetMs)
        assertTrue(resZero.confidence > 0.98f)

        // +350ms shift
        val shiftedPos = FloatArray(len) { idx -> if (idx + 35 in 0 until len) ref[idx + 35] else 0f }
        val resPos = AudioSyncEngine.computeBestLagMs(ref, shiftedPos, binMs = 10L, maxShiftMs = 1_000L)
        assertEquals(350L, resPos.offsetMs)
        assertTrue(resPos.confidence > 0.85f)

        // -240ms shift
        val shiftedNeg = FloatArray(len) { idx -> if (idx - 24 in 0 until len) ref[idx - 24] else 0f }
        val resNeg = AudioSyncEngine.computeBestLagMs(ref, shiftedNeg, binMs = 10L, maxShiftMs = 1_000L)
        assertEquals(-240L, resNeg.offsetMs)
        assertTrue(resNeg.confidence > 0.85f)

        // Empty / silent input yields zero offset and zero confidence
        val emptyRes = AudioSyncEngine.computeBestLagMs(FloatArray(100), FloatArray(100), binMs = 10L)
        assertEquals(0L, emptyRes.offsetMs)
        assertEquals(0f, emptyRes.confidence, 0.001f)
    }
}
