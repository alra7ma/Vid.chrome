package com.example.feature.thumbnailstudio

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.example.data.model.AnimatedWebpStickerSpec
import com.example.data.model.ExtractedPaletteSwatches
import com.example.data.model.GifExportConfig
import com.example.data.model.LosslessOperationOutput
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.ThumbnailDesignSpec

@Immutable
data class ThumbnailGifWallpaperUiState(
    val selectedTab: Int = 0,
    val sourceVideoUri: String = "",
    val sourceVideoTitle: String = "",
    val secondaryImageOrVideoUri: String = "",
    val primaryFrame: Bitmap? = null,
    val secondaryFrame: Bitmap? = null,
    val thumbnailPreview: Bitmap? = null,
    val paletteSwatches: ExtractedPaletteSwatches? = null,
    val smilingCandidates: List<SmilingFrameCandidate> = emptyList(),
    val designSpec: ThumbnailDesignSpec = ThumbnailDesignSpec(),
    val gifConfig: GifExportConfig = GifExportConfig(),
    val webpSpec: AnimatedWebpStickerSpec = AnimatedWebpStickerSpec(),
    val wallpaperUri: String = "",
    val wallpaperMuted: Boolean = true,
    val isBusy: Boolean = false,
    val progressPct: Int = 0,
    val busyLabel: String = "",
    val lastOutput: LosslessOperationOutput? = null,
    val statusMessage: String? = null
)
