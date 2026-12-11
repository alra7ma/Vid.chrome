package com.example.data.player

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer

enum class EqPreset(val labelAr: String) {
    NORMAL("متوازن"),
    CINEMA("سينمائي"),
    NIGHT_DIALOGUE("حوارات ليلية"),
    BASS_BOOST("جهير عميق")
}

data class AudioFxState(
    val isSupported: Boolean = false,
    val loudnessGainMb: Int = 0, // 0..1500 millibels
    val bandCount: Int = 0,
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val bandCenterHz: List<Int> = emptyList(),
    val bandLevelsMb: List<Int> = emptyList(),
    val activePreset: EqPreset = EqPreset.NORMAL
)

class AudioFxController {

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var currentSessionId: Int = 0

    fun attachToSession(audioSessionId: Int): AudioFxState {
        if (audioSessionId <= 0) return AudioFxState(isSupported = false)
        if (audioSessionId != currentSessionId) {
            release()
            currentSessionId = audioSessionId
            runCatching {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply { enabled = false }
            }
            runCatching {
                equalizer = Equalizer(0, audioSessionId).apply { enabled = true }
            }
        }
        return readState(EqPreset.NORMAL, 0)
    }

    fun applyNightDialogueBoost(enabled: Boolean, currentGainMb: Int): AudioFxState {
        val targetGain = if (enabled) maxOf(900, currentGainMb) else 0
        setLoudnessGain(targetGain)
        val preset = if (enabled) EqPreset.NIGHT_DIALOGUE else EqPreset.NORMAL
        return applyPreset(preset, targetGain)
    }

    fun setLoudnessGain(gainMb: Int) {
        val safeGain = gainMb.coerceIn(0, 1500)
        runCatching {
            loudnessEnhancer?.apply {
                setTargetGain(safeGain)
                enabled = safeGain > 0
            }
        }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int, currentPreset: EqPreset, gainMb: Int): AudioFxState {
        runCatching {
            equalizer?.let { eq ->
                val range = eq.bandLevelRange
                val clamped = levelMb.coerceIn(range[0].toInt(), range[1].toInt()).toShort()
                eq.setBandLevel(bandIndex.toShort(), clamped)
            }
        }
        return readState(currentPreset, gainMb)
    }

    fun applyPreset(preset: EqPreset, currentGainMb: Int): AudioFxState {
        runCatching {
            val eq = equalizer ?: return@runCatching
            val bands = eq.numberOfBands.toInt()
            val min = eq.bandLevelRange[0].toInt()
            val max = eq.bandLevelRange[1].toInt()

            for (i in 0 until bands) {
                val freqHz = eq.getCenterFreq(i.toShort()) / 1000
                val target = when (preset) {
                    EqPreset.NORMAL -> 0
                    EqPreset.CINEMA -> when {
                        freqHz < 200 -> (max * 0.45f).toInt()
                        freqHz > 3000 -> (max * 0.35f).toInt()
                        else -> (max * 0.1f).toInt()
                    }
                    EqPreset.NIGHT_DIALOGUE -> when {
                        freqHz < 180 -> (min * 0.55f).toInt() // trim rumble
                        freqHz in 800..4500 -> (max * 0.65f).toInt() // boost speech clarity
                        else -> 0
                    }
                    EqPreset.BASS_BOOST -> when {
                        freqHz < 250 -> (max * 0.8f).toInt()
                        else -> 0
                    }
                }
                eq.setBandLevel(i.toShort(), target.coerceIn(min, max).toShort())
            }
        }
        return readState(preset, currentGainMb)
    }

    private fun readState(preset: EqPreset, gainMb: Int): AudioFxState {
        val eq = equalizer ?: return AudioFxState(isSupported = loudnessEnhancer != null, loudnessGainMb = gainMb)
        return runCatching {
            val count = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val centers = (0 until count).map { eq.getCenterFreq(it.toShort()) / 1000 }
            val levels = (0 until count).map { eq.getBandLevel(it.toShort()).toInt() }
            AudioFxState(
                isSupported = true,
                loudnessGainMb = gainMb,
                bandCount = count,
                minBandLevelMb = range[0].toInt(),
                maxBandLevelMb = range[1].toInt(),
                bandCenterHz = centers,
                bandLevelsMb = levels,
                activePreset = preset
            )
        }.getOrDefault(AudioFxState(isSupported = false))
    }

    fun release() {
        runCatching { loudnessEnhancer?.release() }
        runCatching { equalizer?.release() }
        loudnessEnhancer = null
        equalizer = null
        currentSessionId = 0
    }
}
