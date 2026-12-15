package com.example.feature.teleprompter

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.theme.BadgeDangerRed
import com.example.core.theme.BadgeLiveRed
import com.example.core.theme.BadgeSkyBlue
import com.example.core.theme.BadgeSubtleSlate
import com.example.core.theme.BadgeSuccessMint
import com.example.core.theme.BadgeWarningAmber
import com.example.core.theme.BadgeWarningOrange
import com.example.core.theme.HudBlackScrim
import com.example.core.theme.HudScrimBarDark
import com.example.core.theme.HudScrimDockDark
import com.example.core.theme.HudScriptBoxScrim
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.local.db.PrompterSceneEntity
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun TeleprompterPermissionPrompt(
    permissionRequestedOnce: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "كاميرا المُلَقّن الاحترافية (Teleprompter Pro)",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "يتطلب المُلَقّن صلاحية الكاميرا والميكروفون للتسجيل الاحترافي والإملاء الصوتي بالعربية.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onRequestPermissions,
            modifier = Modifier.testTag("teleprompter_grant_camera_button")
        ) {
            Text("منح صلاحية الكاميرا والصوت")
        }
        if (permissionRequestedOnce) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenAppSettings) {
                Text("فتح إعدادات التطبيق", color = Color.White)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onBack) { Text("رجوع") }
    }
}

@Composable
internal fun TeleprompterTopTelemetryBar(
    state: TeleprompterUiState,
    activeScene: PrompterSceneEntity?,
    documentaryClockText: String,
    onBack: () -> Unit,
    onOpenScripts: () -> Unit,
    onOpenProTools: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HudScrimBarDark)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("teleprompter_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
            }
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onOpenScripts),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(state.activeScript?.title ?: "المُلَقّن الذكي", style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
                Text(activeScene?.heading ?: "انقر لاختيار أو تعديل السكريبت", style = MaterialTheme.typography.labelSmall, color = BadgeSuccessMint)
            }
            IconButton(onClick = onOpenProTools, modifier = Modifier.size(48.dp).testTag("teleprompter_pro_tools_btn")) {
                Icon(Icons.Rounded.Tune, contentDescription = "أدوات الكاميرا الاحترافية", tint = Color.White)
            }
        }

        val elapsedSec = state.recordingElapsedMs / 1000f
        val targetSec = state.targetDurationSec.coerceAtLeast(1).toFloat()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LtrContent {
                Text(
                    text = "${FormatUtils.formatDuration(state.recordingElapsedMs)} / ${FormatUtils.formatDuration(state.targetDurationSec * 1000L)}",
                    style = MonoMetricStyle.copy(fontSize = 11.sp),
                    color = if (elapsedSec > targetSec) BadgeDangerRed else Color.White
                )
            }
            LinearProgressIndicator(
                progress = { (elapsedSec / targetSec).coerceIn(0f, 1f) },
                modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (elapsedSec > targetSec) BadgeDangerRed else BadgeSuccessMint,
                trackColor = Color.White.copy(alpha = 0.25f)
            )
            LtrContent {
                Text(
                    text = "${String.format(Locale.US, "%.1f", abs(state.horizonTilt.rollDegrees))}°",
                    style = MonoMetricStyle.copy(fontSize = 11.sp),
                    color = if (state.horizonTilt.isLevel) BadgeSuccessMint else BadgeWarningAmber
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.documentaryTimestampMode && documentaryClockText.isNotBlank()) {
                Surface(color = HudBlackScrim, shape = RoundedCornerShape(6.dp)) {
                    LtrContent {
                        Text(
                            "REC • $documentaryClockText",
                            style = MonoMetricStyle.copy(fontSize = 11.sp),
                            color = BadgeWarningAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.voiceActivatedScroll) {
                    BadgePill(
                        if (state.isVoiceCurrentlySpeaking) "الصوت نشط" else "تمرير صوتي",
                        if (state.isVoiceCurrentlySpeaking) BadgeSuccessMint else BadgeSubtleSlate
                    )
                }
                if (state.clapToRecordEnabled) BadgePill("تصفيق للتسجيل", BadgeWarningOrange)
                if (state.motionFaceAutoRecordEnabled) BadgePill("رصد وجه تلقائي", BadgeSkyBlue)
            }
        }
    }
}

