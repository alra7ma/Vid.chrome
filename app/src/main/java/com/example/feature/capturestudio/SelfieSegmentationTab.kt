package com.example.feature.capturestudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.theme.HudSlatePreviewBg
import com.example.core.ui.SectionHeader
import com.example.data.model.SelfieSegMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelfieSegmentationTab(
    state: CaptureStudioUiState,
    viewModel: CaptureStudioViewModel,
    onOpenEditor: (String) -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationTarget(uri.toString(), isVideo = false)
    }
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationTarget(uri.toString(), isVideo = true)
    }
    val bgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setSegmentationCustomBg(uri.toString())
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = "عزل وتفريغ الخلفية محلياً (Google ML Kit Selfie Segmentation)",
                        subtitle = "يعمل 100% بدون إنترنت: تمويه الخلفية، استبدالها بصورة، أو تصدير PNG شفاف"
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("صورة سيلفي")
                        }
                        FilledTonalButton(
                            onClick = {
                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("فيديو متكلم")
                        }
                    }

                    Text("وضع العزل:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelfieSegMode.entries.forEach { m ->
                            FilterChip(
                                selected = state.segMode == m,
                                onClick = { viewModel.setSegmentationMode(m) },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    if (state.segMode == SelfieSegMode.BLUR_BACKGROUND) {
                        Text("شدة تمويه الخلفية: ${state.segBlurRadius}", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = state.segBlurRadius.toFloat(),
                            onValueChange = { viewModel.setSegmentationBlurRadius(it.toInt()) },
                            valueRange = 4f..24f
                        )
                    }

                    if (state.segMode == SelfieSegMode.CUSTOM_BACKGROUND) {
                        FilledTonalButton(
                            onClick = {
                                bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (state.segCustomBgUri.isBlank()) "اختيار صورة الخلفية الجديدة" else "تم اختيار الخلفية البديلة ✓"
                            )
                        }
                    }

                    Button(
                        onClick = viewModel::runOfflineSelfieSegmentation,
                        enabled = !state.isSegmenting && state.segTargetUri.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("run_selfie_seg_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (state.isSegmenting) "جاري المعالجة المحلية..." else "تنفيذ عزل الخلفية بالذكاء المحلي")
                    }

                    if (state.isSegmenting && state.segIsVideo) {
                        LinearProgressIndicator(
                            progress = { state.segProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    state.segPreviewBitmap?.let { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "نتيجة عزل الخلفية",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(HudSlatePreviewBg),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }

                    if (state.segOutputUri.isNotBlank() && state.segIsVideo) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { onPlayVideo(state.segOutputUri, "فيديو بعزل الخلفية") },
                                modifier = Modifier.weight(1f)
                            ) { Text("تشغيل الفيديو") }
                            Button(
                                onClick = { onOpenEditor(state.segOutputUri) },
                                modifier = Modifier.weight(1f)
                            ) { Text("فتح في المحرر") }
                        }
                    }
                }
            }
        }
    }
}
