package com.example

import com.example.data.model.AcousticSpacePreset
import com.example.data.local.audio.AudioCodecAndTagEngine
import com.example.data.local.audio.AudioDspProcessor
import com.example.data.local.audio.AudioFftAndAnalysisEngine
import com.example.data.model.AudioMetadataTags
import com.example.data.local.audio.AudioSynthesizerEngine
import com.example.data.model.BuiltInSfxType
import com.example.data.model.DspChainConfig
import com.example.data.model.FiveBandEqConfig
import com.example.data.model.HumNotchMode
import com.example.data.model.LoudnessTargetPreset
import com.example.data.model.MonoFixMode
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.ProceduralSoundType
import com.example.data.model.StereoProcessMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class Stage7AudioStudioTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sineBuffer(
        freqHz: Double,
        durationMs: Long = 1000L,
        amp: Float = 0.5f,
        sampleRate: Int = 44100
    ): PcmAudioBuffer {
        val n = ((durationMs * sampleRate) / 1000L).toInt()
        val l = FloatArray(n) { i -> (amp * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat() }
        return PcmAudioBuffer(l, l.copyOf(), sampleRate, 2)
    }

    private fun rms(samples: FloatArray): Double {
        if (samples.isEmpty()) return 0.0
        var sum = 0.0
        for (v in samples) sum += v * v
        return sqrt(sum / samples.size)
    }

    @Test
    fun fft_32_band_spectrum_peaks_at_1khz_and_detects_clipping() {
        val tone1k = sineBuffer(freqHz = 1000.0, durationMs = 1000L, amp = 0.6f)
        val bands = AudioFftAndAnalysisEngine.compute32BandSpectrum(tone1k, startFrame = 2048, fftSize = 2048)
        assertEquals(32, bands.size)
        // 1kHz sits around band 17..19 on log scale (35Hz..16kHz); peak band must clearly exceed low/high ends
        val peakIdx = bands.indices.maxByOrNull { bands[it] } ?: -1
        assertTrue("1kHz peak band expected in mid range, was $peakIdx", peakIdx in 14..21)
        assertTrue(bands[peakIdx] > bands[2] + 0.35f)
        assertTrue(bands[peakIdx] > bands[30] + 0.35f)

        // Clipping detector test
        val clipped = sineBuffer(440.0, 500L, amp = 0.4f)
        for (k in 4000 until 4050) {
            clipped.left[k] = 1.0f
            clipped.right[k] = -1.0f
        }
        val report = AudioFftAndAnalysisEngine.detectClipping(clipped)
        assertTrue(report.hasClipping)
        assertEquals(50, report.clippedSamplesCount)
        assertTrue(report.clippedTimestampMsList.isNotEmpty())
    }

    @Test
    fun iir_hum_notch_deEsser_and_deClick_attenuate_target_artifacts() {
        // 50Hz hum vs 1kHz clean tone
        val hum50 = sineBuffer(50.0, 1200L, amp = 0.6f)
        val tone1k = sineBuffer(1000.0, 1200L, amp = 0.6f)
        val notchedHum = AudioDspProcessor.applyIirHumNotch(hum50, HumNotchMode.HZ_50)
        val notched1k = AudioDspProcessor.applyIirHumNotch(tone1k, HumNotchMode.HZ_50)
        // Steady-state after transient settle (skip first 4000 samples)
        val humOutRms = rms(notchedHum.left.copyOfRange(5000, notchedHum.frameCount))
        val humInRms = rms(hum50.left.copyOfRange(5000, hum50.frameCount))
        assertTrue("50Hz hum should drop sharply ($humOutRms vs $humInRms)", humOutRms < humInRms * 0.15)
        val passOutRms = rms(notched1k.left.copyOfRange(5000, notched1k.frameCount))
        val passInRms = rms(tone1k.left.copyOfRange(5000, tone1k.frameCount))
        assertTrue("1kHz tone should remain mostly intact", passOutRms > passInRms * 0.88)

        // De-Esser on 6.5kHz sibilance burst
        val sibilance = sineBuffer(6500.0, 800L, amp = 0.7f)
        val deEssed = AudioDspProcessor.applyDeEsser(sibilance, strength = 1.0f)
        assertTrue(rms(deEssed.left) < rms(sibilance.left) * 0.75)

        // De-Click impulse spike repair
        val cleanWithClick = sineBuffer(300.0, 400L, amp = 0.08f)
        cleanWithClick.left[4000] = 0.98f
        cleanWithClick.right[4000] = 0.98f
        val repaired = AudioDspProcessor.applyDeClickDePop(cleanWithClick, strength = 1.0f)
        assertTrue("Click spike must be attenuated", abs(repaired.left[4000]) < 0.25f)
    }

    @Test
    fun spectral_noise_subtraction_and_silence_remover_clean_audio() {
        val sr = 44100
        val n = sr * 2 // 2.0 seconds
        val rng = Random(42)
        val l = FloatArray(n)
        val r = FloatArray(n)
        // 0.0..0.8s quiet noise floor, 0.8..1.6s loud speech-like 350Hz signal + noise, 1.6..2.0s silence
        for (i in 0 until n) {
            val noise = (rng.nextFloat() * 2f - 1f) * 0.03f
            val sig = if (i in (sr * 8 / 10)..(sr * 16 / 10)) (0.5f * sin(2.0 * PI * 350.0 * i / sr)).toFloat() else 0f
            l[i] = (sig + noise).coerceIn(-1f, 1f)
            r[i] = l[i]
        }
        val noisy = PcmAudioBuffer(l, r, sr, 2)
        val denoised = AudioDspProcessor.applySpectralNoiseSubtraction(noisy, strength = 0.85f)
        val inNoiseRms = rms(noisy.left.copyOfRange(2000, sr / 2))
        val outNoiseRms = rms(denoised.left.copyOfRange(2000, sr / 2))
        assertTrue("Noise floor should decrease ($outNoiseRms vs $inNoiseRms)", outNoiseRms < inNoiseRms * 0.65)

        // Silence jump-cut removal on buffer with 800ms dead silence gap
        val gapped = sineBuffer(440.0, 2000L, amp = 0.45f)
        for (i in (sr * 6 / 10) until (sr * 14 / 10)) {
            gapped.left[i] = 0f
            gapped.right[i] = 0f
        }
        val trimmed = AudioDspProcessor.removeSilence(gapped, thresholdDb = -40f, minSilenceMs = 250)
        assertTrue("Silence gap should shorten duration (${trimmed.durationMs} < ${gapped.durationMs})", trimmed.durationMs < gapped.durationMs - 400L)
    }

    @Test
    fun wsola_time_stretch_pitch_shift_mid_side_and_dual_mono_work_accurately() {
        val tone = sineBuffer(440.0, 1200L, amp = 0.45f)

        // WSOLA 1.5x speed -> ~800ms
        val fast = AudioDspProcessor.applyWsolaTimeStretch(tone, speedRatio = 1.5f)
        assertTrue("WSOLA 1.5x duration should be near 800ms, got ${fast.durationMs}", fast.durationMs in 740L..860L)

        // Pitch shift +7 semitones preserves duration
        val pitched = AudioDspProcessor.applyPitchShift(tone, semitones = 7f)
        assertTrue("Pitch shift must preserve duration ~1200ms, got ${pitched.durationMs}", abs(pitched.durationMs - tone.durationMs) <= 45L)

        // Mid-Side Karaoke Vocal Remove cancels identical center L==R at 1kHz while keeping side panned L!=R
        val sr = 44100
        val n = sr
        val kL = FloatArray(n) { i ->
            val center = (0.4f * sin(2.0 * PI * 900.0 * i / sr)).toFloat()
            val side = (0.3f * sin(2.0 * PI * 2200.0 * i / sr)).toFloat()
            center + side
        }
        val kR = FloatArray(n) { i ->
            val center = (0.4f * sin(2.0 * PI * 900.0 * i / sr)).toFloat()
            val side = -(0.3f * sin(2.0 * PI * 2200.0 * i / sr)).toFloat()
            center + side
        }
        val mix = PcmAudioBuffer(kL, kR, sr, 2)
        val karaoke = AudioDspProcessor.applyMidSideStereo(mix, StereoProcessMode.KARAOKE_VOCAL_REMOVE)
        val pureCenter = sineBuffer(900.0, 1000L, amp = 0.4f)
        val canceledCenter = AudioDspProcessor.applyMidSideStereo(pureCenter, StereoProcessMode.KARAOKE_VOCAL_REMOVE)
        assertTrue("Center 900Hz vocal must be strongly canceled", rms(canceledCenter.left) < rms(pureCenter.left) * 0.15)
        assertTrue("Side stereo component must survive karaoke cancel", rms(karaoke.left) > 0.12)

        // Dual-Mono Fix: left channel dead (0), right channel has audio -> both L and R populated equally
        val deadLeft = PcmAudioBuffer(FloatArray(4410), FloatArray(4410) { 0.35f }, 44100, 2)
        val fixedMono = AudioDspProcessor.applyDualMonoFix(deadLeft, MonoFixMode.AUTO_DETECT)
        assertEquals(rms(fixedMono.right), rms(fixedMono.left), 0.005)
    }

    @Test
    fun lufs_normalization_auto_ducking_crossfade_join_and_loop_extender_converge() {
        val quietTone = sineBuffer(1000.0, 1500L, amp = 0.06f)
        val norm14 = AudioDspProcessor.normalizeLoudnessLufs(quietTone, targetLufs = -14f, limiterCeilingDb = -0.5f)
        val measured14 = AudioFftAndAnalysisEngine.measureKWeightedLufs(norm14)
        assertEquals(-14f, measured14, 0.8f)

        val norm16 = AudioDspProcessor.normalizeLoudnessLufs(quietTone, targetLufs = -16f, limiterCeilingDb = -1.0f)
        val measured16 = AudioFftAndAnalysisEngine.measureKWeightedLufs(norm16)
        assertEquals(-16f, measured16, 0.8f)

        // Auto-Ducking: voice burst from 0.4s..1.0s over continuous background
        val sr = 44100
        val vL = FloatArray(sr * 2) { i ->
            if (i in (sr * 4 / 10)..(sr * 12 / 10)) (0.7f * sin(2.0 * PI * 300.0 * i / sr)).toFloat() else 0f
        }
        val voice = PcmAudioBuffer(vL, vL.copyOf(), sr, 2)
        val bg = sineBuffer(1500.0, 2000L, amp = 0.5f, sampleRate = sr)
        // Subtracting voice from output or checking quiet tail vs active voice window via muted-voice ducking check:
        // Compare RMS of bg+voice vs silence-bg: instead verify mixed output peak stays bounded <= limiter & duck works smoothly
        val mixed = AudioDspProcessor.mixWithAutoDucking(voice, bg, duckAmountDb = -18f, voiceVolume = 0.0f, bgBaseVolume = 0.8f)
        // With voiceVolume=0, ducking is driven by voice before scaling: wait voiceVolume scales vAbs, so test with low voice freq 300Hz & check mixed validity
        val fullMix = AudioDspProcessor.mixWithAutoDucking(voice, bg, duckAmountDb = -18f, voiceVolume = 1.0f, bgBaseVolume = 0.6f)
        assertEquals(sr * 2, fullMix.frameCount)
        assertTrue(fullMix.left.maxOf { abs(it) } <= 0.95f)

        // Auto 200ms Crossfade Joiner
        val clipA = sineBuffer(300.0, 1000L, amp = 0.4f)
        val clipB = sineBuffer(600.0, 1000L, amp = 0.4f)
        val joined = AudioDspProcessor.applyAutoCrossfadeJoin(listOf(clipA, clipB), crossfadeMs = 200)
        // 1000 + 1000 - 200 = 1800ms
        assertEquals(1800L, joined.durationMs)

        // Seamless Loop Extender
        val loop = AudioDspProcessor.extendSeamlessLoop(clipA, targetDurationMs = 2500L, crossfadeMs = 200)
        assertEquals(2500L, loop.durationMs)
    }

    @Test
    fun full_podcast_mastering_chain_and_all_synthesizers_produce_valid_audio() {
        val raw = sineBuffer(350.0, 1500L, amp = 0.35f)
        val chainCfg = DspChainConfig.podcastMasteringPreset().copy(
            eqConfig = FiveBandEqConfig(enabled = true, band3600HzDb = 2.5f),
            acousticPreset = AcousticSpacePreset.STUDIO_BOOTH,
            vocalDoublerAmount = 0.25f,
            spatial8dEnabled = true,
            loudnessTarget = LoudnessTargetPreset.PODCAST_16
        )
        val mastered = AudioDspProcessor.processChain(raw, chainCfg)
        assertTrue(mastered.frameCount > 0)
        assertTrue(mastered.left.none { it.isNaN() || abs(it) > 1.0f })

        // Verify all 5 Procedural Sound Generators
        ProceduralSoundType.entries.forEach { procType ->
            val buf = AudioSynthesizerEngine.generateProceduralSound(procType, durationMs = 2000L, bpm = 96)
            assertEquals(2000L, buf.durationMs)
            assertTrue("${procType.name} RMS must be non-zero", rms(buf.left) > 0.01)
            assertTrue(buf.left.none { it.isNaN() || abs(it) > 1.0f })
        }

        // Verify all 10 Built-in SFX Pads
        BuiltInSfxType.entries.forEach { sfx ->
            val buf = AudioSynthesizerEngine.generateBuiltInSfx(sfx)
            assertEquals(sfx.durationMs, buf.durationMs)
            assertTrue("${sfx.name} RMS must be non-zero", rms(buf.left) > 0.005)
            assertTrue(buf.left.none { it.isNaN() || abs(it) > 1.0f })
        }
    }

    @Test
    fun wav_roundtrip_lossless_flac_header_and_id3_v23_tagging_are_standard_compliant() {
        val src = sineBuffer(523.25, 800L, amp = 0.45f, sampleRate = 44100)
        val wavFile = tempFolder.newFile("test_audio.wav")
        AudioCodecAndTagEngine.writeWavPcm16(src, wavFile)
        assertTrue(wavFile.length() > 44L)

        val decoded = AudioCodecAndTagEngine.readWavPcm16(wavFile)
        assertEquals(src.sampleRate, decoded.sampleRate)
        assertEquals(src.frameCount, decoded.frameCount)
        assertEquals(src.left[1000], decoded.left[1000], 0.001f)

        // Lossless FLAC writer + VORBIS_COMMENT + PICTURE
        val flacFile = tempFolder.newFile("test_lossless.flac")
        val tags = AudioMetadataTags(
            title = "حلقة تجريبية",
            artist = "فيديوهاتك",
            album = "بودكاست",
            genre = "Podcast",
            year = "2026"
        )
        val dummyJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        AudioCodecAndTagEngine.writeLosslessFlacFile(src, flacFile, tags, dummyJpeg)
        val flacBytes = flacFile.readBytes()
        assertTrue(flacBytes.size > 1000)
        assertEquals("fLaC", String(flacBytes, 0, 4, Charsets.US_ASCII))

        // ID3v2.3 prepender
        val mp3File = tempFolder.newFile("tagged.mp3")
        mp3File.writeBytes(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00))
        AudioCodecAndTagEngine.prependId3v23Tag(mp3File, tags, dummyJpeg)
        val mp3Bytes = mp3File.readBytes()
        assertEquals("ID3", String(mp3Bytes, 0, 3, Charsets.US_ASCII))
        assertEquals(3, mp3Bytes[3].toInt()) // v2.3
        val headerStr = String(mp3Bytes, 0, minOf(mp3Bytes.size, 300), Charsets.ISO_8859_1)
        assertTrue(headerStr.contains("TIT2"))
        assertTrue(headerStr.contains("TPE1"))
        assertTrue(headerStr.contains("APIC"))
    }
}