@Composable
internal fun TeleprompterScriptBox(
    activeScene: PrompterSceneEntity?,
    mirrorMode: Boolean,
    fontSizeSp: Float,
    scriptScrollState: ScrollState,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .padding(top = 122.dp, start = 18.dp, end = 18.dp)
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(HudScriptBoxScrim)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scriptScrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .graphicsLayer { scaleX = if (mirrorMode) -1f else 1f }
        ) {
            Text(
                text = activeScene?.bodyText?.ifBlank { "انقر على زر 'النصوص والمشاهد' لكتابة النص أو الإملاء بالعربية." }
                    ?: "اكتب السكريبت الخاص بك للبدء...",
                color = Color.White,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.42f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Start
            )
            Spacer(modifier = Modifier.height(140.dp))
        }
    }
}

@Composable
internal fun TeleprompterBottomControlDock(
    state: TeleprompterUiState,
    onSelectScene: (Long) -> Unit,
    onOpenScripts: () -> Unit,
    onToggleScrolling: () -> Unit,
    onToggleRecord: () -> Unit,
    onTogglePauseRecord: () -> Unit,
    onToggleMirror: () -> Unit,
    onSwitchCamera: () -> Unit,
    onMergeTakes: () -> Unit,
    onOpenEditor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HudScrimDockDark)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.scenes.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                items(state.scenes, key = { it.id }) { sc ->
                    val recordedTake = state.takes.firstOrNull { it.sceneId == sc.id }
                    FilterChip(
                        selected = sc.id == state.selectedSceneId,
                        onClick = { onSelectScene(sc.id) },
                        label = { Text(if (recordedTake != null) "${sc.heading} ✓" else sc.heading, maxLines = 1) },
                        leadingIcon = if (recordedTake != null) {
                            { Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = BadgeSuccessMint) }
                        } else null
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(onClick = onOpenScripts, modifier = Modifier.size(48.dp)) { Icon(Icons.Rounded.EditNote, contentDescription = "النصوص والمشاهد") }
            FilledTonalIconButton(onClick = onToggleScrolling, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (state.isScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isScrolling) "إيقاف التمرير" else "بدء التمرير"
                )
            }
            Surface(
                shape = CircleShape,
                color = if (state.isRecording) BadgeLiveRed else Color.White,
                modifier = Modifier.size(66.dp).clickable(onClick = onToggleRecord).testTag("teleprompter_record_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        contentDescription = if (state.isRecording) "إنهاء اللقطة" else "تسجيل اللقطة",
                        tint = if (state.isRecording) Color.White else BadgeLiveRed,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            if (state.isRecording) {
                FilledTonalIconButton(onClick = onTogglePauseRecord, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (state.isPaused) "استئناف التسجيل" else "إيقاف مؤقت للتسجيل"
                    )
                }
            } else {
                FilledTonalIconButton(onClick = onToggleMirror, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Flip, contentDescription = "وضع المرآة")
                }
            }
            FilledTonalIconButton(onClick = onSwitchCamera, modifier = Modifier.size(48.dp)) { Icon(Icons.Rounded.Cameraswitch, contentDescription = "تبديل الكاميرا") }
        }

        if (state.takes.isNotEmpty() || state.lastSavedVideoUri.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.takes.size >= 2) {
                    Button(
                        onClick = onMergeTakes,
                        enabled = !state.isMergingTakes,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isMergingTakes) "جاري دمج ${state.takes.size} لقطات..." else "دمج اللقطات (${state.takes.size})", maxLines = 1)
                    }
                }
                if (state.lastSavedVideoUri.isNotBlank()) {
                    FilledTonalButton(
                        onClick = { onOpenEditor(state.lastSavedVideoUri) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إرسال للمحرر", maxLines = 1)
                    }
                }
            }
        }
    }
}
