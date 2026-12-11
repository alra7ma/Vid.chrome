package com.example.data.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

object AudioSynthesizerEngine {

    /**
     * Generates royalty-free procedural background ambience, noise, metronome, or Lo-Fi beat.
     */
    fun generateProceduralSound(
        type: ProceduralSoundType,
        durationMs: Long,
        bpm: Int = 92,
        sampleRate: Int = 44100
    ): PcmAudioBuffer {
        val sr = sampleRate.coerceIn(16000, 48000)
        val n = ((durationMs.coerceIn(500L, 180_000L) * sr) / 1000L).toInt().coerceAtLeast(1)
        val left = FloatArray(n)
        val right = FloatArray(n)
        val rng = Random(type.ordinal * 997 + bpm)

        when (type) {
            ProceduralSoundType.WHITE_NOISE -> {
                for (i in 0 until n) {
                    left[i] = (rng.nextFloat() * 2f - 1f) * 0.25f
                    right[i] = (rng.nextFloat() * 2f - 1f) * 0.25f
                }
            }
            ProceduralSoundType.BROWN_NOISE -> {
                var lastL = 0f
                var lastR = 0f
                for (i in 0 until n) {
                    val wL = rng.nextFloat() * 2f - 1f
                    val wR = rng.nextFloat() * 2f - 1f
                    lastL = (lastL + 0.025f * wL) / 1.022f
                    lastR = (lastR + 0.025f * wR) / 1.022f
                    left[i] = (lastL * 2.4f).coerceIn(-0.6f, 0.6f)
                    right[i] = (lastR * 2.4f).coerceIn(-0.6f, 0.6f)
                }
            }
            ProceduralSoundType.RAIN_AMBIENCE -> {
                // Filtered pink-ish rain hiss + randomized droplet pops
                var b0L = 0f; var b1L = 0f; var b2L = 0f
                var b0R = 0f; var b1R = 0f; var b2R = 0f
                var dropFreq = 1800f
                var dropEnv = 0f
                var dropPan = 0.5f
                for (i in 0 until n) {
                    val wL = rng.nextFloat() * 2f - 1f
                    val wR = rng.nextFloat() * 2f - 1f
                    b0L = 0.997f * b0L + wL * 0.029f
                    b1L = 0.985f * b1L + wL * 0.032f
                    b2L = 0.950f * b2L + wL * 0.048f
                    b0R = 0.997f * b0R + wR * 0.029f
                    b1R = 0.985f * b1R + wR * 0.032f
                    b2R = 0.950f * b2R + wR * 0.048f

                    if (rng.nextInt(1400) == 0) {
                        dropEnv = 0.28f
                        dropFreq = 900f + rng.nextFloat() * 2100f
                        dropPan = rng.nextFloat()
                    }
                    val dropSig = if (dropEnv > 0.002f) {
                        val s = sin(2.0 * PI * dropFreq * i / sr).toFloat() * dropEnv
                        dropEnv *= 0.9965f
                        s
                    } else 0f

                    val baseL = (b0L + b1L + b2L + wL * 0.04f) * 0.55f
                    val baseR = (b0R + b1R + b2R + wR * 0.04f) * 0.55f
                    left[i] = (baseL + dropSig * (1f - dropPan)).coerceIn(-0.75f, 0.75f)
                    right[i] = (baseR + dropSig * dropPan).coerceIn(-0.75f, 0.75f)
                }
            }
            ProceduralSoundType.METRONOME -> {
                val safeBpm = bpm.coerceIn(40, 220)
                val samplesPerBeat = ((60.0 / safeBpm) * sr).toInt().coerceAtLeast(sr / 10)
                for (i in 0 until n) {
                    val beatIdx = i / samplesPerBeat
                    val posInBeat = i % samplesPerBeat
                    val isDownbeat = beatIdx % 4 == 0
                    val durSamples = (sr * 0.045).toInt()
                    if (posInBeat < durSamples) {
                        val t = posInBeat.toFloat() / sr.toFloat()
                        val env = exp(-t * 85f)
                        val freq = if (isDownbeat) 1320.0 else 880.0
                        val amp = if (isDownbeat) 0.75f else 0.52f
                        val sig = sin(2.0 * PI * freq * t).toFloat() * env * amp
                        left[i] = sig
                        right[i] = sig
                    }
                }
            }
            ProceduralSoundType.LOFI_CHORDS_BEAT -> {
                // Warm Rhodes minor-9th progression + gentle boom-bap groove + vinyl warmth
                val safeBpm = bpm.coerceIn(60, 120)
                val beatSec = 60.0 / safeBpm
                val samplesPerBeat = (beatSec * sr).toInt().coerceAtLeast(1)
                val chordsHz = listOf(
                    doubleArrayOf(293.66, 349.23, 440.00, 523.25, 659.25), // Dm9
                    doubleArrayOf(196.00, 246.94, 349.23, 440.00, 659.25), // G13
                    doubleArrayOf(261.63, 329.63, 392.00, 493.88, 587.33), // Cmaj9
                    doubleArrayOf(220.00, 261.63, 329.63, 392.00, 493.88)  // Am7
                )
                var vinylCrackle = 0f
                for (i in 0 until n) {
                    val tSec = i.toDouble() / sr
                    val totalBeat = (tSec / beatSec).toInt()
                    val chord = chordsHz[(totalBeat / 4) % chordsHz.size]
                    val beatLocalSec = (i % (samplesPerBeat * 4)).toDouble() / sr
                    val chordEnv = min(1.0, beatLocalSec / 0.08) * exp(-beatLocalSec * 0.75)

                    var pad = 0.0
                    chord.forEachIndexed { idx, f ->
                        val detune = 1.0 + (idx - 2) * 0.0012
                        val tone = sin(2.0 * PI * f * detune * tSec) + 0.18 * sin(4.0 * PI * f * tSec)
                        pad += tone
                    }
                    val padSample = (pad / chord.size) * chordEnv * 0.34

                    // Kick on beat 0 & 2.5, soft snare on beat 1 & 3, subtle hat on 8ths
                    val posBeat = i % samplesPerBeat
                    val eighthPos = i % max(1, samplesPerBeat / 2)
                    val bInBar = totalBeat % 4
                    val tBeat = posBeat.toDouble() / sr
                    val kick = if (bInBar == 0 || bInBar == 2) {
                        val kFreq = 120.0 * exp(-tBeat * 28.0) + 46.0
                        sin(2.0 * PI * kFreq * tBeat) * exp(-tBeat * 14.0) * 0.55
                    } else 0.0
                    val snare = if (bInBar == 1 || bInBar == 3) {
                        val nEnv = exp(-tBeat * 22.0)
                        ((rng.nextDouble() * 2.0 - 1.0) * 0.5 + sin(2.0 * PI * 195.0 * tBeat) * 0.5) * nEnv * 0.24
                    } else 0.0
                    val hat = (rng.nextDouble() * 2.0 - 1.0) * exp(-(eighthPos.toDouble() / sr) * 55.0) * 0.08

                    if (rng.nextInt(1800) == 0) vinylCrackle = 0.06f
                    val dust = ((rng.nextFloat() * 2f - 1f) * 0.005f) + vinylCrackle
                    vinylCrackle *= 0.85f

                    val widthOsc = 0.07f * sin(2.0 * PI * 0.35 * tSec).toFloat()
                    val mono = (padSample + kick + snare + hat + dust).toFloat()
                    left[i] = tanh((mono * (1f + widthOsc)) * 1.1f).coerceIn(-0.92f, 0.92f)
                    right[i] = tanh((mono * (1f - widthOsc)) * 1.1f).coerceIn(-0.92f, 0.92f)
                }
            }
        }

        return AudioDspProcessor.applyFadeInOut(
            PcmAudioBuffer(left, right, sr, 2),
            fadeInMs = 35,
            fadeOutMs = 80
        )
    }

