package com.example.data.model

import kotlinx.serialization.Serializable

enum class AudioExportFormat(
    val ext: String,
    val mimeType: String,
    val labelAr: String
) {
    M4A_AAC("m4a", "audio/mp4", "M4A / AAC (مثالي وعالي التوافق)"),
    MP3("mp3", "audio/mpeg", "MP3 (موسيقى وبودكاست)"),
    WAV("wav", "audio/wav", "WAV (غير مضغوط PCM 16-bit)"),
    FLAC("flac", "audio/flac", "FLAC (جودة أصلية بدون فقد)"),
    OGG("ogg", "audio/ogg", "OGG (مضغوط مفتوح المصدر)")
}

enum class AudioBitrateOption(val kbps: Int, val labelAr: String) {
    KBPS_96(96, "96 kbps"),
    KBPS_128(128, "128 kbps"),
    KBPS_192(192, "192 kbps"),
    KBPS_256(256, "256 kbps"),
    KBPS_320(320, "320 kbps")
}

enum class AudioSampleRateOption(val hz: Int, val labelAr: String) {
    HZ_22050(22050, "22.05 kHz"),
    HZ_44100(44100, "44.1 kHz (CD)"),
    HZ_48000(48000, "48.0 kHz (فيديو/استوديو)")
}

enum class HumNotchMode(val labelAr: String) {
    OFF("إيقاف"),
    HZ_50("طنين 50Hz (العالم/العرب)"),
    HZ_60("طنين 60Hz (أمريكا/الخليج)"),
    BOTH_50_60("مزدوج 50Hz + 60Hz")
}

enum class StereoProcessMode(val labelAr: String) {
    OFF("ستيريو أصلي"),
    KARAOKE_VOCAL_REMOVE("كاريوكي: عزل الصوت وإبقاء الموسيقى"),
    CENTER_VOCAL_BOOST("تعزيز الصوت البشري بالمنتصف (Mid Boost)")
}

enum class MonoFixMode(val labelAr: String) {
    OFF("تلقائي (بدون تعديل)"),
    AUTO_DETECT("كشف وإصلاح أحادي القناة تلقائياً"),
    LEFT_TO_DUAL_MONO("نسخ القناة اليسرى إلى L+R"),
    RIGHT_TO_DUAL_MONO("نسخ القناة اليمنى إلى L+R")
}

enum class LoudnessTargetPreset(val targetLufs: Float, val labelAr: String) {
    OFF(0f, "بدون تطبيع LUFS"),
    YOUTUBE_14(-14f, "يوتيوب (-14 LUFS)"),
    TIKTOK_12(-12f, "تيك توك وريلز (-12 LUFS)"),
    PODCAST_16(-16f, "بودكاست (-16 LUFS)")
}

enum class AcousticSpacePreset(val labelAr: String) {
    NONE("بدون صدى (جاف)"),
    SMALL_ROOM("غرفة صغيرة دافئة"),
    STUDIO_BOOTH("كابينة بودكاست"),
    CONCERT_HALL("قاعة حفلات واسعة"),
    MOSQUE_CATHEDRAL("صدى قبة/مسجد"),
    CAR_CABIN("مقصورة سيارة"),
    VINTAGE_RADIO("راديو قديم (300-3400Hz)")
}

enum class ProceduralSoundType(val labelAr: String, val subtitleAr: String) {
    RAIN_AMBIENCE("مطر طبيعي هادئ", "مطر مستمر مع قطرات متناثرة للاسترخاء"),
    WHITE_NOISE("ضوضاء بيضاء (White Noise)", "تغطية تشتت التركيز والنوم"),
    BROWN_NOISE("ضوضاء بنية عميقة (Brown)", "ترددات منخفضة مريحة للأذن"),
    METRONOME("ميترونوم إيقاعي (BPM)", "نقرات توقيت دقيقة للموسيقيين والمونتاج"),
    LOFI_CHORDS_BEAT("خلفية Lo-Fi بدون حقوق", "كوردات دافئة مع إيقاع هادئ للفيديو")
}

enum class BuiltInSfxType(val labelAr: String, val durationMs: Long) {
    WHOOSH("انتقال سينمائي (Whoosh)", 950L),
    RISER("تصاعد درامي (Riser)", 2200L),
    IMPACT("ضربة عميقة (Impact)", 1100L),
    BELL_DING("جرس إشعار نقي", 850L),
    GLITCH_ZAP("تشويش كهربائي (Glitch)", 650L),
    APPLAUSE_CHIME("احتفال وتفاعل", 1800L),
    KEYBOARD_CLICKS("نقرات كتابة", 1200L),
    CAMERA_SHUTTER("التقاط كاميرا", 400L),
    SUCCESS_CHORD("نغمة نجاح", 1000L),
    UI_POP("نقرة واجهة ناعمة", 280L)
}

