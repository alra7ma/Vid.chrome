package com.example.service

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.view.Surface
import com.example.data.model.ScreenRecordAudioSource
import com.example.data.model.ScreenRecordConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal class ScreenRecordEncoderSession(
    private val serviceScope: CoroutineScope,
    private val isRunning: AtomicBoolean,
    private val isPaused: AtomicBoolean
) {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoEncoder: MediaCodec? = null
    private var videoInputSurface: Surface? = null
    private var audioEncoder: MediaCodec? = null
    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()

    private var pauseOffsetUs = 0L
    private var pauseStartedNs = 0L
    private var baseStartNs = 0L
    private var firstVideoPtsUs = -1L
    private var lastWrittenVideoPtsUs = -1L
    private val stopDrainRequested = AtomicBoolean(false)
    private var videoDrainJob: Job? = null
    private var audioCaptureJob: Job? = null

    @SuppressLint("MissingPermission")
    fun start(
        projection: MediaProjection,
        targetW: Int,
        targetH: Int,
        densityDpi: Int,
        config: ScreenRecordConfig,
        outFile: File
    ) {
        mediaProjection = projection
        pauseOffsetUs = 0L
        pauseStartedNs = 0L
        firstVideoPtsUs = -1L
        lastWrittenVideoPtsUs = -1L
        stopDrainRequested.set(false)
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, config.resolution.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val vEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        vEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = vEncoder.createInputSurface()
        vEncoder.start()
        videoEncoder = vEncoder
        videoInputSurface = surface

        val hasAudio = config.audioSource != ScreenRecordAudioSource.MUTE &&
            !(config.audioSource == ScreenRecordAudioSource.INTERNAL_SYSTEM && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (hasAudio) setupAudioCapture(projection, config.audioSource)

        virtualDisplay = projection.createVirtualDisplay(
            "VidyohatekScreenRec", targetW, targetH, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null
        )

        baseStartNs = System.nanoTime()
        isRunning.set(true)
        startMuxerLoops(hasAudio)
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioCapture(projection: MediaProjection, source: ScreenRecordAudioSource) {
        val sampleRate = 44100
        val audioFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aEnc.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aEnc.start()
        audioEncoder = aEnc

        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)

        if (source == ScreenRecordAudioSource.MICROPHONE || source == ScreenRecordAudioSource.MIC_AND_INTERNAL) {
            micRecord = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
                ).apply { startRecording() }
            }.getOrNull()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (source == ScreenRecordAudioSource.INTERNAL_SYSTEM || source == ScreenRecordAudioSource.MIC_AND_INTERNAL)
        ) {
            val captureCfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val fmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            internalRecord = runCatching {
                AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 2)
                    .setAudioPlaybackCaptureConfig(captureCfg)
                    .build().apply { startRecording() }
            }.getOrNull()
        }
    }

    private fun startMuxerLoops(expectAudioTrack: Boolean) {
        val vEnc = videoEncoder ?: return
        videoDrainJob = serviceScope.launch {
            val bufferInfo = MediaCodec.BufferInfo()
            while (isActive && (isRunning.get() || stopDrainRequested.get())) {
                val outIdx = vEnc.dequeueOutputBuffer(bufferInfo, 12_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(muxerLock) {
                        if (videoTrackIndex == -1) videoTrackIndex = muxer?.addTrack(vEnc.outputFormat) ?: -1
                        maybeStartMuxerLocked(expectAudioTrack)
                    }
                    outIdx >= 0 -> {
                        val encodedBuf = vEnc.getOutputBuffer(outIdx)
                        if (encodedBuf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && !isPaused.get()) {
                            synchronized(muxerLock) {
                                if (muxerStarted && videoTrackIndex >= 0) {
                                    encodedBuf.position(bufferInfo.offset)
                                    encodedBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    val encoderPts = bufferInfo.presentationTimeUs
                                    val computedPts = if (encoderPts > 0L) {
                                        if (firstVideoPtsUs < 0L) firstVideoPtsUs = encoderPts
                                        (encoderPts - firstVideoPtsUs - pauseOffsetUs).coerceAtLeast(0L)
                                    } else {
                                        ((System.nanoTime() - baseStartNs) / 1000L - pauseOffsetUs).coerceAtLeast(0L)
                                    }
                                    val monotonicPts = maxOf(computedPts, lastWrittenVideoPtsUs + 1L)
                                    lastWrittenVideoPtsUs = monotonicPts
                                    bufferInfo.presentationTimeUs = monotonicPts
                                    muxer?.writeSampleData(videoTrackIndex, encodedBuf, bufferInfo)
                                }
                            }
                        }
                        vEnc.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        }

        val aEnc = audioEncoder
        if (expectAudioTrack && aEnc != null) {
            audioCaptureJob = serviceScope.launch { runAudioCaptureLoop(aEnc, expectAudioTrack) }
        }
    }

    private suspend fun runAudioCaptureLoop(aEnc: MediaCodec, expectAudioTrack: Boolean) {
        val pcmChunk = ShortArray(1024)
        val internalChunk = ShortArray(1024)
        val byteChunk = ByteArray(pcmChunk.size * 2)
        val outInfo = MediaCodec.BufferInfo()
        var totalSamplesEncoded = 0L

        while (serviceScope.isActive && isRunning.get()) {
            if (isPaused.get()) { delay(40); continue }
            val micCount = micRecord?.read(pcmChunk, 0, pcmChunk.size) ?: 0
            val intCount = internalRecord?.read(internalChunk, 0, internalChunk.size) ?: 0
            val count = maxOf(micCount, intCount)

            if (count > 0) {
                for (i in 0 until count) {
                    val m = if (i < micCount) pcmChunk[i].toInt() else 0
                    val s = if (i < intCount) internalChunk[i].toInt() else 0
                    val mixed = when {
                        micCount > 0 && intCount > 0 -> ((m + s) * 0.7f).roundToInt()
                        intCount > 0 -> s
                        else -> m
                    }.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    byteChunk[i * 2] = (mixed and 0xFF).toByte()
                    byteChunk[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
                }
                val inIdx = aEnc.dequeueInputBuffer(8_000L)
                if (inIdx >= 0) {
                    val inBuf = aEnc.getInputBuffer(inIdx)
                    inBuf?.clear()
                    inBuf?.put(byteChunk, 0, count * 2)
                    aEnc.queueInputBuffer(inIdx, 0, count * 2, (totalSamplesEncoded * 1_000_000L) / 44100L, 0)
                    totalSamplesEncoded += count
                }
            } else delay(10)

            while (true) {
                val outIdx = aEnc.dequeueOutputBuffer(outInfo, 0L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(muxerLock) {
                        if (audioTrackIndex == -1) audioTrackIndex = muxer?.addTrack(aEnc.outputFormat) ?: -1
                        maybeStartMuxerLocked(expectAudioTrack)
                    }
                    outIdx >= 0 -> {
                        val outBuf = aEnc.getOutputBuffer(outIdx)
                        if (outBuf != null && (outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && outInfo.size > 0) {
                            synchronized(muxerLock) {
                                if (muxerStarted && audioTrackIndex >= 0) {
                                    outBuf.position(outInfo.offset)
                                    outBuf.limit(outInfo.offset + outInfo.size)
                                    muxer?.writeSampleData(audioTrackIndex, outBuf, outInfo)
                                }
                            }
                        }
                        aEnc.releaseOutputBuffer(outIdx, false)
                    }
                    else -> break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked(expectAudioTrack: Boolean) {
        if (muxerStarted) return
        val ready = if (expectAudioTrack) videoTrackIndex >= 0 && audioTrackIndex >= 0 else videoTrackIndex >= 0
        if (ready) { muxer?.start(); muxerStarted = true }
    }

    fun markPaused() { pauseStartedNs = System.nanoTime() }
    fun markResumed() { if (pauseStartedNs > 0L) pauseOffsetUs += (System.nanoTime() - pauseStartedNs) / 1000L }

    fun currentElapsedMs(): Long = if (isPaused.get()) {
        ((pauseStartedNs - baseStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
    } else {
        ((System.nanoTime() - baseStartNs) / 1_000_000L - pauseOffsetUs / 1000L).coerceAtLeast(0L)
    }

    suspend fun signalStopAndCleanup() {
        stopDrainRequested.set(true)
        runCatching { videoEncoder?.signalEndOfInputStream() }
        withTimeoutOrNull(2_500L) {
            videoDrainJob?.join()
            audioCaptureJob?.join()
        }
        stopDrainRequested.set(false)
        videoDrainJob?.cancel()
        audioCaptureJob?.cancel()
        cleanup()
    }

    fun cleanup() {
        runCatching { virtualDisplay?.release() }; virtualDisplay = null
        runCatching { micRecord?.stop() }; runCatching { micRecord?.release() }; micRecord = null
        runCatching { internalRecord?.stop() }; runCatching { internalRecord?.release() }; internalRecord = null
        runCatching { videoEncoder?.stop() }; runCatching { videoEncoder?.release() }; videoEncoder = null
        runCatching { videoInputSurface?.release() }; videoInputSurface = null
        runCatching { audioEncoder?.stop() }; runCatching { audioEncoder?.release() }; audioEncoder = null
        synchronized(muxerLock) {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
        }
        runCatching { mediaProjection?.stop() }; mediaProjection = null
    }
}
