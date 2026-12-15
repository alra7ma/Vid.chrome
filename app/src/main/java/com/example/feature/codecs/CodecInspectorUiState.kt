package com.example.feature.codecs

import androidx.compose.runtime.Immutable
import com.example.data.model.CodecCapabilityInfo
import com.example.data.model.CodecDirection

@Immutable
data class CodecInspectorUiState(
    val isLoading: Boolean = true,
    val allCodecs: List<CodecCapabilityInfo> = emptyList(),
    val filteredCodecs: List<CodecCapabilityInfo> = emptyList(),
    val selectedFamily: String = "الكل",
    val hardwareOnly: Boolean = false,
    val selectedDirection: CodecDirection? = null
)
