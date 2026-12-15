package com.example.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.db.PersonalTemplateEntity

@Composable
fun EditorToolTabContent(
    state: EditorUiState,
    templates: List<PersonalTemplateEntity>,
    viewModel: EditorViewModel,
    onAddAudioClick: () -> Unit,
    onAddPipVideoClick: () -> Unit,
    onPickReferenceImage: () -> Unit,
    onImportCubeLut: () -> Unit,
    onExportPortableClick: () -> Unit,
    onImportPortableClick: () -> Unit,
    onImportSrtClick: () -> Unit = {},
    onExportSrtClick: () -> Unit = {},
    onToggleArabicDictation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val clip = state.selectedClip
    var showMiddleCutDialog by remember { mutableStateOf(false) }
    var showOverlayDialog by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (state.activeTab) {
            EditorToolTab.AI_PRIVACY_SYNC -> EditorAiPrivacyAndSyncSheet(state = state, viewModel = viewModel)
            EditorToolTab.TEXT_GRAPHICS -> EditorTextAndTemplatesSheet(state = state, viewModel = viewModel)
            EditorToolTab.SUBTITLES_SRT -> EditorSubtitlesSheet(
                state = state,
                viewModel = viewModel,
                onImportSrtClick = onImportSrtClick,
                onExportSrtClick = onExportSrtClick,
                onToggleArabicDictation = onToggleArabicDictation
            )
            EditorToolTab.COLOR_LAB -> EditorColorLabSheet(
                state = state,
                viewModel = viewModel,
                onPickReferenceImage = onPickReferenceImage,
                onImportCubeLut = onImportCubeLut
            )
            EditorToolTab.GLSL_SHADERS -> EditorShadersSheet(state = state, viewModel = viewModel)
            EditorToolTab.PIP_CHROMA -> EditorPipAndChromaSheet(
                state = state,
                viewModel = viewModel,
                onAddPipClick = onAddPipVideoClick
            )
            EditorToolTab.KEYFRAMES_TRANSITIONS -> EditorKeyframesAndTransitionsSheet(state = state, viewModel = viewModel)
            EditorToolTab.PROCEDURAL_BG -> EditorProceduralBgSheet(viewModel = viewModel)
            EditorToolTab.TIMELINE_CUT -> EditorTimelineCutTab(
                state = state,
                clip = clip,
                viewModel = viewModel,
                onOpenMiddleCut = { showMiddleCutDialog = true },
                onOpenOverlayDialog = { showOverlayDialog = true }
            )
            EditorToolTab.SPEED_MOTION -> EditorSpeedMotionTab(
                clip = clip,
                viewModel = viewModel,
                onAddAudioClick = onAddAudioClick
            )
            EditorToolTab.FRAME_STABILIZE -> EditorFrameStabilizeTab(state = state, clip = clip, viewModel = viewModel)
            EditorToolTab.SMART_PROXY -> EditorSmartProxyTab(state = state, clip = clip, viewModel = viewModel)
            EditorToolTab.PROJECT_TEMPLATES -> EditorProjectTemplatesTab(
                state = state,
                templates = templates,
                viewModel = viewModel,
                onOpenSaveTemplateDialog = { showTemplateDialog = true },
                onExportPortableClick = onExportPortableClick,
                onImportPortableClick = onImportPortableClick
            )
        }
    }

    if (showMiddleCutDialog && clip != null) {
        MiddleCutDialog(
            clip = clip,
            onDismiss = { showMiddleCutDialog = false },
            onConfirm = { startOffset, endOffset ->
                viewModel.deleteMiddleRangeOfSelected(startOffset, endOffset)
                showMiddleCutDialog = false
            }
        )
    }

    if (showOverlayDialog) {
        var label by remember { mutableStateOf("عنوان فرعي") }
        AlertDialog(
            onDismissRequest = { showOverlayDialog = false },
            title = { Text("إضافة طبقة مرتبطة (V2)") },
            text = {
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("اسم الطبقة") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = { viewModel.addLinkedOverlayMarker(label); showOverlayDialog = false }) { Text("إضافة") }
            },
            dismissButton = { TextButton(onClick = { showOverlayDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showTemplateDialog) {
        var name by remember { mutableStateOf("قالب مونتاجي") }
        AlertDialog(
            onDismissRequest = { showTemplateDialog = false },
            title = { Text("حفظ الإعدادات كقالب شخصي") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم القالب") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = { viewModel.saveAsPersonalTemplate(name); showTemplateDialog = false }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showTemplateDialog = false }) { Text("إلغاء") } }
        )
    }
}
