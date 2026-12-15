package com.example.feature.teleprompter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.theme.MonoMetricStyle
import com.example.core.ui.LtrContent
import com.example.core.util.FormatUtils
import com.example.data.local.db.PrompterSceneEntity
import com.example.data.model.CameraFilterPreset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleprompterScriptSheet(
    state: TeleprompterUiState,
    viewModel: TeleprompterViewModel,
    onDismiss: () -> Unit,
    onOpenNewScript: () -> Unit,
    onOpenEditScene: () -> Unit,
    onPlayVideo: (String, String) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("إدارة السكريبت والمشاهد (Room)", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = onOpenNewScript) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("سكريبت")
                    }
                    if (state.scripts.size > 1) {
                        IconButton(onClick = viewModel::deleteActiveScript) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف السكريبت")
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.scripts, key = { it.id }) { s ->
                    FilterChip(
                        selected = s.id == state.activeScript?.id,
                        onClick = { viewModel.selectScript(s) },
                        label = { Text(s.title) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::toggleArabicDictation,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isDictatingArabic) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isDictatingArabic) "إيقاف الإملاء" else "إملاء صوتي عربي")
                }
                FilledTonalButton(onClick = onOpenEditScene, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تعديل / إضافة مشهد")
                }
            }

            Text("سرعة التمرير: ${state.scrollSpeedWpm} كلمة/دقيقة", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.scrollSpeedWpm.toFloat(),
                onValueChange = { viewModel.updateScriptScrollSettings(wpm = it.toInt()) },
                valueRange = 40f..300f
            )

            Text("حجم الخط: ${state.fontSizeSp} sp", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.fontSizeSp.toFloat(),
                onValueChange = { viewModel.updateScriptScrollSettings(fontSizeSp = it.toInt()) },
                valueRange = 18f..52f
            )

            ToggleRow(
                label = "وضع المرآة للزجاج العاكس (Mirror Text)",
                checked = state.mirrorMode,
                onChange = { viewModel.updateScriptScrollSettings(mirrorMode = it) }
            )

            if (state.takes.isNotEmpty()) {
                Text("اللقطات المسجلة (${state.takes.size})", style = MaterialTheme.typography.titleSmall)
                state.takes.forEach { take ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(take.sceneTitle, style = MaterialTheme.typography.titleSmall)
                                LtrContent {
                                    Text(
                                        FormatUtils.formatDuration(take.durationMs),
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { onPlayVideo(take.videoUriString, take.sceneTitle) }) {
                                Text("تشغيل")
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleprompterProToolsSheet(
    state: TeleprompterUiState,
    viewModel: TeleprompterViewModel,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("أدوات الكاميرا والمستشعرات الاحترافية", style = MaterialTheme.typography.titleMedium)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.aeAfLockEnabled,
                    onClick = viewModel::toggleAeAfLock,
                    label = { Text("قفل AF/AE") },
                    leadingIcon = {
                        Icon(
                            if (state.aeAfLockEnabled) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                FilterChip(selected = state.awbLockEnabled, onClick = viewModel::toggleAwbLock, label = { Text("قفل AWB") })
                FilterChip(
                    selected = state.torchEnabled,
                    onClick = viewModel::toggleTorch,
                    enabled = !state.useFrontCamera,
                    label = { Text("فلاش") },
                    leadingIcon = {
                        Icon(
                            if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }

            Text("تعويض التعريض (EV Index: ${state.exposureIndex})", style = MaterialTheme.typography.labelLarge)
            if (state.exposureMax > state.exposureMin) {
                Slider(
                    value = state.exposureIndex.toFloat(),
                    onValueChange = { viewModel.setExposureIndex(it.toInt()) },
                    valueRange = state.exposureMin.toFloat()..state.exposureMax.toFloat()
                )
            }

            Text("فلتر الصورة الفوري", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CameraFilterPreset.entries) { preset ->
                    FilterChip(
                        selected = state.filterPreset == preset,
                        onClick = { viewModel.setFilterPreset(preset) },
                        label = { Text(preset.label) }
                    )
                }
            }

            ToggleRow("تغطية Zebra للإضاءة الزائدة (Y≥245)", state.enableZebra) { viewModel.toggleOverlayOptions(zebra = it) }
            ToggleRow("تحديد الحواف بالليزر (Sobel Focus Peaking)", state.enableFocusPeaking) { viewModel.toggleOverlayOptions(focusPeaking = it) }
            ToggleRow("الهيستوجرام الحي 256 مستوى", state.showHistogram) { viewModel.toggleOverlayOptions(histogram = it) }
            ToggleRow("مؤشر توازن الأفق (Horizon Sensor)", state.showHorizonLevel) { viewModel.toggleOverlayOptions(horizonLevel = it) }
            ToggleRow("دليل خط النظر للكاميرا (Eye-Line Guide)", state.showEyeLineGuide) { viewModel.toggleOverlayOptions(eyeLine = it) }
            ToggleRow("شبكة التثليث (Rule of Thirds)", state.showRuleOfThirds) { viewModel.toggleOverlayOptions(ruleOfThirds = it) }
            ToggleRow("الوضع الوثائقي (طابع التاريخ والوقت المباشر)", state.documentaryTimestampMode) { viewModel.toggleOverlayOptions(docTimestamp = it) }

            ToggleRow("التمرير التلقائي عند الكلام (Voice-Activated)", state.voiceActivatedScroll, viewModel::toggleVoiceActivatedScroll)
            ToggleRow("تمرير النص بأزرار رفع/خفض الصوت", state.volumeButtonScrollEnabled, viewModel::toggleVolumeButtonScroll)
            ToggleRow("بدء/إيقاف التسجيل بالتصفيق (Clap Trigger)", state.clapToRecordEnabled, viewModel::toggleClapToRecord)
            ToggleRow("تسجيل تلقائي عند دخول الوجه أو الحركة", state.motionFaceAutoRecordEnabled, viewModel::toggleMotionFaceAutoRecord)

            Text("المدة المستهدفة للتسجيل (${state.targetDurationSec} ثانية)", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = state.targetDurationSec.toFloat(),
                onValueChange = { viewModel.setTargetDurationSec(it.toInt()) },
                valueRange = 15f..300f
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("مصدر الميكروفون (USB / بلوتوث / داخلي)", style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = viewModel::refreshAudioDevices) { Text("تحديث") }
            }
            state.inputDevices.forEach { dev ->
                FilterChip(
                    selected = state.selectedDeviceId == dev.id,
                    onClick = { viewModel.selectAudioDevice(dev.id) },
                    label = { Text("${dev.name} (${dev.typeLabel})") }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun NewScriptDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء سكريبت جديد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان السكريبت") }, singleLine = true)
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("نص المشهد الأول") }, minLines = 3)
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(title, body) }, enabled = title.isNotBlank()) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun EditSceneDialog(
    scenesCount: Int,
    activeScene: PrompterSceneEntity?,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, Int) -> Unit
) {
    var heading by remember { mutableStateOf(activeScene?.heading ?: "المشهد ${scenesCount + 1}") }
    var body by remember { mutableStateOf(activeScene?.bodyText ?: "") }
    var isNew by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تحرير نص المشهد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("إضافة كمشهد جديد")
                    Switch(checked = isNew, onCheckedChange = {
                        isNew = it
                        if (it) {
                            heading = "المشهد ${scenesCount + 1}"
                            body = ""
                        } else {
                            heading = activeScene?.heading ?: ""
                            body = activeScene?.bodyText ?: ""
                        }
                    })
                }
                OutlinedTextField(value = heading, onValueChange = { heading = it }, label = { Text("عنوان المشهد") }, singleLine = true)
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("النص العربي") }, minLines = 4)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(if (isNew) 0L else (activeScene?.id ?: 0L), heading, body, 30) },
                enabled = body.isNotBlank()
            ) { Text("حفظ المشهد") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun BadgePill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.25f), shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
