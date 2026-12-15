package com.example.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.model.PipelineStepAction

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateRecipeDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, List<PipelineStepAction>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val selectedSteps = remember { mutableStateListOf<PipelineStepAction>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("بناء وصفة أتمتة جديدة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم الوصفة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("اختر الخطوات بالترتيب (خطوة أو أكثر):", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PipelineStepAction.entries.forEach { step ->
                        val picked = selectedSteps.contains(step)
                        FilterChip(
                            selected = picked,
                            onClick = {
                                if (picked) selectedSteps.remove(step) else selectedSteps.add(step)
                            },
                            label = { Text(step.titleAr) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, selectedSteps.toList()) },
                enabled = name.isNotBlank() && selectedSteps.isNotEmpty()
            ) {
                Text("حفظ الوصفة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
