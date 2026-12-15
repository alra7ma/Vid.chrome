package com.example.data.local.audio

import android.content.Context
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioMetadataTags
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.EncodedAudioOutput
import com.example.data.model.PcmAudioBuffer
import java.io.File

class AudioCodecAndTagEngine(context: Context) {

    private val decoder = AudioDecoderAndResampler(context)
    private val encoder = AudioEncoderAndExportEngine(context)

    suspend fun decodeUriToPcm(
        uriString: String,
        maxDurationMs: Long = 240_000L
    ): Result<PcmAudioBuffer> = decoder.decodeUriToPcm(uriString, maxDurationMs)

    suspend fun encodeAndSaveAudio(
        buffer: PcmAudioBuffer,
        baseName: String,
        format: AudioExportFormat,
        bitrateOption: AudioBitrateOption,
        sampleRateOption: AudioSampleRateOption,
        tags: AudioMetadataTags = AudioMetadataTags(),
        isRingtone: Boolean = false,
        saveFolderUri: String = ""
    ): Result<EncodedAudioOutput> = encoder.encodeAndSaveAudio(
        buffer = buffer,
        baseName = baseName,
        format = format,
        bitrateOption = bitrateOption,
        sampleRateOption = sampleRateOption,
        tags = tags,
        isRingtone = isRingtone,
        saveFolderUri = saveFolderUri
    )

    companion object {
        fun writeWavPcm16(buffer: PcmAudioBuffer, outFile: File) =
            AudioTagReadWriteEngine.writeWavPcm16(buffer, outFile)

        fun readWavPcm16(file: File): PcmAudioBuffer =
            AudioTagReadWriteEngine.readWavPcm16(file)

        fun writeLosslessFlacFile(
            buffer: PcmAudioBuffer,
            outFile: File,
            tags: AudioMetadataTags = AudioMetadataTags(),
            coverJpeg: ByteArray? = null
        ) = AudioTagReadWriteEngine.writeLosslessFlacFile(buffer, outFile, tags, coverJpeg)

        fun prependId3v23Tag(mp3File: File, tags: AudioMetadataTags, coverJpeg: ByteArray? = null) =
            AudioTagReadWriteEngine.prependId3v23Tag(mp3File, tags, coverJpeg)
    }
}
