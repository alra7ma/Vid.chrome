package com.example.feature.audio

import androidx.compose.runtime.Immutable
import com.example.data.model.AudioAnalysisSummary
import com.example.data.model.AudioBitrateOption
import com.example.data.model.AudioExportFormat
import com.example.data.model.AudioMetadataTags
import com.example.data.model.AudioSampleRateOption
import com.example.data.model.AudioTrackItem
import com.example.data.model.AudiogramVisualStyle
import com.example.data.model.BuiltInSfxType
import com.example.data.model.DspChainConfig
import com.example.data.model.ProceduralSoundType
import com.example.data.model.RecorderTelemetry

enum class AudioStudioTab(val titleAr: String) {
    EXTRACT_CONVERT("استخراج وتحويل"),
    CLEAN_MASTER("تنظيف وماسترينج"),
    CUT_JOIN_BUMPER("قص ودمج وبامبر"),
    RECORDER_TTS("تسجيل ودبلجة وTTS"),
    GENERATE_AUDIOGRAM("مولدات وAudiogram")
}

@Immutable
data class AudioStudioUiState(
    val selectedTab: AudioStudioTab = AudioStudioTab.EXTRACT_CONVERT,
    val sourceLabel: String = "لم يتم تحميل ملف بعد",
    val sourceUriString: String = "",
    val hasActiveAudio: Boolean = false,
    val analysis: AudioAnalysisSummary? = null,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val playbackDurationMs: Long = 0L,
    val liveSpectrum32: List<Float> = List(32) { 0f },
    val liveDbfs: Float = -60f,
    val dspConfig: DspChainConfig = DspChainConfig(),
    val metadataTags: AudioMetadataTags = AudioMetadataTags(),
    val exportFormat: AudioExportFormat = AudioExportFormat.M4A_AAC,
    val bitrateOption: AudioBitrateOption = AudioBitrateOption.KBPS_192,
    val sampleRateOption: AudioSampleRateOption = AudioSampleRateOption.HZ_44100,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val ringtoneStartMs: Long = 0L,
    val joinQueue: List<AudioTrackItem> = emptyList(),
    val autoCrossfadeMs: Int = 200,
    val loopTargetSec: Int = 60,
    val bumperIntroSfx: BuiltInSfxType = BuiltInSfxType.WHOOSH,
    val bumperBgType: ProceduralSoundType = ProceduralSoundType.LOFI_CHORDS_BEAT,
    val bumperDuckDb: Float = -14f,
    val recorderTelemetry: RecorderTelemetry = RecorderTelemetry(),
    val voiceoverVideoUri: String = "",
    val voiceoverVideoTitle: String = "",
    val isDubbingRecording: Boolean = false,
    val muteVideoDuringDubbing: Boolean = true,
    val mixVideoOriginalAudio: Boolean = true,
    val ttsText: String = "أهلاً بكم في استوديو فيديوهاتك لإنتاج الصوت والبودكاست بجودة احترافية.",
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val proceduralType: ProceduralSoundType = ProceduralSoundType.LOFI_CHORDS_BEAT,
    val proceduralDurationSec: Int = 15,
    val proceduralBpm: Int = 92,
    val audiogramTitle: String = "حلقة بودكاست جديدة",
    val audiogramSubtitle: String = "تم الإنتاج باستوديو فيديوهاتك",
    val audiogramStyle: AudiogramVisualStyle = AudiogramVisualStyle.BARS_SPECTRUM,
    val audiogramAccentHex: Long = 0xFF00E5A3L,
    val busyMessage: String? = null,
    val statusMessage: String? = null,
    val lastExportedUri: String = "",
    val lastExportedName: String = ""
)
