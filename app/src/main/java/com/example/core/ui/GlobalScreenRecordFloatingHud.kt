package com.example.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.theme.MonoMetricStyle
import com.example.core.util.FormatUtils
import com.example.core.ui.LtrContent
import com.example.data.model.ScreenRecordStatus
import com.example.service.ScreenRecordService
import kotlin.math.roundToInt

/**
 * In-app draggable Floating Control Pill HUD shown while Screen Recording is active/paused.
 */
@Composable
fun GlobalScreenRecordFloatingHud(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val session by ScreenRecordService.sessionState.collectAsStateWithLifecycle()
    val showHud = session.config.showFloatingHud &&
        (session.status == ScreenRecordStatus.RECORDING || session.status == ScreenRecordStatus.PAUSED)

    var offsetX by remember { mutableFloatStateOf(20f) }
    var offsetY by remember { mutableFloatStateOf(160f) }

    AnimatedVisibility(visible = showHud, modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xEE101722),
            shadowElevation = 8.dp,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX += dragAmount.x
                        offsetY += dragAmount.y
                    }
                }
                .testTag("screen_record_floating_hud")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (session.status == ScreenRecordStatus.PAUSED) Color(0xFFFFD166) else Color(0xFFFF3B30)
                        )
                )
                LtrContent {
                    Text(
                        text = FormatUtils.formatDuration(session.elapsedMs),
                        style = MonoMetricStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
                IconButton(
                    onClick = {
                        val action = if (session.status == ScreenRecordStatus.PAUSED) {
                            ScreenRecordService.ACTION_RESUME
                        } else {
                            ScreenRecordService.ACTION_PAUSE
                        }
                        ScreenRecordService.sendCommand(context, action)
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (session.status == ScreenRecordStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = "إيقاف/استئناف تسجيل الشاشة",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { ScreenRecordService.sendCommand(context, ScreenRecordService.ACTION_STOP) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "إنهاء تسجيل الشاشة",
                        tint = Color(0xFFFF5252),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
