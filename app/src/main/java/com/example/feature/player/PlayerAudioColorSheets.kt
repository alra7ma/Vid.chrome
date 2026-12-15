package com.example.feature.player

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.data.model.EqPreset
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioAndEqSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onToggleSkipSilence: () -> Unit,
    onToggleNightDialogue: () -> Unit,
    onLoudnessChange: (Int) -> Unit,
    onPresetSelected: (EqPreset) -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onSelectAudioTrack: (AudioTrackOption) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("الصوت، السرعة، والموازن الصوتي", style = MaterialTheme.typography.titleLarge)
                }
            }
            item {
                Text("سرعة التشغيل:", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.05f,
                            onClick = { onSpeedSelected(spd) },
                            label = { LtrContent { Text("${spd}x") } }
                        )
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تخطي الصمت لحظياً (Live Skip Silence)", style = MaterialTheme.typography.titleSmall)
                        Text("يتجاوز فواصل السكوت تلقائياً في المحاضرات والبودكاست", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.skipSilenceEnabled, onCheckedChange = { onToggleSkipSilence() })
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تعزيز الحوارات الليلية (Night Dialogue)", style = MaterialTheme.typography.titleSmall)
                        Text("يرفع وضوح الكلام ويخفف الانفجارات والجهير", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.nightDialogueBoost, onCheckedChange = { onToggleNightDialogue() })
                }
            }
            item {
                Text("مضخم الصوت (LoudnessEnhancer): +\u2066${state.audioFxState.loudnessGainMb} mB\u2069", style = MaterialTheme.typography.titleSmall)
                Slider(value = state.audioFxState.loudnessGainMb.toFloat(), onValueChange = { onLoudnessChange(it.toInt()) }, valueRange = 0f..1500f)
            }
            item {
                Text("أوضاع الموازن (Equalizer):", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EqPreset.entries.forEach { preset ->
                        FilterChip(selected = state.audioFxState.activePreset == preset, onClick = { onPresetSelected(preset) }, label = { Text(preset.labelAr) })
                    }
                }
            }
            if (state.audioFxState.isSupported && state.audioFxState.bandCount > 0) {
                items(state.audioFxState.bandCount) { bandIdx ->
                    val freq = state.audioFxState.bandCenterHz.getOrElse(bandIdx) { 1000 }
                    val lvl = state.audioFxState.bandLevelsMb.getOrElse(bandIdx) { 0 }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LtrContent {
                            Text(if (freq >= 1000) "${freq / 1000}kHz" else "${freq}Hz", style = MonoMetricStyle, modifier = Modifier.width(56.dp))
                        }
                        Slider(
                            value = lvl.toFloat(),
                            onValueChange = { onBandLevelChange(bandIdx, it.toInt()) },
                            valueRange = state.audioFxState.minBandLevelMb.toFloat()..state.audioFxState.maxBandLevelMb.toFloat(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            if (state.audioTracks.isNotEmpty()) {
                item { HorizontalDivider(); Spacer(modifier = Modifier.height(6.dp)); Text("المسارات الصوتية المتاحة:", style = MaterialTheme.typography.titleSmall) }
                items(state.audioTracks) { track ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onSelectAudioTrack(track) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (track.isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(track.label, style = MaterialTheme.typography.bodyMedium)
                            if (track.isSelected) Icon(Icons.Rounded.Check, contentDescription = "محدد")
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPaletteAndEyeSheet(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onToggleAmbient: () -> Unit,
    onToggleNightEye: () -> Unit,
    onColorChange: (Float, Float, Float) -> Unit,
    onOpenEyedropper: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("الألوان، الإضاءة المحيطية وقطّارة الألوان", style = MaterialTheme.typography.titleLarge)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("إضاءة محيطية ديناميكية (Ambient Mode)", style = MaterialTheme.typography.titleSmall)
                    Text("توهج متناغم خلف الفيديو من ألوان اللقطة الحالية", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.ambientLightingEnabled, onCheckedChange = { onToggleAmbient() })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("وضع راحة العين الليلي", style = MaterialTheme.typography.titleSmall)
                    Text("فلتر دافئ يقلل الضوء الأزرق أثناء المشاهدة الليلية", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.nightEyeComfortEnabled, onCheckedChange = { onToggleNightEye() })
            }
            Text("السطوع والتباين والتشبع:", style = MaterialTheme.typography.titleSmall)
            Text("التباين: \u2066${String.format(Locale.US, "%.2f", state.colorContrast)}\u2069", style = MaterialTheme.typography.labelMedium)
            Slider(value = state.colorContrast, onValueChange = { onColorChange(state.colorBrightness, it, state.colorSaturation) }, valueRange = 0.7f..1.5f)
            Text("التشبع اللوني: \u2066${String.format(Locale.US, "%.2f", state.colorSaturation)}\u2069", style = MaterialTheme.typography.labelMedium)
            Slider(value = state.colorSaturation, onValueChange = { onColorChange(state.colorBrightness, state.colorContrast, it) }, valueRange = 0f..1.8f)

            state.paletteSwatches?.let { swatches ->
                Text("لوحة الألوان السائدة (Palette API):", style = MaterialTheme.typography.titleSmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("أساسي" to swatches.dominantInt, "حيوي" to swatches.vibrantInt, "داكن" to swatches.darkVibrantInt).forEach { (label, colorInt) ->
                        val hex = String.format(Locale.US, "#%06X", 0xFFFFFF and colorInt)
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).clickable { clipboard.setText(AnnotatedString(hex)) }) {
                            Box(modifier = Modifier.size(44.dp).clip(CircleShape).background(Color(colorInt)).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall)
                            LtrContent { Text(hex, style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary) }
                        }
                    }
                }
            }
            Button(onClick = { onDismiss(); onOpenEyedropper() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Colorize, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("فتح قطّارة الألوان على الإطار الحالي")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun EyedropperOverlay(
    bitmap: Bitmap,
    selectedHex: String?,
    selectedColorInt: Int?,
    onSampleNormalized: (Float, Float) -> Unit,
    onClose: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    Surface(color = Color.Black.copy(alpha = 0.92f), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("قطّارة الألوان: المس أي نقطة على الإطار لاستخراج كود اللون", style = MaterialTheme.typography.titleSmall, color = Color.White)
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "إطار المعاينة لقطّارة الألوان",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(240.dp).pointerInput(bitmap) {
                    detectTapGestures { offset ->
                        onSampleNormalized((offset.x / size.width.toFloat()).coerceIn(0f, 1f), (offset.y / size.height.toFloat()).coerceIn(0f, 1f))
                    }
                }
            )
            if (selectedHex != null && selectedColorInt != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(selectedColorInt)).border(2.dp, Color.White, CircleShape))
                    LtrContent { Text(selectedHex, style = MonoMetricStyle, color = Color.White) }
                    IconButton(onClick = { clipboard.setText(AnnotatedString(selectedHex)) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "نسخ اللون", tint = Color.White)
                    }
                }
            }
            Button(onClick = onClose) { Text("إغلاق القطّارة") }
        }
    }
}
