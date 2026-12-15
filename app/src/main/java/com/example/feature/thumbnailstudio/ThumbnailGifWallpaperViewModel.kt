package com.example.feature.thumbnailstudio

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.local.player.FrameColorEngine
import com.example.data.local.stage9.GifWebpAndThumbnailEngine
import com.example.data.local.stage9.VisualDiffAndOcrEngine
import com.example.data.local.tasks.TaskCenterManager
import com.example.data.model.AnimatedWebpStickerSpec
import com.example.data.model.EditorClip
import com.example.data.model.GifExportConfig
import com.example.data.model.SmilingFrameCandidate
import com.example.data.model.TaskCategory
import com.example.data.model.ThumbnailDesignSpec
import com.example.data.model.ThumbnailLayoutMode
import com.example.data.repository.EditorMediaGateway
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ThumbnailGifWallpaperViewModel(
    private val studioRepository: StudioRepository,
    private val editorMediaGateway: EditorMediaGateway,
    private val frameColorEngine: FrameColorEngine,
    private val diffOcrEngine: VisualDiffAndOcrEngine,
    private val gifWebpThumbEngine: GifWebpAndThumbnailEngine,
    private val taskCenterManager: TaskCenterManager,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ThumbnailGifWallpaperUiState(
            selectedTab = (savedStateHandle.get<Int>(KEY_TAB) ?: 0).coerceIn(0, 2),
            sourceVideoUri = savedStateHandle.get<String>(KEY_URI).orEmpty(),
            sourceVideoTitle = savedStateHandle.get<String>(KEY_TITLE).orEmpty()
        )
    )
    val uiState: StateFlow<ThumbnailGifWallpaperUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val s = studioRepository.settings.first()
            _uiState.update {
                it.copy(wallpaperUri = s.liveWallpaperUri, wallpaperMuted = s.liveWallpaperMuted)
            }
            val savedUri = _uiState.value.sourceVideoUri
            if (savedUri.isNotBlank()) {
                setSourceVideo(savedUri, _uiState.value.sourceVideoTitle)
            }
        }
    }

    fun selectTab(index: Int) {
        val safe = index.coerceIn(0, 2)
        savedStateHandle[KEY_TAB] = safe
        _uiState.update { it.copy(selectedTab = safe) }
    }

    fun setSourceVideo(uriString: String, titleHint: String = "") {
        if (uriString.isBlank()) return
        val resolvedTitle = titleHint.ifBlank { "فيديو محدد" }
        savedStateHandle[KEY_URI] = uriString
        savedStateHandle[KEY_TITLE] = resolvedTitle
        _uiState.update {
            it.copy(
                sourceVideoUri = uriString,
                sourceVideoTitle = resolvedTitle,
                wallpaperUri = it.wallpaperUri.ifBlank { uriString },
                isBusy = true,
                busyLabel = "جاري استخراج اللقطة ولوحة الألوان عبر Palette API..."
            )
        }
        viewModelScope.launch {
            val frame = diffOcrEngine.extractFrameBitmap(uriString, 1000L, 960)
            val frameEnd = diffOcrEngine.extractFrameBitmap(uriString, 4000L, 960)
            val swatches = frame?.let { frameColorEngine.extractPalette(it) }
            val updatedSpec = if (swatches != null) {
                _uiState.value.designSpec.copy(
                    accentColorInt = swatches.vibrantInt,
                    bgGradientTopInt = swatches.darkVibrantInt,
                    bgGradientBottomInt = swatches.dominantInt
                )
            } else _uiState.value.designSpec

            val preview = gifWebpThumbEngine.renderThumbnail16x9(updatedSpec, frame, frameEnd ?: frame)
            _uiState.update {
                it.copy(
                    primaryFrame = frame,
                    secondaryFrame = frameEnd ?: frame,
                    paletteSwatches = swatches,
                    designSpec = updatedSpec,
                    thumbnailPreview = preview,
                    isBusy = false,
                    busyLabel = ""
                )
            }
        }
    }

    fun setSecondaryVideo(uriString: String) {
        if (uriString.isBlank()) return
        viewModelScope.launch {
            val frame = diffOcrEngine.extractFrameBitmap(uriString, 1000L, 960) ?: return@launch
            val spec = _uiState.value.designSpec.copy(layoutMode = ThumbnailLayoutMode.SPLIT_SCREEN)
            val preview = gifWebpThumbEngine.renderThumbnail16x9(spec, _uiState.value.primaryFrame, frame)
            _uiState.update {
                it.copy(
                    secondaryImageOrVideoUri = uriString,
                    secondaryFrame = frame,
                    designSpec = spec,
                    thumbnailPreview = preview
                )
            }
        }
    }

    fun findBestSmilingFrames() {
        val uri = _uiState.value.sourceVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري البحث عن أفضل لقطة مبتسمة بـ ML Kit...") }
            val clip = EditorClip(
                id = "smile_scan",
                title = _uiState.value.sourceVideoTitle,
                sourceUri = uri,
                trimEndMs = 15_000L,
                sourceDurationMs = 15_000L
            )
            val picks = editorMediaGateway.pickBestSmilingFrames(clip, maxCandidates = 5)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyLabel = "",
                    smilingCandidates = picks,
                    statusMessage = if (picks.isEmpty()) "لم يتم العثور على وجوه واضحة في هذا المقطع" else "تم العثور على ${picks.size} لقطات مبتسمة"
                )
            }
        }
    }

    fun applySmilingFrameCandidate(candidate: SmilingFrameCandidate) {
        val uri = _uiState.value.sourceVideoUri
        if (uri.isBlank()) return
        viewModelScope.launch {
            val highRes = diffOcrEngine.extractFrameBitmap(uri, candidate.timestampMs, 1280) ?: candidate.thumbnail
            val swatches = frameColorEngine.extractPalette(highRes)
            val spec = _uiState.value.designSpec.copy(accentColorInt = swatches.vibrantInt)
            val preview = gifWebpThumbEngine.renderThumbnail16x9(spec, highRes, _uiState.value.secondaryFrame)
            _uiState.update {
                it.copy(
                    primaryFrame = highRes,
                    paletteSwatches = swatches,
                    designSpec = spec,
                    thumbnailPreview = preview,
                    statusMessage = "تم اختيار اللقطة المبتسمة (${(candidate.smileScore * 100).toInt()}%)"
                )
            }
        }
    }

    fun updateDesignSpec(transform: (ThumbnailDesignSpec) -> ThumbnailDesignSpec) {
        val newSpec = transform(_uiState.value.designSpec)
        val preview = gifWebpThumbEngine.renderThumbnail16x9(
            newSpec,
            _uiState.value.primaryFrame,
            _uiState.value.secondaryFrame
        )
        _uiState.update { it.copy(designSpec = newSpec, thumbnailPreview = preview) }
    }

    fun saveThumbnail16x9() {
        val preview = _uiState.value.thumbnailPreview ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyLabel = "جاري حفظ الصورة المصغرة 1280×720 PNG...") }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            gifWebpThumbEngine.saveThumbnailPng(preview, "Thumbnail16x9", saveFolder)
                .onSuccess { out ->
                    taskCenterManager.finishTask("thumb_${System.currentTimeMillis()}", TaskCategory.THUMBNAIL_OCR.name, "صورة مصغرة 16:9", out.note.orEmpty(), true)
                    _uiState.update { it.copy(isBusy = false, lastOutput = out, statusMessage = out.note) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage) }
                }
        }
    }

    fun updateGifConfig(transform: (GifExportConfig) -> GifExportConfig) {
        _uiState.update { it.copy(gifConfig = transform(it.gifConfig)) }
    }

    fun updateWebpSpec(transform: (AnimatedWebpStickerSpec) -> AnimatedWebpStickerSpec) {
        _uiState.update { it.copy(webpSpec = transform(it.webpSpec)) }
    }

    fun exportAdvancedGif() {
        val uri = _uiState.value.sourceVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progressPct = 0, busyLabel = "جاري توليد GIF مع معالجة الألوان...") }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            gifWebpThumbEngine.exportAdvancedGif(uri, _uiState.value.gifConfig, saveFolder) { p ->
                _uiState.update { it.copy(progressPct = p) }
            }.onSuccess { out ->
                taskCenterManager.finishTask("gif_${System.currentTimeMillis()}", TaskCategory.GIF_CAPTURE.name, "GIF متقدم", out.note.orEmpty(), true)
                _uiState.update { it.copy(isBusy = false, lastOutput = out, statusMessage = out.note) }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage) }
            }
        }
    }

    fun exportAnimatedWebpSticker() {
        val uri = _uiState.value.sourceVideoUri
        if (uri.isBlank() || _uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progressPct = 0, busyLabel = "جاري صناعة ملصق WebP متحرك 512×512...") }
            val saveFolder = studioRepository.settings.first().saveFolderUri
            gifWebpThumbEngine.exportAnimatedWebpSticker(uri, _uiState.value.webpSpec, saveFolder) { p ->
                _uiState.update { it.copy(progressPct = p) }
            }.onSuccess { out ->
                taskCenterManager.finishTask("webp_${System.currentTimeMillis()}", TaskCategory.THUMBNAIL_OCR.name, "ملصق WebP 512×512", out.note.orEmpty(), true)
                _uiState.update { it.copy(isBusy = false, lastOutput = out, statusMessage = out.note) }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, statusMessage = err.localizedMessage) }
            }
        }
    }

    fun saveLiveWallpaperConfig(uriString: String, muted: Boolean) {
        viewModelScope.launch {
            studioRepository.setLiveWallpaperConfig(uriString, muted)
            _uiState.update {
                it.copy(
                    wallpaperUri = uriString,
                    wallpaperMuted = muted,
                    statusMessage = "تم حفظ إعدادات الخلفية الحية — يمكنك تعيينها الآن كخلفية للشاشة الرئيسية"
                )
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private companion object {
        const val KEY_TAB = "thumb_tab"
        const val KEY_URI = "thumb_uri"
        const val KEY_TITLE = "thumb_title"
    }

    class Factory(
        private val studioRepository: StudioRepository,
        private val editorMediaGateway: EditorMediaGateway,
        private val frameColorEngine: FrameColorEngine,
        private val diffOcrEngine: VisualDiffAndOcrEngine,
        private val gifWebpThumbEngine: GifWebpAndThumbnailEngine,
        private val taskCenterManager: TaskCenterManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ThumbnailGifWallpaperViewModel(
                studioRepository,
                editorMediaGateway,
                frameColorEngine,
                diffOcrEngine,
                gifWebpThumbEngine,
                taskCenterManager,
                SavedStateHandle()
            ) as T
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            return ThumbnailGifWallpaperViewModel(
                studioRepository,
                editorMediaGateway,
                frameColorEngine,
                diffOcrEngine,
                gifWebpThumbEngine,
                taskCenterManager,
                extras.createSavedStateHandle()
            ) as T
        }
    }
}
