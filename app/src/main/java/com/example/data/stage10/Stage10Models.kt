package com.example.data.stage10

import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import kotlinx.serialization.Serializable

enum class ScreenRecordResolution(val label: String, val width: Int, val height: Int, val bitrateBps: Int) {
    HD_720("720p HD", 720, 1280, 5_000_000),
    FHD_1080("1080p FHD", 1080, 1920, 10_000_000),
    NATIVE("دقة الشاشة", 0, 0, 12_000_000)
}

enum class ScreenRecordAudioSource(val label: String) {
    MUTE("بدون صوت"),
    MICROPHONE("صوت الميكروفون"),
    INTERNAL_SYSTEM("صوت النظام الداخلي"),
    MIC_AND_INTERNAL("الميكروفون + النظام")
}

enum class ScreenRecordStatus {
    IDLE,
    RECORDING,
    PAUSED,
    SAVING,
    COMPLETED,
    ERROR
}

data class ScreenRecordConfig(
    val resolution: ScreenRecordResolution = ScreenRecordResolution.HD_720,
    val fps: Int = 30,
    val audioSource: ScreenRecordAudioSource = ScreenRecordAudioSource.MICROPHONE,
    val showFloatingHud: Boolean = true
)

data class ScreenRecordSessionState(
    val status: ScreenRecordStatus = ScreenRecordStatus.IDLE,
    val elapsedMs: Long = 0L,
    val outputPath: String = "",
    val outputUriString: String = "",
    val config: ScreenRecordConfig = ScreenRecordConfig(),
    val errorMessage: String? = null
)

@Serializable
data class ClapperboardSlateState(
    val productionTitle: String = "فيديوهاتك برو",
    val sceneNumber: String = "01",
    val takeNumber: Int = 1,
    val rollName: String = "A001",
    val fpsLabel: String = "30 FPS",
    val directorName: String = "المخرج",
    val lastClapTimestampMs: Long = 0L
)

enum class ReactionLayoutMode(val label: String) {
    PIP_TOP_END("صورة داخل صورة (زاوية)"),
    SIDE_BY_SIDE("انقسام جنباً إلى جنب")
}

enum class CameraFilterPreset(val label: String) {
    STANDARD("قياسي"),
    CINEMA_WARM("سينمائي دافئ"),
    NOIR_BW("أبيض وأسود"),
    COOL_BLUE("تباين بارد"),
    VIVID_POP("ألوان حيوية")
}

enum class SelfieSegMode(val label: String) {
    BLUR_BACKGROUND("تمويه الخلفية"),
    CUSTOM_BACKGROUND("استبدال الخلفية بصورة"),
    TRANSPARENT_CUTOUT("تفريغ شفاف PNG")
}

data class AudioInputDeviceOption(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val isExternal: Boolean,
    val deviceType: Int = AudioDeviceInfo.TYPE_BUILTIN_MIC
)

data class LiveCameraTelemetry(
    val histogramBins: IntArray = IntArray(256),
    val overexposedPercent: Float = 0f,
    val averageLuma: Float = 0f,
    val meanEdgeEnergy: Float = 0f,
    val overlayBitmap: Bitmap? = null,
    val faceDetected: Boolean = false,
    val motionScore: Float = 0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LiveCameraTelemetry) return false
        return overexposedPercent == other.overexposedPercent &&
            averageLuma == other.averageLuma &&
            meanEdgeEnergy == other.meanEdgeEnergy &&
            faceDetected == other.faceDetected &&
            motionScore == other.motionScore &&
            histogramBins.contentEquals(other.histogramBins) &&
            overlayBitmap === other.overlayBitmap
    }

    override fun hashCode(): Int = histogramBins.contentHashCode()
}

data class HorizonTiltState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val isLevel: Boolean = true
)

data class VoiceTriggerResult(
    val rmsNormalized: Float,
    val peakNormalized: Float,
    val crestFactor: Float,
    val isVoiceActive: Boolean,
    val isClapImpulse: Boolean
)

@Serializable
data class SceneTakeRecord(
    val sceneId: Long,
    val sceneTitle: String,
    val videoPath: String,
    val videoUriString: String,
    val durationMs: Long,
    val recordedAtMs: Long = System.currentTimeMillis()
)
