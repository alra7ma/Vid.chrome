package com.example.feature.audio

import com.example.data.local.audio.AudioDspProcessor
import com.example.data.local.audio.AudioFftAndAnalysisEngine
import com.example.data.local.audio.AudioSynthesizerEngine
import com.example.data.model.AudioAnalysisSummary
import com.example.data.model.AudioTrackItem
import com.example.data.model.BuiltInSfxType
import com.example.data.model.DspChainConfig
import com.example.data.model.PcmAudioBuffer
import com.example.data.model.ProceduralSoundType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

class AudioDspOperationsHelper {

    var rawPcmBuffer: PcmAudioBuffer? = null
        private set

    var processedPcmBuffer: PcmAudioBuffer? = null
        private set

    private val trackBufferCache = LinkedHashMap<String, PcmAudioBuffer>()

    suspend fun processAndAnalyze(
        pcm: PcmAudioBuffer,
        cfg: DspChainConfig,
        updateRaw: Boolean
    ): Pair<PcmAudioBuffer, AudioAnalysisSummary> {
        if (updateRaw) rawPcmBuffer = pcm
        val processed = withContext(Dispatchers.Default) {
            AudioDspProcessor.processChain(pcm, cfg)
        }
        processedPcmBuffer = processed
        val summary = withContext(Dispatchers.Default) {
            AudioFftAndAnalysisEngine.analyzeBuffer(processed)
        }
        return processed to summary
    }

    suspend fun sliceActive(startMs: Long, endMs: Long): PcmAudioBuffer? {
        val cur = processedPcmBuffer ?: return null
        return withContext(Dispatchers.Default) {
            AudioDspProcessor.sliceBuffer(cur, startMs, endMs)
        }
    }

    suspend fun buildRingtoneClip(startMs: Long, endMs: Long): PcmAudioBuffer? {
        val buf = processedPcmBuffer ?: return null
        return withContext(Dispatchers.Default) {
            val sliced = AudioDspProcessor.sliceBuffer(buf, startMs, endMs)
            AudioDspProcessor.applyFadeInOut(sliced, fadeInMs = 150, fadeOutMs = 450)
        }
    }

    fun cacheTrackBuffer(pcm: PcmAudioBuffer, title: String, uriString: String): AudioTrackItem {
        val id = UUID.randomUUID().toString()
        trackBufferCache[id] = pcm
        return AudioTrackItem(
            id = id,
            title = title,
            uriString = uriString,
            durationMs = pcm.durationMs,
            sampleRate = pcm.sampleRate,
            channels = pcm.channels
        )
    }

    fun removeCachedTrack(id: String) {
        trackBufferCache.remove(id)
    }

    suspend fun joinCachedTracks(queue: List<AudioTrackItem>, crossfadeMs: Int): PcmAudioBuffer? {
        val buffers = queue.mapNotNull { trackBufferCache[it.id] }
        if (buffers.size < 2) return null
        return withContext(Dispatchers.Default) {
            AudioDspProcessor.applyAutoCrossfadeJoin(buffers, crossfadeMs = crossfadeMs)
        }
    }

    suspend fun extendLoop(targetMs: Long): PcmAudioBuffer? {
        val buf = processedPcmBuffer ?: return null
        return withContext(Dispatchers.Default) {
            AudioDspProcessor.extendSeamlessLoop(buf, targetDurationMs = targetMs, crossfadeMs = 450)
        }
    }

    suspend fun buildRadioBumper(
        voice: PcmAudioBuffer,
        introSfx: BuiltInSfxType,
        bgType: ProceduralSoundType,
        duckDb: Float
    ): PcmAudioBuffer = withContext(Dispatchers.Default) {
        val sfx = AudioSynthesizerEngine.generateBuiltInSfx(introSfx, voice.sampleRate)
        val padded = AudioDspProcessor.applyAutoCrossfadeJoin(listOf(sfx, voice), crossfadeMs = 200)
        val bed = AudioSynthesizerEngine.generateProceduralSound(
            type = bgType,
            durationMs = (padded.durationMs + 1500L).coerceAtLeast(4000L),
            bpm = 92,
            sampleRate = voice.sampleRate
        )
        AudioDspProcessor.mixWithAutoDucking(
            voice = padded,
            background = bed,
            duckAmountDb = duckDb,
            voiceVolume = 1.0f,
            bgBaseVolume = 0.65f
        )
    }

    suspend fun mixDubbing(voice: PcmAudioBuffer, origAudio: PcmAudioBuffer): PcmAudioBuffer =
        withContext(Dispatchers.Default) {
            AudioDspProcessor.mixWithAutoDucking(
                voice = voice,
                background = origAudio,
                duckAmountDb = -16f,
                voiceVolume = 1.0f,
                bgBaseVolume = 0.55f
            )
        }

    fun computeLiveMeter(posMs: Long): Pair<List<Float>, Float>? {
        val buf = processedPcmBuffer ?: return null
        val startFrame = ((posMs * buf.sampleRate) / 1000L).toInt().coerceIn(0, max(0, buf.frameCount - 1))
        val bands = AudioFftAndAnalysisEngine.compute32BandSpectrum(buf, startFrame, 1024)
        var peak = 0f
        val end = minOf(buf.frameCount, startFrame + 512)
        for (i in startFrame until end) {
            val a = max(abs(buf.left[i]), abs(buf.right[i]))
            if (a > peak) peak = a
        }
        val dbfs = if (peak > 1e-5f) (20f * log10(peak)).coerceIn(-60f, 0f) else -60f
        return bands to dbfs
    }

    fun clear() {
        rawPcmBuffer = null
        processedPcmBuffer = null
        trackBufferCache.clear()
    }
}