    /**
     * Synthesizes built-in royalty-free Studio Sound Effects (SFX).
     */
    fun generateBuiltInSfx(
        sfx: BuiltInSfxType,
        sampleRate: Int = 44100
    ): PcmAudioBuffer {
        val sr = sampleRate.coerceIn(16000, 48000)
        val n = ((sfx.durationMs * sr) / 1000L).toInt().coerceAtLeast(1)
        val left = FloatArray(n)
        val right = FloatArray(n)
        val rng = Random(sfx.ordinal * 131 + 17)

        when (sfx) {
            BuiltInSfxType.WHOOSH -> {
                var lpL = 0f; var lpR = 0f
                for (i in 0 until n) {
                    val u = i.toFloat() / n
                    val env = sin(u * PI).toFloat().pow(1.4f)
                    val alpha = 0.04f + env * 0.42f
                    val wL = rng.nextFloat() * 2f - 1f
                    val wR = rng.nextFloat() * 2f - 1f
                    lpL += alpha * (wL - lpL)
                    lpR += alpha * (wR - lpR)
                    val panL = cos(u * PI * 0.5).toFloat() * 1.15f
                    val panR = sin(u * PI * 0.5).toFloat() * 1.15f
                    left[i] = (lpL * env * panL).coerceIn(-0.9f, 0.9f)
                    right[i] = (lpR * env * panR).coerceIn(-0.9f, 0.9f)
                }
            }
            BuiltInSfxType.RISER -> {
                var phase = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n
                    val freq = 95.0 * 2.0.pow(u * 4.2) // rises ~4 octaves
                    phase += 2.0 * PI * freq / sr
                    val saw = ((phase / (2.0 * PI)) % 1.0) * 2.0 - 1.0
                    val noise = (rng.nextDouble() * 2.0 - 1.0) * 0.35
                    val env = (u.pow(1.7) * (1.0 - max(0.0, (u - 0.94) / 0.06))).toFloat()
                    val sig = ((saw * 0.6 + noise) * env * 0.7).toFloat()
                    left[i] = sig
                    right[i] = sig
                }
            }
            BuiltInSfxType.IMPACT -> {
                var phase = 0.0
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val freq = 140.0 * exp(-t * 9.5) + 34.0
                    phase += 2.0 * PI * freq / sr
                    val sub = sin(phase) * exp(-t * 3.4)
                    val transient = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 32.0) * 0.55
                    val sig = tanh(((sub * 0.85 + transient) * 1.35).toFloat())
                    left[i] = sig
                    right[i] = sig
                }
            }
            BuiltInSfxType.BELL_DING -> {
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val s = sin(2.0 * PI * 1046.5 * t) * exp(-t * 4.5) +
                        0.45 * sin(2.0 * PI * 2093.0 * t) * exp(-t * 6.5) +
                        0.25 * sin(2.0 * PI * 3136.0 * t) * exp(-t * 9.0)
                    val sig = (s * 0.45).toFloat()
                    left[i] = sig
                    right[i] = sig
                }
            }
            BuiltInSfxType.GLITCH_ZAP -> {
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val step = ((i / (sr / 45)) % 5)
                    val f = 180.0 + step * 310.0 + (rng.nextDouble() * 140.0)
                    val sq = if (sin(2.0 * PI * f * t) > 0) 0.5f else -0.5f
                    val env = exp(-t * 4.5).toFloat()
                    left[i] = if (i % 7 < 4) sq * env else 0f
                    right[i] = if (i % 5 < 3) -sq * env else 0f
                }
            }
            BuiltInSfxType.APPLAUSE_CHIME -> {
                // Bright celebratory major chord arpeggio + sparkle shimmer
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.5, 1318.5)
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    var sum = 0.0
                    notes.forEachIndexed { idx, freq ->
                        val onset = idx * 0.085
                        if (t >= onset) {
                            val dt = t - onset
                            sum += sin(2.0 * PI * freq * dt) * exp(-dt * 2.4)
                        }
                    }
                    val sig = (sum * 0.28).toFloat().coerceIn(-0.9f, 0.9f)
                    left[i] = sig
                    right[i] = sig
                }
            }
            BuiltInSfxType.KEYBOARD_CLICKS -> {
                val clickSpacing = sr / 8
                for (i in 0 until n) {
                    val pos = i % clickSpacing
                    val t = pos.toDouble() / sr
                    if (t < 0.018) {
                        val f = 1700.0 + ((i / clickSpacing) % 4) * 260.0
                        val sig = (sin(2.0 * PI * f * t) * exp(-t * 280.0) * 0.65 +
                            (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 350.0) * 0.35).toFloat()
                        left[i] = sig
                        right[i] = sig
                    }
                }
            }
            BuiltInSfxType.CAMERA_SHUTTER -> {
                val half = n / 2
                for (i in 0 until n) {
                    val local = if (i < half) i else i - half
                    val t = local.toDouble() / sr
                    val env = exp(-t * 190.0)
                    val sig = ((rng.nextDouble() * 2.0 - 1.0) * 0.55 + sin(2.0 * PI * (if (i < half) 2400.0 else 1850.0) * t) * 0.45) * env
                    left[i] = sig.toFloat()
                    right[i] = sig.toFloat()
                }
            }
            BuiltInSfxType.SUCCESS_CHORD -> {
                val freqs = doubleArrayOf(587.33, 880.0, 1174.66) // D5 - A5 - D6
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    var s = 0.0
                    freqs.forEachIndexed { idx, f ->
                        val onset = idx * 0.06
                        if (t >= onset) {
                            val dt = t - onset
                            s += sin(2.0 * PI * f * dt) * exp(-dt * 3.8)
                        }
                    }
                    val sig = (s * 0.32).toFloat()
                    left[i] = sig
                    right[i] = sig
                }
            }
            BuiltInSfxType.UI_POP -> {
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val f = 420.0 + 480.0 * (i.toDouble() / n)
                    val sig = (sin(2.0 * PI * f * t) * exp(-t * 22.0) * 0.7).toFloat()
                    left[i] = sig
                    right[i] = sig
                }
            }
        }
        return AudioDspProcessor.applyFadeInOut(
            PcmAudioBuffer(left, right, sr, 2),
            fadeInMs = 5,
            fadeOutMs = 20
        )
    }
}
