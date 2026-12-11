package com.example.ui.screens.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.core.util.FormatUtils
import com.example.core.util.LtrContent
import com.example.data.editor.EditorFontChoice
import com.example.data.editor.MotionTemplateType
import com.example.data.editor.TextAnimationStyle
import com.example.data.editor.WatermarkMotionMode
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorTextAndTemplatesSheet(
    state: EditorUiState,
    viewModel: EditorViewModel
) {
    val clipboard = LocalClipboardManager.current
    var textInput by remember { mutableStateOf("أهلاً بكم في فيديوهاتك") }
    var selectedFont by remember { mutableStateOf(EditorFontChoice.CAIRO) }
    var selectedAnim by remember { mutableStateOf(TextAnimationStyle.TYPEWRITER) }
    var textGlow by remember { mutableStateOf(true) }
    var useTextMatte by remember { mutableStateOf(false) }

    var selectedTemplate by remember { mutableStateOf(MotionTemplateType.LOWER_THIRD_NAME) }
    var templatePrimary by remember { mutableStateOf("أحمد العتيبي") }
    var templateSecondary by remember { mutableStateOf("صانع محتوى تقني") }
    var qrUrlInput by remember { mutableStateOf("https://youtube.com") }

    var chapterTitleInput by remember { mutableStateOf("المقدمة") }
    val stamp = state.project.stampWatermark
    var watermarkInput by remember(stamp.watermarkText) { mutableStateOf(stamp.watermarkText) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Arabic Typography & Video-Inside-Text Matte
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Title, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("نصوص عربية وقناع الفيديو داخل الحروف", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("اكتب النص العربي") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_rich_text_input")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EditorFontChoice.entries.forEach { font ->
                        FilterChip(
                            selected = selectedFont == font,
                            onClick = { selectedFont = font },
                            label = { Text(font.labelAr) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextAnimationStyle.entries.forEach { anim ->
                        FilterChip(
                            selected = selectedAnim == anim,
                            onClick = { selectedAnim = anim },
                            label = { Text(anim.labelAr) }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("توهج نيون (Glow)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = textGlow, onCheckedChange = { textGlow = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("قناع الفيديو داخل النص (Video-Inside-Text Matte)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = useTextMatte, onCheckedChange = { useTextMatte = it })
                }
                Button(
                    onClick = {
                        viewModel.addRichTextOverlay(
                            text = textInput,
                            font = selectedFont,
                            animation = selectedAnim,
                            colorArgb = 0xFFFFFFFFL,
                            glowEnabled = textGlow,
                            isVideoInsideTextMatte = useTextMatte
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_add_rich_text_button")
                ) {
                    Text(if (useTextMatte) "إضافة قناع فيديو داخل النص" else "إضافة النص عند المؤشر")
                }

                state.project.textOverlays.forEach { item ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${if (item.isVideoInsideTextMatte) "Matte: " else ""}${item.text} (${item.animation.labelAr})",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.removeTextOverlay(item.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف النص")
                        }
                    }
                }
            }
        }

        // 2. Animated Motion Templates & Dynamic QR Code
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("قوالب البداية والختام، Lower Thirds، وQR", style = MaterialTheme.typography.titleSmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MotionTemplateType.entries.forEach { tpl ->
                        FilterChip(
                            selected = selectedTemplate == tpl,
                            onClick = { selectedTemplate = tpl },
                            label = { Text(tpl.labelAr) }
                        )
                    }
                }
                OutlinedTextField(
                    value = templatePrimary,
                    onValueChange = { templatePrimary = it },
                    label = {
                        Text(
                            when (selectedTemplate) {
                                MotionTemplateType.STAT_COUNTER_CARD -> "الرقم المستهدف (مثال: 100000+)"
                                MotionTemplateType.DYNAMIC_QR_CODE -> "عنوان رمز QR"
                                else -> "العنوان الرئيسي"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedTemplate == MotionTemplateType.DYNAMIC_QR_CODE) {
                    OutlinedTextField(
                        value = qrUrlInput,
                        onValueChange = { qrUrlInput = it },
                        label = { Text("الرابط أو النص داخل QR") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = templateSecondary,
                        onValueChange = { templateSecondary = it },
                        label = { Text("الوصف الثانوي") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                FilledTonalButton(
                    onClick = {
                        viewModel.addMotionTemplate(
                            type = selectedTemplate,
                            primaryText = templatePrimary,
                            secondaryText = templateSecondary,
                            qrPayload = qrUrlInput
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_add_motion_template_button")
                ) {
                    Text("إضافة القالب عند المؤشر")
                }
                state.project.motionGraphics.forEach { g ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${g.type.labelAr}: ${g.primaryText}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { viewModel.removeMotionGraphic(g.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف القالب")
                        }
                    }
                }
            }
        }

        // 3. In-Video Chapter Progress Bar & YouTube Chapter Formatter
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("فصول الفيديو وشريط التقدم المدمج", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = state.project.showChapterProgressBar, onCheckedChange = { viewModel.toggleChapterProgressBar() })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = chapterTitleInput,
                        onValueChange = { chapterTitleInput = it },
                        label = { Text("عنوان الفصل") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = { viewModel.addChapterAtPlayhead(chapterTitleInput) }) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إضافة")
                    }
                }
                state.project.chapterMarkers.forEach { ch ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        LtrContent {
                            Text("${FormatUtils.formatDuration(ch.startMs)}  •  ${ch.title}", style = MonoMetricStyle)
                        }
                        IconButton(onClick = { viewModel.removeChapterMarker(ch.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الفصل")
                        }
                    }
                }
                if (state.project.chapterMarkers.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(viewModel.getFormattedYouTubeChapters()))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_copy_youtube_chapters_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("نسخ فصول يوتيوب الجاهزة (00:00 Title)")
                    }
                }
            }
        }

        // 4. Burned-in Timecode / Date Stamp & Anti-Piracy Watermark
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("الوقت المحروق والعلامة المائية المضادة للسرقة", style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("طبع رمز الوقت (Timecode HH:MM:SS:FF)", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = stamp.burnedTimecodeEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateStampWatermark { it.copy(burnedTimecodeEnabled = enabled) }
                        }
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("إرفاق التاريخ مع الوقت", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = stamp.includeDateStamp,
                        onCheckedChange = { inc ->
                            viewModel.updateStampWatermark { it.copy(includeDateStamp = inc) }
                        }
                    )
                }
                OutlinedTextField(
                    value = watermarkInput,
                    onValueChange = {
                        watermarkInput = it
                        viewModel.updateStampWatermark { cfg -> cfg.copy(watermarkText = it) }
                    },
                    label = { Text("نص العلامة المائية (مثال: @Vidyohatek)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatermarkMotionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = stamp.watermarkMode == mode,
                            onClick = { viewModel.updateStampWatermark { it.copy(watermarkMode = mode) } },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }
                if (stamp.watermarkMode != WatermarkMotionMode.NONE) {
                    Text("شفافية العلامة (${(stamp.watermarkOpacity * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = stamp.watermarkOpacity,
                        onValueChange = { op -> viewModel.updateStampWatermark { it.copy(watermarkOpacity = op) } },
                        valueRange = 0.1f..0.95f
                    )
                }
            }
        }
    }
}