enum class AudiogramVisualStyle(val labelAr: String) {
    BARS_SPECTRUM("أعمدة الطيف FFT الراقصة"),
    CIRCULAR_PULSE("حلقة طيف دائرية للبودكاست"),
    WAVEFORM_RIBBON("موجة صوتية انسيابية")
}

@Serializable
data class AudioMetadataTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "استوديو فيديوهاتك",
    val genre: String = "Podcast / Audio",
    val year: String = "2026",
    val comment: String = "تم الإنتاج بواسطة فيديوهاتك",
    val coverArtUri: String = ""
)

@Serializable
data class FiveBandEqConfig(
    val enabled: Boolean = false,
    val band60HzDb: Float = 0f,
    val band230HzDb: Float = 0f,
    val band910HzDb: Float = 0f,
    val band3600HzDb: Float = 0f,
    val band12000HzDb: Float = 0f
)

@Serializable
data class DspChainConfig(
    val gainDb: Float = 0f,
    val removeSilenceEnabled: Boolean = false,
    val silenceThresholdDb: Float = -42f,
    val minSilenceMs: Int = 320,
    val spectralNoiseStrength: Float = 0f,
    val humNotchMode: HumNotchMode = HumNotchMode.OFF,
    val deEsserStrength: Float = 0f,
    val deClickStrength: Float = 0f,
    val stereoMode: StereoProcessMode = StereoProcessMode.OFF,
    val monoFixMode: MonoFixMode = MonoFixMode.OFF,
    val speedRatio: Float = 1.0f,
    val pitchSemitones: Float = 0f,
    val eqConfig: FiveBandEqConfig = FiveBandEqConfig(),
    val acousticPreset: AcousticSpacePreset = AcousticSpacePreset.NONE,
    val vocalDoublerAmount: Float = 0f,
    val spatial8dEnabled: Boolean = false,
    val spatial8dRateHz: Float = 0.18f,
    val compressorEnabled: Boolean = false,
    val compThresholdDb: Float = -18f,
    val compRatio: Float = 3.5f,
    val limiterCeilingDb: Float = -1.0f,
    val loudnessTarget: LoudnessTargetPreset = LoudnessTargetPreset.OFF,
    val fadeInMs: Int = 0,
    val fadeOutMs: Int = 0
) {
    companion object {
        fun podcastMasteringPreset(): DspChainConfig = DspChainConfig(
            humNotchMode = HumNotchMode.BOTH_50_60,
            spectralNoiseStrength = 0.45f,
            deEsserStrength = 0.55f,
            deClickStrength = 0.4f,
            monoFixMode = MonoFixMode.AUTO_DETECT,
            eqConfig = FiveBandEqConfig(
                enabled = true,
                band60HzDb = -3.0f,
                band230HzDb = 1.5f,
                band910HzDb = 0.5f,
                band3600HzDb = 3.5f,
                band12000HzDb = 2.0f
            ),
            acousticPreset = AcousticSpacePreset.STUDIO_BOOTH,
            compressorEnabled = true,
            compThresholdDb = -18f,
            compRatio = 3.2f,
            limiterCeilingDb = -1.0f,
            loudnessTarget = LoudnessTargetPreset.PODCAST_16,
            fadeInMs = 150,
            fadeOutMs = 250
        )
    }
}

data class AudioClippingReport(
    val clippedSamplesCount: Int,
    val peakLinear: Float,
    val peakDbfs: Float,
    val hasClipping: Boolean,
    val clippedTimestampMsList: List<Long>
)

data class AudioAnalysisSummary(
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val integratedLufs: Float,
    val peakDbfs: Float,
    val silencePercent: Float,
    val clippingReport: AudioClippingReport,
    val waveformEnvelope: List<Float>,
    val averageSpectrum32: List<Float>
)

data class AudioTrackItem(
    val id: String,
    val title: String,
    val uriString: String,
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = durationMs
)

data class PcmAudioBuffer(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
    val channels: Int
) {
    val frameCount: Int get() = minOf(left.size, right.size)
    val durationMs: Long get() = ((frameCount.toLong() * 1000L) / sampleRate.coerceAtLeast(1))

    fun copyBuffer(): PcmAudioBuffer = PcmAudioBuffer(
        left = left.copyOf(),
        right = right.copyOf(),
        sampleRate = sampleRate,
        channels = channels
    )
}

data class EncodedAudioOutput(
    val uriString: String,
    val fileName: String,
    val format: AudioExportFormat,
    val sizeBytes: Long,
    val durationMs: Long,
    val usedNativeFallbackNote: String? = null
)

data class RecorderTelemetry(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val liveDbfs: Float = -60f,
    val peakDbfs: Float = -60f,
    val liveSpectrum32: List<Float> = List(32) { 0f },
    val liveWaveformSamples: List<Float> = emptyList(),
    val liveCleanEnabled: Boolean = true
)
