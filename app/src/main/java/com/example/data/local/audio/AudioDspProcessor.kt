package com.example.data.local.audio

import com.example.data.model.AcousticSpacePreset
import com.example.data.model.DspChainConfig
import com.example.data.model.FiveBandEqConfig
import com.example.data.model.HumNotchMode
import com.example.data.model.LoudnessTargetPreset
import com.example.data.model.MonoFixMode
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.StereoProcessMode
import kotlin.math.abs
import kotlin.math.pow

object AudioDspProcessor {

    /**
     * Executes full non-destructive DSP processing chain in studio-correct order.
     */
    fun processChain(
        input: PcmAudioBuffer,
        config: DspChainConfig,
        onProgress: (Float) -> Unit = {}
    ): PcmAudioBuffer {
        var cur = input.copyBuffer()
        onProgress(0.05f)

        if (config.monoFixMode != MonoFixMode.OFF) {
            cur = applyDualMonoFix(cur, config.monoFixMode)
        }
        onProgress(0.12f)

        if (config.deClickStrength > 0.02f) {
            cur = applyDeClickDePop(cur, config.deClickStrength)
        }
        if (config.humNotchMode != HumNotchMode.OFF) {
            cur = applyIirHumNotch(cur, config.humNotchMode)
        }
        onProgress(0.24f)

        if (config.spectralNoiseStrength > 0.02f) {
            cur = applySpectralNoiseSubtraction(cur, config.spectralNoiseStrength)
        }
        onProgress(0.38f)

        if (config.removeSilenceEnabled) {
            cur = removeSilence(cur, config.silenceThresholdDb, config.minSilenceMs)
        }
        onProgress(0.48f)

        if (abs(config.pitchSemitones) > 0.08f) {
            cur = applyPitchShift(cur, config.pitchSemitones)
        }
        if (abs(config.speedRatio - 1.0f) > 0.02f) {
            cur = applyWsolaTimeStretch(cur, config.speedRatio)
        }
        onProgress(0.62f)

        if (config.stereoMode != StereoProcessMode.OFF) {
            cur = applyMidSideStereo(cur, config.stereoMode)
        }
        if (config.eqConfig.enabled) {
            cur = applyFiveBandEq(cur, config.eqConfig)
        }
        if (config.deEsserStrength > 0.02f) {
            cur = applyDeEsser(cur, config.deEsserStrength)
        }
        onProgress(0.75f)

        if (config.acousticPreset != AcousticSpacePreset.NONE) {
            cur = applyAcousticSpace(cur, config.acousticPreset)
        }
        if (config.vocalDoublerAmount > 0.02f) {
            cur = applyVocalDoubler(cur, config.vocalDoublerAmount)
        }
        if (config.spatial8dEnabled) {
            cur = applySpatial8d(cur, config.spatial8dRateHz)
        }
        onProgress(0.86f)

        if (abs(config.gainDb) > 0.1f) {
            val g = 10f.pow(config.gainDb / 20f)
            for (i in 0 until cur.frameCount) {
                cur.left[i] *= g
                cur.right[i] *= g
            }
        }
        if (config.compressorEnabled || config.limiterCeilingDb < 0f) {
            cur = applyCompressorAndLimiter(
                buffer = cur,
                compressorEnabled = config.compressorEnabled,
                thresholdDb = config.compThresholdDb,
                ratio = config.compRatio,
                limiterCeilingDb = config.limiterCeilingDb
            )
        }

        if (config.loudnessTarget != LoudnessTargetPreset.OFF) {
            cur = normalizeLoudnessLufs(cur, config.loudnessTarget.targetLufs, config.limiterCeilingDb)
        }

        if (config.fadeInMs > 0 || config.fadeOutMs > 0) {
            cur = applyFadeInOut(cur, config.fadeInMs, config.fadeOutMs)
        }
        onProgress(1f)
        return cur
    }

    fun resampleBuffer(buffer: PcmAudioBuffer, targetSampleRate: Int): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.resampleBuffer(buffer, targetSampleRate)

    fun sliceBuffer(buffer: PcmAudioBuffer, startMs: Long, endMs: Long): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.sliceBuffer(buffer, startMs, endMs)

    fun applyAutoCrossfadeJoin(clips: List<PcmAudioBuffer>, crossfadeMs: Int = 200): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.applyAutoCrossfadeJoin(clips, crossfadeMs)

