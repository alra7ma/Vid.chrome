package com.example.feature.autocreation

import androidx.compose.runtime.Immutable
import com.example.data.model.BeatSyncAnalysis
import com.example.data.model.CollageGridLayout
import com.example.data.model.EditorAspectRatio
import com.example.data.model.HighlightSegmentPlan
import com.example.data.model.OverlayBgTheme
import com.example.data.model.OverlayGeneratorMode
import com.example.data.model.ReelsTemplateStyle
import com.example.data.model.SlideshowSlideItem
import com.example.data.model.SlideshowTransitionType
import com.example.data.model.VideoItem

enum class AutoCreationTab(val titleAr: String) {
    SLIDESHOW_COLLAGE_HIGHLIGHT("شرائح وكولاج وملخص"),
    TIMELAPSE_STOPMOTION("فاصل زمني وStop-Motion"),
    TEXT_PROMO_TIMERS("نص لريلز وبرومو ومؤقت")
}

@Immutable
data class AutoCreationUiState(
    val activeTab: AutoCreationTab = AutoCreationTab.SLIDESHOW_COLLAGE_HIGHLIGHT,
    val slides: List<SlideshowSlideItem> = emptyList(),
    val globalSlideDurationMs: Long = 2500L,
    val transition: SlideshowTransitionType = SlideshowTransitionType.KEN_BURNS,
    val reelsTemplate: ReelsTemplateStyle = ReelsTemplateStyle.DYNAMIC_TRAVEL,
    val aspectRatio: EditorAspectRatio = EditorAspectRatio.RATIO_9_16,
    val musicUriString: String = "",
    val musicLabel: String = "",
    val beatAnalysis: BeatSyncAnalysis? = null,
    val collageLayout: CollageGridLayout = CollageGridLayout.GRID_2X2,
    val collageTitle: String = "",
    val highlightVideos: List<VideoItem> = emptyList(),
    val highlightFolderLabel: String = "",
    val highlightTargetSec: Int = 30,
    val highlightPlan: List<HighlightSegmentPlan> = emptyList(),
    val isTimeLapseMode: Boolean = false,
    val timeLapseIntervalSec: Int = 3,
    val isTimeLapseRunning: Boolean = false,
    val timeLapseCountdownSec: Int = 0,
    val onionSkinEnabled: Boolean = true,
    val onionSkinAlpha: Float = 0.35f,
    val capturedFrames: List<String> = emptyList(),
    val stopMotionFps: Int = 12,
    val textScript: String = "النجاح يبدأ بخطوة عملية واحدة.\nركّز على ما يصنع الفرق الحقيقي.\nاستمر بالتطور كل يوم مع فيديوهاتك.",
    val textTitle: String = "فكرة سريعة",
    val textUseTts: Boolean = true,
    val promoBrand: String = "فيديوهاتك",
    val promoBadge: String = "عرض خاص 40%",
    val promoHeadline: String = "ارتقِ بجودة محتواك اليوم",
    val promoCta: String = "جرّب الآن مجاناً",
    val overlayMode: OverlayGeneratorMode = OverlayGeneratorMode.COUNTDOWN_321,
    val overlayBgTheme: OverlayBgTheme = OverlayBgTheme.GREEN_SCREEN,
    val overlayDurationSec: Int = 8,
    val isBusy: Boolean = false,
    val progressPercent: Int = 0,
    val statusMessage: String? = null,
    val lastOutputUri: String? = null,
    val lastOutputNote: String? = null
)
