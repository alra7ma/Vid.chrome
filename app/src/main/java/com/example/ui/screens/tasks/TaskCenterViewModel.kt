package com.example.ui.screens.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.AutomationRecipeDao
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.TaskLogEntity
import com.example.data.repository.StudioRepository
import com.example.data.tasks.ActiveTaskState
import com.example.data.tasks.AutomationPipelineRunner
import com.example.data.tasks.PipelineStepAction
import com.example.data.tasks.TaskCenterManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TaskCenterUiState(
    val activeTasks: List<ActiveTaskState> = emptyList(),
    val taskHistory: List<TaskLogEntity> = emptyList(),
    val recipes: List<AutomationRecipeEntity> = emptyList(),
    val runningRecipeId: Long? = null,
    val statusMessage: String? = null
)

class TaskCenterViewModel(
    private val taskCenterManager: TaskCenterManager,
    private val studioRepository: StudioRepository,
    private val automationRecipeDao: AutomationRecipeDao,
    private val pipelineRunner: AutomationPipelineRunner
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskCenterUiState())
    val uiState: StateFlow<TaskCenterUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            pipelineRunner.ensureDefaultRecipesSeeded()
        }
        viewModelScope.launch {
            combine(
                taskCenterManager.activeTasks,
                studioRepository.recentTaskLogs,
                automationRecipeDao.observeAll()
            ) { active, logs, recipes ->
                Triple(active, logs, recipes)
            }.collect { (active, logs, recipes) ->
                _uiState.update {
                    it.copy(
                        activeTasks = active,
                        taskHistory = logs,
                        recipes = recipes
                    )
                }
            }
        }
    }

    fun runRecipe(recipe: AutomationRecipeEntity) {
        if (_uiState.value.runningRecipeId != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(runningRecipeId = recipe.id) }
            val msg = pipelineRunner.runRecipe(recipe)
            _uiState.update { it.copy(runningRecipeId = null, statusMessage = msg) }
        }
    }

    fun toggleRecipeEnabled(recipe: AutomationRecipeEntity) {
        viewModelScope.launch {
            automationRecipeDao.setEnabled(recipe.id, !recipe.isEnabled)
        }
    }

    fun deleteRecipe(id: Long) {
        viewModelScope.launch {
            automationRecipeDao.deleteById(id)
            _uiState.update { it.copy(statusMessage = "تم حذف الوصفة") }
        }
    }

    fun createRecipe(name: String, steps: List<PipelineStepAction>) {
        if (name.isBlank() || steps.isEmpty()) return
        viewModelScope.launch {
            automationRecipeDao.insert(
                AutomationRecipeEntity(
                    name = name.trim(),
                    triggerType = "MANUAL",
                    actionChainJson = AutomationPipelineRunner.encodeSteps(steps),
                    isEnabled = true
                )
            )
            _uiState.update { it.copy(statusMessage = "تم حفظ الوصفة الجديدة (${steps.size} خطوات)") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            studioRepository.clearTaskLogs()
            _uiState.update { it.copy(statusMessage = "تم تنظيف سجل المهام") }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    class Factory(
        private val taskCenterManager: TaskCenterManager,
        private val studioRepository: StudioRepository,
        private val automationRecipeDao: AutomationRecipeDao,
        private val pipelineRunner: AutomationPipelineRunner
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TaskCenterViewModel(
                taskCenterManager = taskCenterManager,
                studioRepository = studioRepository,
                automationRecipeDao = automationRecipeDao,
                pipelineRunner = pipelineRunner
            ) as T
        }
    }
}