    fun extendSeamlessLoop(source: PcmAudioBuffer, targetDurationMs: Long, crossfadeMs: Int = 450): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.extendSeamlessLoop(source, targetDurationMs, crossfadeMs)

    fun removeSilence(buffer: PcmAudioBuffer, thresholdDb: Float = -42f, minSilenceMs: Int = 320): PcmAudioBuffer =
        AudioDspSpectralAndNoise.removeSilence(buffer, thresholdDb, minSilenceMs)

    fun applySpectralNoiseSubtraction(buffer: PcmAudioBuffer, strength: Float = 0.55f): PcmAudioBuffer =
        AudioDspSpectralAndNoise.applySpectralNoiseSubtraction(buffer, strength)

    fun applyIirHumNotch(buffer: PcmAudioBuffer, mode: HumNotchMode): PcmAudioBuffer =
        AudioDspSpectralAndNoise.applyIirHumNotch(buffer, mode)

    fun applyDeEsser(buffer: PcmAudioBuffer, strength: Float = 0.55f): PcmAudioBuffer =
        AudioDspSpectralAndNoise.applyDeEsser(buffer, strength)

    fun applyDeClickDePop(buffer: PcmAudioBuffer, strength: Float = 0.5f): PcmAudioBuffer =
        AudioDspSpectralAndNoise.applyDeClickDePop(buffer, strength)

    fun applyMidSideStereo(buffer: PcmAudioBuffer, mode: StereoProcessMode): PcmAudioBuffer =
        AudioDspFilters.applyMidSideStereo(buffer, mode)

    fun applyDualMonoFix(buffer: PcmAudioBuffer, mode: MonoFixMode): PcmAudioBuffer =
        AudioDspFilters.applyDualMonoFix(buffer, mode)

    fun applyWsolaTimeStretch(buffer: PcmAudioBuffer, speedRatio: Float): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.applyWsolaTimeStretch(buffer, speedRatio)

    fun applyPitchShift(buffer: PcmAudioBuffer, semitones: Float): PcmAudioBuffer =
        AudioDspTimePitchAndLufs.applyPitchShift(buffer, semitones)

    fun applyFiveBandEq(buffer: PcmAudioBuffer, eq: FiveBandEqConfig): PcmAudioBuffer =
        AudioDspFilters.applyFiveBandEq(buffer, eq)

    fun applyAcousticSpace(buffer: PcmAudioBuffer, preset: AcousticSpacePreset): PcmAudioBuffer =
        AudioDspFilters.applyAcousticSpace(buffer, preset)

    fun applyVocalDoubler(buffer: PcmAudioBuffer, amount: Float = 0.5f): PcmAudioBuffer =
        AudioDspFilters.applyVocalDoubler(buffer, amount)

    fun applySpatial8d(buffer: PcmAudioBuffer, rateHz: Float = 0.18f, width: Float = 1.35f): PcmAudioBuffer =
        AudioDspFilters.applySpatial8d(buffer, rateHz, width)

    fun applyCompressorAndLimiter(
        buffer: PcmAudioBuffer,
        compressorEnabled: Boolean = true,
        thresholdDb: Float = -18f,
        ratio: Float = 3.5f,
        limiterCeilingDb: Float = -1.0f
    ): PcmAudioBuffer =
        AudioDspFilters.applyCompressorAndLimiter(buffer, compressorEnabled, thresholdDb, ratio, limiterCeilingDb)

    fun normalizeLoudnessLufs(
        buffer: PcmAudioBuffer,
        targetLufs: Float,
        limiterCeilingDb: Float = -1.0f
    ): PcmAudioBuffer =
        AudioDspFilters.normalizeLoudnessLufs(buffer, targetLufs, limiterCeilingDb)

    fun mixWithAutoDucking(
        voice: PcmAudioBuffer,
        background: PcmAudioBuffer,
        duckAmountDb: Float = -14f,
        voiceVolume: Float = 1.0f,
        bgBaseVolume: Float = 0.65f
    ): PcmAudioBuffer =
        AudioDspFilters.mixWithAutoDucking(voice, background, duckAmountDb, voiceVolume, bgBaseVolume)

    fun applyFadeInOut(buffer: PcmAudioBuffer, fadeInMs: Int, fadeOutMs: Int): PcmAudioBuffer =
        AudioDspFilters.applyFadeInOut(buffer, fadeInMs, fadeOutMs)
}
