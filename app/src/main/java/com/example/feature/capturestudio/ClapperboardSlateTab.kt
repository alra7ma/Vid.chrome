package com.example.feature.capturestudio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.BadgeWarningAmber
import com.example.core.theme.DarkOnSurfaceVariant
import com.example.core.theme.HudSlateBackdrop
import com.example.core.theme.HudSlateSurface
import com.example.core.theme.HudViewerBackground
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent

@Composable
fun ClapperboardSlateTab(
    state: CaptureStudioUiState,
    viewModel: CaptureStudioViewModel
) {
    val armRotation by animateFloatAsState(
        targetValue = if (state.slateClapClosed) 0f else -24f,
        label = "clapperArm"
    )

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (state.slateFlashActive) Color.White else HudSlateBackdrop
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .graphicsLayer {
                                rotationZ = armRotation
                                transformOrigin = TransformOrigin(0f, 1f)
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(HudSlateSurface)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stripes = 7
                            val sw = size.width / stripes
                            for (i in 0 until stripes) {
                                if (i % 2 == 0) {
                                    drawLine(
                                        color = Color.White,
                                        start = Offset(i * sw, size.height),
                                        end = Offset((i + 0.7f) * sw, 0f),
                                        strokeWidth = sw * 0.45f
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        color = HudViewerBackground,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = state.slate.productionTitle,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = BadgeSuccessMint
                            )
                            LtrContent {
                                Text(
                                    text = state.slateClockText,
                                    style = MonoMetricStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                SlateCell("SCENE", state.slate.sceneNumber)
                                SlateCell("TAKE", state.slate.takeNumber.toString())
                                SlateCell("ROLL", state.slate.rollName)
                                SlateCell("FPS", state.slate.fpsLabel)
                            }
                            Text(
                                text = "المخرج: ${state.slate.directorName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Button(
                        onClick = viewModel::triggerClapWith1KhzBeep,
                        colors = ButtonDefaults.buttonColors(containerColor = BadgeSuccessMint, contentColor = Color.Black),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("clapperboard_clap_button")
                    ) {
                        Text("نقرة الكلاكيت + نبضة المزامنة 1kHz", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("تعديل بيانات اللوح السينمائي", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = state.slate.productionTitle,
                        onValueChange = { viewModel.updateSlate(production = it) },
                        label = { Text("اسم الإنتاج") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.slate.sceneNumber,
                            onValueChange = { viewModel.updateSlate(scene = it) },
                            label = { Text("رقم المشهد") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = state.slate.takeNumber.toString(),
                            onValueChange = { viewModel.updateSlate(take = it.toIntOrNull() ?: 1) },
                            label = { Text("رقم اللقطة Take") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = state.slate.directorName,
                        onValueChange = { viewModel.updateSlate(director = it) },
                        label = { Text("المخرج / المصور") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SlateCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = DarkOnSurfaceVariant)
        LtrContent {
            Text(value, style = MonoMetricStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), color = BadgeWarningAmber)
        }
    }
}
