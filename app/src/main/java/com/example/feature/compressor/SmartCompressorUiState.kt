package com.example.feature.compressor

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import com.example.data.model.CompressionPlanEstimate
import com.example.data.model.CompressionResolutionPreset
import com.example.data.model.EditorAspectRatio
import com.example.data.model.LosslessContainerFormat
import com.example.data.model.PlatformCompressionPreset
import com.example.data.model.VideoCompressionCodec
import com.example.data.model.VideoProbeSummary
import com.example.data.model.VideoSplitMode

enum class SmartCompressorTab(val titleAr: String) {
    SMART_COMPRESS("الضاغط الذكي"),
    BATCH_AND_SPLIT("متعدد المقاسات والمقسم"),
    LOSSLESS_AND_QUEUE("Lossless وWorkManager")
}

@Immutable
data class SmartCompressorUiState(
    val activeTab: SmartCompressorTab = SmartCompressorTab.SMART_COMPRESS,
    val selectedVideoUris: List<String> = emptyList(),
    val primaryProbe: VideoProbeSummary? = null,
    val codec: VideoCompressionCodec = VideoCompressionCodec.H264_AVC,
    val resolutionPreset: CompressionResolutionPreset = CompressionResolutionPreset.P720,
    val platformPreset: PlatformCompressionPreset = PlatformCompressionPreset.CUSTOM,
    val manualBitrateKbps: Int = 2500,
    val targetFps: Int = 30,
    val useTargetFileSizeMode: Boolean = false,
    val targetFileSizeMb: Float = 25f,
    val liveEstimate: CompressionPlanEstimate? = null,
    val selectedAspects: Set<EditorAspectRatio> = setOf(
        EditorAspectRatio.RATIO_16_9,
        EditorAspectRatio.RATIO_9_16,
        EditorAspectRatio.RATIO_1_1
    ),
    val introUri: String = "",
    val outroUri: String = "",
    val splitMode: VideoSplitMode = VideoSplitMode.STATUS_30S,
    val customSplitSec: Int = 30,
    val equalPartsCount: Int = 3,
    val maxPartMb: Int = 16,
    val chaptersText: String = "00:00 المقدمة\n00:30 الفكرة الرئيسية\n01:00 الخلاصة",
    val containerFormat: LosslessContainerFormat = LosslessContainerFormat.MP4,
    val rotationDegrees: Int = 90,
    val replacementAudioUri: String = "",
    val isBusy: Boolean = false,
    val progressPercent: Int = 0,
    val lastResultNote: String? = null,
    val lastOutputUris: List<String> = emptyList(),
    val statusMessage: String? = null
)

internal object SmartCompressorSavedState {
    const val KEY_TAB = "comp_tab"
    const val KEY_URIS = "comp_uris"
    private const val KEY_CODEC = "comp_codec"
    private const val KEY_RES = "comp_res"
    private const val KEY_TARGET_MODE = "comp_target_mode"
    private const val KEY_TARGET_MB = "comp_target_mb"

    fun restore(handle: SavedStateHandle): SmartCompressorUiState {
        val tab = handle.get<String>(KEY_TAB)?.let { n ->
            SmartCompressorTab.entries.firstOrNull { it.name == n }
        } ?: SmartCompressorTab.SMART_COMPRESS
        val codec = handle.get<String>(KEY_CODEC)?.let { n ->
            VideoCompressionCodec.entries.firstOrNull { it.name == n }
        } ?: VideoCompressionCodec.H264_AVC
        val res = handle.get<String>(KEY_RES)?.let { n ->
            CompressionResolutionPreset.entries.firstOrNull { it.name == n }
        } ?: CompressionResolutionPreset.P720
        val uris = handle.get<ArrayList<String>>(KEY_URIS)?.toList() ?: emptyList()
        return SmartCompressorUiState(
            activeTab = tab,
            selectedVideoUris = uris,
            codec = codec,
            resolutionPreset = res,
            useTargetFileSizeMode = handle[KEY_TARGET_MODE] ?: false,
            targetFileSizeMb = handle[KEY_TARGET_MB] ?: 25f
        )
    }

    fun persistConfig(handle: SavedStateHandle, state: SmartCompressorUiState) {
        handle[KEY_CODEC] = state.codec.name
        handle[KEY_RES] = state.resolutionPreset.name
        handle[KEY_TARGET_MODE] = state.useTargetFileSizeMode
        handle[KEY_TARGET_MB] = state.targetFileSizeMb
    }
}
