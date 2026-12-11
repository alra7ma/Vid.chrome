package com.example.ui.screens.codecs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.domain.model.CodecCapabilityInfo
import com.example.domain.model.CodecDirection
import com.example.ui.components.StatSummaryCard
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CodecInspectorScreen(
    viewModel: CodecInspectorViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hwCount = state.allCodecs.count { it.isHardwareAccelerated }
    val av1Hw = state.allCodecs.any { it.familyLabel == "AV1" && it.isHardwareAccelerated }
    val hevcHw = state.allCodecs.any { it.familyLabel.contains("HEVC") && it.isHardwareAccelerated }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("فاحص قدرات الترميز بالعتاد") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::inspect) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "إعادة الفحص")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("codec_inspector_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatSummaryCard(
                        title = "وحدات العتاد (HW)",
                        valueLtr = "$hwCount / ${state.allCodecs.size}",
                        subtitle = "عبر MediaCodecList",
                        icon = Icons.Rounded.Memory,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    StatSummaryCard(
                        title = "دعم الأجيال الحديثة",
                        valueLtr = "${if (hevcHw) "HEVC" else "—"} • ${if (av1Hw) "AV1" else "—"}",
                        subtitle = "تسريع العتاد المتوفر",
                        icon = Icons.Rounded.CheckCircle,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("الكل", "H.264", "HEVC", "AV1", "VP9").forEach { family ->
                        FilterChip(
                            selected = state.selectedFamily == family,
                            onClick = { viewModel.selectFamily(family) },
                            label = { LtrContent { Text(family) } }
                        )
                    }
                    FilterChip(
                        selected = state.hardwareOnly,
                        onClick = viewModel::toggleHardwareOnly,
                        label = { Text("العتاد فقط (HW)") }
                    )
                    CodecDirection.entries.forEach { dir ->
                        FilterChip(
                            selected = state.selectedDirection == dir,
                            onClick = {
                                viewModel.selectDirection(
                                    if (state.selectedDirection == dir) null else dir
                                )
                            },
                            label = { Text(dir.labelAr) }
                        )
                    }
                }
            }

            if (state.isLoading) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }

            items(state.filteredCodecs, key = { "${it.codecName}_${it.mimeType}_${it.direction}" }) { codec ->
                CodecCapabilityCard(codec)
            }
        }
    }
}

@Composable
private fun CodecCapabilityCard(codec: CodecCapabilityInfo) {
    val accent = if (codec.isHardwareAccelerated) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LtrContent {
                    Text(
                        text = codec.familyLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (codec.isHardwareAccelerated) "عتاد HW" else "برمجي SW",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = codec.direction.labelAr,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            LtrContent {
                Text(
                    text = "${codec.codecName} (${codec.mimeType})",
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append("Max: ${codec.maxWidth}x${codec.maxHeight}")
                        if (codec.maxFpsAt1080p > 0) append(" • 1080p@${codec.maxFpsAt1080p}fps")
                        if (codec.maxFpsAt4K > 0) append(" • 4K@${codec.maxFpsAt4K}fps")
                    },
                    style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Max Bitrate: ${FormatUtils.formatBitrate(codec.maxBitrateBps.toLong())}" +
                        if (codec.supports10Bit) " • 10-bit HDR" else "",
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}
