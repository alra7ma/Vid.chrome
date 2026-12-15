package com.example.feature.tasks

import androidx.compose.runtime.Immutable
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.TaskLogEntity
import com.example.data.model.ActiveTaskState

@Immutable
data class TaskCenterUiState(
    val activeTasks: List<ActiveTaskState> = emptyList(),
    val taskHistory: List<TaskLogEntity> = emptyList(),
    val recipes: List<AutomationRecipeEntity> = emptyList(),
    val runningRecipeId: Long? = null,
    val statusMessage: String? = null
)
