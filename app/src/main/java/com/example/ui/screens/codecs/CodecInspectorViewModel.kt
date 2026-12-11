package com.example.ui.screens.codecs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.MediaRepository
import com.example.domain.model.CodecCapabilityInfo
import com.example.domain.model.CodecDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CodecInspectorUiState(
    val isLoading: Boolean = true,
    val allCodecs: List<CodecCapabilityInfo> = emptyList(),
    val filteredCodecs: List<CodecCapabilityInfo> = emptyList(),
    val selectedFamily: String = "الكل",
    val hardwareOnly: Boolean = false,
    val selectedDirection: CodecDirection? = null
)

class CodecInspectorViewModel(
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val isLoading = MutableStateFlow(true)
    private val codecs = MutableStateFlow<List<CodecCapabilityInfo>>(emptyList())
    private val selectedFamily = MutableStateFlow("الكل")
    private val hardwareOnly = MutableStateFlow(false)
    private val selectedDirection = MutableStateFlow<CodecDirection?>(null)

    val uiState: StateFlow<CodecInspectorUiState> = combine(
        isLoading,
        codecs,
        selectedFamily,
        hardwareOnly,
        selectedDirection
    ) { loading, list, family, hwOnly, direction ->
        val filtered = list.filter { item ->
            val familyOk = family == "الكل" || item.familyLabel.contains(family, ignoreCase = true)
            val hwOk = !hwOnly || item.isHardwareAccelerated
            val dirOk = direction == null || item.direction == direction
            familyOk && hwOk && dirOk
        }
        CodecInspectorUiState(
            isLoading = loading,
            allCodecs = list,
            filteredCodecs = filtered,
            selectedFamily = family,
            hardwareOnly = hwOnly,
            selectedDirection = direction
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CodecInspectorUiState()
    )

    init {
        inspect()
    }

    fun inspect() {
        viewModelScope.launch {
            isLoading.value = true
            codecs.value = mediaRepository.inspectCodecs()
            isLoading.value = false
        }
    }

    fun selectFamily(family: String) {
        selectedFamily.value = family
    }

    fun toggleHardwareOnly() {
        hardwareOnly.value = !hardwareOnly.value
    }

    fun selectDirection(direction: CodecDirection?) {
        selectedDirection.value = direction
    }

    class Factory(private val mediaRepository: MediaRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CodecInspectorViewModel(mediaRepository) as T
        }
    }
}
