package com.example.data.tasks

import com.example.data.local.db.TaskLogDao
import com.example.data.local.db.TaskLogEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class TaskCategory(val labelAr: String) {
    CLIP_EXPORT("قص وتصدير"),
    GIF_CAPTURE("التقاط GIF"),
    WIFI_TRANSFER("نقل لاسلكي"),
    REMOTE_DOWNLOAD("تنزيل عن بُعد"),
    DLNA_CAST("بث التلفاز"),
    AUTOMATION_PIPELINE("وصفة أتمتة"),
    MEDIA_SCAN("فحص الوسائط"),
    AUDIO_STUDIO("استوديو الصوت"),
    AUTO_CREATION("صناعة تلقائية"),
    BATCH_COMPRESS("ضغط وتغليف"),
    VIDEO_DOCTOR("طبيب الفيديو والمنصات"),
    THUMBNAIL_OCR("المصغرات والـ OCR"),
    CAPTURE_STUDIO("التصوير والتسجيل والملقن"),
    SECURITY_VAULT("الخزنة والأمان")
}

data class ActiveTaskState(
    val id: String,
    val title: String,
    val detail: String,
    val category: TaskCategory,
    val progress: Float = 0f,
    val isIndeterminate: Boolean = true,
    val startedAt: Long = System.currentTimeMillis()
)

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
