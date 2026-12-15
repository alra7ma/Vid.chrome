package com.example.data.local.tasks

import com.example.data.local.db.TaskLogDao
import com.example.data.local.db.TaskLogEntity
import com.example.data.model.ActiveTaskState
import com.example.data.model.TaskCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class TaskCenterManager(private val taskLogDao: TaskLogDao) {

    private val _activeTasks = MutableStateFlow<List<ActiveTaskState>>(emptyList())
    val activeTasks: StateFlow<List<ActiveTaskState>> = _activeTasks.asStateFlow()

    fun startTask(
        id: String,
        title: String,
        detail: String,
        category: TaskCategory,
        indeterminate: Boolean = true
    ) {
        _activeTasks.update { current ->
            current.filterNot { it.id == id } + ActiveTaskState(
                id = id,
                title = title,
                detail = detail,
                category = category,
                progress = 0f,
                isIndeterminate = indeterminate
            )
        }
    }

    fun updateTask(id: String, progress: Float, detail: String? = null) {
        _activeTasks.update { list ->
            list.map {
                if (it.id == id) {
                    it.copy(
                        progress = progress.coerceIn(0f, 1f),
                        isIndeterminate = false,
                        detail = detail ?: it.detail
                    )
                } else it
            }
        }
    }

    suspend fun finishTask(
        id: String,
        taskType: String,
        title: String,
        detail: String,
        success: Boolean
    ) {
        _activeTasks.update { list -> list.filterNot { it.id == id } }
        taskLogDao.insert(
            TaskLogEntity(
                taskType = taskType,
                title = title,
                detail = detail,
                status = if (success) "SUCCESS" else "ERROR"
            )
        )
    }
}
