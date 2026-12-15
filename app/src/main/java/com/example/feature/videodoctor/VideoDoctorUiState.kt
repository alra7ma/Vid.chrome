package com.example.feature.videodoctor

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.MediaHealthReport
import com.example.data.model.OcrFrameResult
import com.example.data.model.PlatformComplianceResult
import com.example.data.model.TargetSocialPlatform
import com.example.data.model.VisualDiffMetrics

@Immutable
data class VideoDoctorUiState(
    val selectedTab: Int = 0,
    val primaryVideoUri: String = "",
    val primaryVideoTitle: String = "",
    val compareVideoUri: String = "",
    val compareVideoTitle: String = "",
    val healthReport: MediaHealthReport? = null,
    val selectedPlatform: TargetSocialPlatform = TargetSocialPlatform.YOUTUBE_SHORTS,
    val complianceResult: PlatformComplianceResult? = null,
    val safeZoneEnabled: Boolean = true,
    val previewFrame: Bitmap? = null,
    val scrubPositionMs: Long = 0L,
    val compareFrameA: Bitmap? = null,
    val compareFrameB: Bitmap? = null,
    val visualDiff: VisualDiffMetrics? = null,
    val audioSyncOffsetMs: Int = 0,
    val publishKitTitle: String = "مقطع_احترافي",
    val publishKitChapters: String = "00:00 المقدمة\n00:15 الشرح الرئيسي\n00:45 الخلاصة",
    val publishKitSrt: String = "1\n00:00:00,000 --> 00:00:03,500\nأهلاً بكم في فيديوهاتك\n",
    val ocrResult: OcrFrameResult? = null,
    val timedFrameIntervalSec: Float = 2.0f,
    val contactSheetPreview: Bitmap? = null,
    val spriteSheetPreview: Bitmap? = null,
    val flipbookFrameIndex: Int = 0,
    val isBusy: Boolean = false,
    val progressPct: Int = 0,
    val busyLabel: String = "",
    val lastOutput: LosslessOperationOutput? = null,
    val statusMessage: String? = null
)

internal object VideoDoctorSavedState {
    private const val KEY_TAB = "doc_tab"
    private const val KEY_PRIMARY_URI = "doc_primary_uri"
    private const val KEY_PRIMARY_TITLE = "doc_primary_title"
    private const val KEY_PLATFORM = "doc_platform"
    private const val KEY_SYNC_MS = "doc_sync_ms"

    fun restore(handle: SavedStateHandle): VideoDoctorUiState {
        val platform = handle.get<String>(KEY_PLATFORM)?.let { name ->
            TargetSocialPlatform.entries.firstOrNull { it.name == name }
        } ?: TargetSocialPlatform.YOUTUBE_SHORTS
        return VideoDoctorUiState(
            selectedTab = (handle[KEY_TAB] ?: 0).coerceIn(0, 2),
            primaryVideoUri = handle[KEY_PRIMARY_URI] ?: "",
            primaryVideoTitle = handle[KEY_PRIMARY_TITLE] ?: "",
            selectedPlatform = platform,
            audioSyncOffsetMs = (handle[KEY_SYNC_MS] ?: 0).coerceIn(-2000, 2000)
        )
    }

    fun saveTab(handle: SavedStateHandle, tab: Int) {
        handle[KEY_TAB] = tab
    }

    fun savePrimary(handle: SavedStateHandle, uri: String, title: String) {
        handle[KEY_PRIMARY_URI] = uri
        handle[KEY_PRIMARY_TITLE] = title
    }

    fun savePlatform(handle: SavedStateHandle, platform: TargetSocialPlatform) {
        handle[KEY_PLATFORM] = platform.name
    }

    fun saveSyncOffset(handle: SavedStateHandle, offsetMs: Int) {
        handle[KEY_SYNC_MS] = offsetMs
    }
}
