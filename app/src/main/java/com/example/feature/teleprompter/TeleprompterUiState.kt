package com.example.feature.teleprompter

import androidx.compose.runtime.Immutable
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.model.AudioInputDeviceOption
import com.example.data.model.CameraFilterPreset
import com.example.data.model.HorizonTiltState
import com.example.data.model.LiveCameraTelemetry
import com.example.data.model.SceneTakeRecord

@Immutable
data class TeleprompterUiState(
    val scripts: List<PrompterScriptEntity> = emptyList(),
    val activeScript: PrompterScriptEntity? = null,
    val scenes: List<PrompterSceneEntity> = emptyList(),
    val selectedSceneId: Long = 0L,
    val takes: List<SceneTakeRecord> = emptyList(),

    val isScrolling: Boolean = false,
    val mirrorMode: Boolean = false,
    val scrollSpeedWpm: Int = 120,
    val fontSizeSp: Int = 28,
    val voiceActivatedScroll: Boolean = false,
    val volumeButtonScrollEnabled: Boolean = true,
    val clapToRecordEnabled: Boolean = false,
    val motionFaceAutoRecordEnabled: Boolean = false,
    val isVoiceCurrentlySpeaking: Boolean = false,

    val useFrontCamera: Boolean = true,
    val torchEnabled: Boolean = false,
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    val targetDurationSec: Int = 60,
    val aeAfLockEnabled: Boolean = false,
    val awbLockEnabled: Boolean = false,
    val exposureIndex: Int = 0,
    val exposureMin: Int = -6,
    val exposureMax: Int = 6,

    val showRuleOfThirds: Boolean = true,
    val showEyeLineGuide: Boolean = true,
    val eyeLineYFraction: Float = 0.22f,
    val showHorizonLevel: Boolean = true,
    val showHistogram: Boolean = true,
    val enableZebra: Boolean = false,
    val enableFocusPeaking: Boolean = false,
    val documentaryTimestampMode: Boolean = false,
    val filterPreset: CameraFilterPreset = CameraFilterPreset.STANDARD,

    val inputDevices: List<AudioInputDeviceOption> = emptyList(),
    val selectedDeviceId: Int? = null,
    val horizonTilt: HorizonTiltState = HorizonTiltState(),
    val telemetry: LiveCameraTelemetry = LiveCameraTelemetry(),
    val faceDetectedFrames: Int = 0,

    val isDictatingArabic: Boolean = false,
    val isMergingTakes: Boolean = false,
    val lastSavedVideoUri: String = "",
    val statusMessage: String? = null
)
