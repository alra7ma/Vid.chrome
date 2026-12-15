package com.example.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.theme.BadgePlayheadPink
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.MonoMetricStyle
import com.example.core.theme.ScopeBlueChannel
import com.example.core.theme.ScopeBlueLine
import com.example.core.theme.ScopeCanvasBg
import com.example.core.theme.ScopeClipLineRed
import com.example.core.theme.ScopeClipRed
import com.example.core.theme.ScopePanelBg
import com.example.core.ui.LtrContent
import com.example.data.model.ColorWheelValue
import com.example.data.model.VideoScopeData
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun VideoScopesPanel(scopes: VideoScopeData, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ScopePanelBg),
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_scopes_panel")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "مراقب الإشارة (RGB Histogram + Luma Waveform)",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                LtrContent {
                    Text(
                        "Clip ${String.format(Locale.US, "%.1f%%", scopes.highlightClippedPct)} • Crush ${String.format(Locale.US, "%.1f%%", scopes.shadowCrushedPct)}",
                        style = MonoMetricStyle,
                        color = if (scopes.highlightClippedPct > 3f) ScopeClipRed else BadgeSuccessMint
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(78.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(76.dp)
                        .background(ScopeCanvasBg, RoundedCornerShape(8.dp))
                ) {
                    val w = size.width
                    val h = size.height
                    fun drawChannel(bins: FloatArray, color: Color) {
                        if (bins.isEmpty()) return
                        val path = Path()
                        path.moveTo(0f, h)
                        val step = w / (bins.size - 1).coerceAtLeast(1)
                        bins.forEachIndexed { idx, v ->
                            val x = idx * step
                            val y = h - (v.coerceIn(0f, 1f) * (h - 6f))
                            path.lineTo(x, y)
                        }
                        path.lineTo(w, h)
                        drawPath(path, color.copy(alpha = 0.25f))
                        drawPath(path, color, style = Stroke(width = 1.6f))
                    }
                    drawChannel(scopes.redHistogram, BadgePlayheadPink)
                    drawChannel(scopes.greenHistogram, BadgeSuccessMint)
                    drawChannel(scopes.blueHistogram, ScopeBlueChannel)
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(76.dp)
                        .background(ScopeCanvasBg, RoundedCornerShape(8.dp))
                ) {
                    val w = size.width
                    val h = size.height
                    drawLine(ScopeClipLineRed, Offset(0f, h * 0.06f), Offset(w, h * 0.06f), 1f)
                    drawLine(ScopeBlueLine, Offset(0f, h * 0.96f), Offset(w, h * 0.96f), 1f)
                    val cols = scopes.lumaWaveformColumns
                    if (cols.isNotEmpty()) {
                        val cw = w / cols.size.toFloat()
                        cols.forEachIndexed { cx, rows ->
                            val rh = h / rows.size.coerceAtLeast(1).toFloat()
                            rows.forEachIndexed { ry, density ->
                                if (density > 0.03f) {
                                    val y = h - ((ry + 1) * rh)
                                    drawRect(
                                        color = BadgeSuccessMint.copy(alpha = (0.18f + density * 0.82f).coerceIn(0f, 1f)),
                                        topLeft = Offset(cx * cw, y),
                                        size = Size(cw.coerceAtLeast(1.5f), rh.coerceAtLeast(1.5f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InteractiveColorWheel(
    wheel: ColorWheelValue,
    onChange: (ColorWheelValue) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .pointerInput(wheel) {
                detectTapGestures { pos ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = (minOf(size.width, size.height) / 2f) - 4f
                    val dx = pos.x - cx
                    val dy = pos.y - cy
                    val dist = (hypot(dx, dy) / maxR.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val deg = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                    onChange(wheel.copy(hueDeg = deg, saturation = dist))
                }
            }
            .pointerInput(wheel) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val pos = change.position
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = (minOf(size.width, size.height) / 2f) - 4f
                    val dx = pos.x - cx
                    val dy = pos.y - cy
                    val dist = (hypot(dx, dy) / maxR.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val deg = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                    onChange(wheel.copy(hueDeg = deg, saturation = dist))
                }
            }
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val r = (minOf(size.width, size.height) / 2f) - 4f
            val center = Offset(size.width / 2f, size.height / 2f)
            val sweepColors = listOf(
                Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
            )
            drawCircle(
                brush = Brush.sweepGradient(sweepColors, center = center),
                radius = r,
                center = center
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.85f), Color.Transparent),
                    center = center,
                    radius = r
                ),
                radius = r,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.4f),
                radius = r,
                center = center,
                style = Stroke(width = 2f)
            )
            val rad = Math.toRadians(wheel.hueDeg.toDouble())
            val px = center.x + (cos(rad) * r * wheel.saturation).toFloat()
            val py = center.y + (sin(rad) * r * wheel.saturation).toFloat()
            drawCircle(color = Color.Black, radius = 7.dp.toPx(), center = Offset(px, py))
            drawCircle(color = Color.White, radius = 5.dp.toPx(), center = Offset(px, py))
        }
    }
}

@Composable
internal fun ColorMetricSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    formattedLtr: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            LtrContent {
                Text(formattedLtr, style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
            }
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
    }
}
