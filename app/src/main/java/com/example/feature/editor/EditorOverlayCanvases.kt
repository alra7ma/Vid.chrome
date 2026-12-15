package com.example.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.BadgeSuccessMintTranslucent
import com.example.core.theme.BadgeTealTrack
import com.example.core.theme.BadgeTealTrackTranslucent
import com.example.core.theme.BadgeWarningAmber
import com.example.core.theme.HudBlackScrim
import com.example.core.theme.MonoMetricStyle
import com.example.core.theme.OverlayEyedropperBadge
import com.example.core.theme.OverlayTrackBadge
import com.example.core.theme.SafeZoneDangerBg
import com.example.core.ui.LtrContent
import com.example.data.model.EditorPipLayer
import com.example.data.model.NormalizedPathPoint
import com.example.data.model.SafeZoneOverlayMode
import kotlin.math.roundToInt

@Composable
fun MiniBadge(text: String, bgColor: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bgColor) {
        LtrContent { Text(text = text, style = MonoMetricStyle, color = Color.White, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) }
    }
}

@Composable
fun SafeZoneOverlayCanvas(mode: SafeZoneOverlayMode, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height
        val strokeColor = Color.White.copy(alpha = 0.65f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        when (mode) {
            SafeZoneOverlayMode.RULE_OF_THIRDS -> for (i in 1..2) {
                drawLine(strokeColor, Offset((w * i) / 3f, 0f), Offset((w * i) / 3f, h), strokeWidth = 1.5f)
                drawLine(strokeColor, Offset(0f, (h * i) / 3f), Offset(w, (h * i) / 3f), strokeWidth = 1.5f)
            }
            SafeZoneOverlayMode.GOLDEN_RATIO -> {
                val phi = 0.382f
                listOf(w * phi, w * (1f - phi)).forEach { x -> drawLine(BadgeWarningAmber.copy(alpha = 0.8f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.8f, pathEffect = dash) }
                listOf(h * phi, h * (1f - phi)).forEach { y -> drawLine(BadgeWarningAmber.copy(alpha = 0.8f), Offset(0f, y), Offset(w, y), strokeWidth = 1.8f, pathEffect = dash) }
            }
            SafeZoneOverlayMode.REELS_SAFE_ZONE -> {
                val topMargin = h * 0.14f; val bottomMargin = h * 0.24f; val rightMargin = w * 0.14f
                drawRect(SafeZoneDangerBg, Offset.Zero, Size(w, topMargin))
                drawRect(SafeZoneDangerBg, Offset(0f, h - bottomMargin), Size(w, bottomMargin))
                drawRect(BadgeSuccessMintTranslucent, Offset(w * 0.04f, topMargin), Size(w - rightMargin - w * 0.04f, h - topMargin - bottomMargin), style = Stroke(width = 2f, pathEffect = dash))
            }
            SafeZoneOverlayMode.NONE -> Unit
        }
    }
}

@Composable
fun SplitCompareOverlay(splitCompareX: Float, onSplitCompareXChange: (Float) -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().pointerInput(Unit) {
            detectDragGestures { change, _ ->
                change.consume()
                onSplitCompareXChange((change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0.08f, 0.92f))
            }
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val x = size.width * splitCompareX.coerceIn(0.08f, 0.92f)
            drawLine(BadgeSuccessMint, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
            drawCircle(BadgeSuccessMint, radius = 10f, center = Offset(x, size.height / 2f))
        }
        Row(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            MiniBadge("الأصل (قبل)", HudBlackScrim); MiniBadge("المعدّل (بعد)", BadgeTealTrack.copy(alpha = 0.67f))
        }
    }
}

@Composable
fun EyedropperTapOverlay(onTap: (Float, Float) -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(BadgeSuccessMint.copy(alpha = 0.13f)).pointerInput(Unit) {
            detectTapGestures { offset ->
                onTap((offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f), (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f))
            }
        }
    ) { MiniBadge("اضغط على منطقة بيضاء لموازنة اللون", OverlayEyedropperBadge) }
}

@Composable
fun CornerWarpOverlay(selectedPip: EditorPipLayer, onWarpCornerDrag: (Int, Float, Float) -> Unit) {
    val w = selectedPip.perspectiveWarp
    val corners = listOf(w.topLeftX to w.topLeftY, w.topRightX to w.topRightY, w.bottomLeftX to w.bottomLeftY, w.bottomRightX to w.bottomRightY)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f); val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pts = corners.map { (cx, cy) -> Offset(cx * size.width, cy * size.height) }
            val quadColor = BadgeWarningAmber
            drawLine(quadColor, pts[0], pts[1], 2.5f); drawLine(quadColor, pts[1], pts[3], 2.5f)
            drawLine(quadColor, pts[3], pts[2], 2.5f); drawLine(quadColor, pts[2], pts[0], 2.5f)
        }
        corners.forEachIndexed { idx, (cx, cy) ->
            Box(
                modifier = Modifier
                    .offset { IntOffset((cx * boxW).roundToInt() - 18, (cy * boxH).roundToInt() - 18) }
                    .size(20.dp).clip(CircleShape).background(BadgeWarningAmber).border(2.dp, Color.Black, CircleShape)
                    .pointerInput(idx, selectedPip.id) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onWarpCornerDrag(idx, (cx + dragAmount.x / boxW).coerceIn(-0.15f, 1.15f), (cy + dragAmount.y / boxH).coerceIn(-0.15f, 1.15f))
                        }
                    }
            )
        }
    }
}

@Composable
fun ObjectTrackPickOverlay(onObjectTrackTap: (Float, Float) -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(BadgeWarningAmber.copy(alpha = 0.16f)).pointerInput(Unit) {
            detectTapGestures { offset ->
                onObjectTrackTap((offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f), (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f))
            }
        }
    ) { MiniBadge("اضغط على الجسم المتحرك لتتبعه", OverlayTrackBadge) }
}

@Composable
fun FreehandDrawOverlay(
    pendingPoints: List<NormalizedPathPoint>,
    colorArgb: Long,
    onFreehandPoint: (Float, Float) -> Unit,
    onFreehandEnd: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().background(BadgeSuccessMint.copy(alpha = 0.09f)).pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { start -> onFreehandPoint(start.x / size.width.toFloat().coerceAtLeast(1f), start.y / size.height.toFloat().coerceAtLeast(1f)) },
                onDrag = { change, _ -> change.consume(); onFreehandPoint(change.position.x / size.width.toFloat().coerceAtLeast(1f), change.position.y / size.height.toFloat().coerceAtLeast(1f)) },
                onDragEnd = { onFreehandEnd() }
            )
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (pendingPoints.size >= 2) {
                val path = Path().apply {
                    moveTo(pendingPoints.first().x * size.width, pendingPoints.first().y * size.height)
                    pendingPoints.drop(1).forEach { pt -> lineTo(pt.x * size.width, pt.y * size.height) }
                }
                drawPath(path, Color(colorArgb), style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        MiniBadge("ارسم بإصبعك على الشاشة", BadgeTealTrackTranslucent)
    }
}
