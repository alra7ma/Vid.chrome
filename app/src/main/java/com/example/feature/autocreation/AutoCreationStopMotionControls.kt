package com.example.feature.autocreation

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.theme.HudBlackScrim
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun CapturedFramesStripCard(
    state: AutoCreationUiState,
    viewModel: AutoCreationViewModel
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الإطارات الملتقطة (${state.capturedFrames.size})", style = MaterialTheme.typography.titleSmall)
                if (state.capturedFrames.isNotEmpty()) {
                    OutlinedButton(onClick = viewModel::clearCapturedFrames) {
                        Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("مسح الكل")
                    }
                }
            }

            if (state.capturedFrames.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(state.capturedFrames) { idx, path ->
                        val model: Any = if (path.startsWith("/")) File(path) else Uri.parse(path)
                        Box(
                            modifier = Modifier
                                .size(78.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        ) {
                            AsyncImage(
                                model = model,
                                contentDescription = "إطار ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            IconButton(
                                onClick = { viewModel.removeCapturedFrame(idx) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .background(HudBlackScrim, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "حذف الإطار", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("سرعة التجميع (FPS):", style = MaterialTheme.typography.bodyMedium)
                LtrContent { Text("${state.stopMotionFps} FPS", style = MonoMetricStyle) }
            }
            Slider(
                value = state.stopMotionFps.toFloat(),
                onValueChange = { viewModel.setStopMotionFps(it.roundToInt()) },
                valueRange = 6f..60f
            )

            Button(
                onClick = viewModel::compileTimeLapseOrStopMotion,
                enabled = state.capturedFrames.isNotEmpty() && !state.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compile_timelapse_button")
            ) {
                Icon(Icons.Rounded.MovieCreation, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("تجميع وحفظ كفيديو MP4")
            }
        }
    }
}
