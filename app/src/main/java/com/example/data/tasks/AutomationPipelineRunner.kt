package com.example.data.tasks

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.local.db.AutomationRecipeDao
import com.example.data.local.db.AutomationRecipeEntity
import com.example.data.local.db.ProjectDraftDao
import com.example.data.local.db.ProjectDraftEntity
import com.example.data.local.db.VideoHashCacheDao
import com.example.data.network.DlnaMediaCaster
import com.example.data.network.LocalWifiHttpServer
import com.example.data.repository.MediaRepository
import com.example.service.WifiShareService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray

enum class PipelineStepAction(val titleAr: String, val subtitleAr: String) {
    REFRESH_LIBRARY("تحديث فهرسة المكتبة", "إعادة مسح ملفات الفيديو من الجهاز"),
    SCAN_DUPLICATES("كشف المقاطع المكررة", "تحليل بصمة SHA-256 و dHash"),
    AUDIT_STORAGE("تدقيق المساحة والتخزين", "حساب أحجام المجلدات والملفات الضخمة"),
    INSPECT_CODECS("فحص وحدات الترميز", "استعلام H.264 / HEVC / AV1 من العتاد"),
    START_WIFI_PORTAL("تشغيل بوابة Wi-Fi", "بدء خادم النقل المحلي ورمز QR"),
    DISCOVER_DLNA("استكشاف شاشات DLNA", "البحث عن التلفاز عبر SSDP"),
    CLEAR_HASH_CACHE("تنظيف ذاكرة البصمات", "مسح كاش البصمات لإعادة الفحص من الصفر"),
    CREATE_REVIEW_DRAFT("إنشاء مسودة مراجعة", "حفظ مسودة مشروع للمراجعة السريعة")
}

class AutomationPipelineRunner(
    private val context: Context,
    private val recipeDao: AutomationRecipeDao,
    private val mediaRepository: MediaRepository,
    private val localWifiServer: LocalWifiHttpServer,
    private val dlnaMediaCaster: DlnaMediaCaster,
    private val videoHashCacheDao: VideoHashCacheDao,
    private val projectDraftDao: ProjectDraftDao,
    private val taskCenterManager: TaskCenterManager
) {
    suspend fun ensureDefaultRecipesSeeded() = withContext(Dispatchers.IO) {
        val current = recipeDao.observeAll().first()
        if (current.isNotEmpty()) return@withContext

        val defaults = listOf(
            AutomationRecipeEntity(
                name = "حزمة الصيانة الشاملة",
                triggerType = "MANUAL",
                actionChainJson = encodeSteps(
                    listOf(
                        PipelineStepAction.REFRESH_LIBRARY,
                        PipelineStepAction.SCAN_DUPLICATES,
                        PipelineStepAction.AUDIT_STORAGE
                    )
                ),
                isEnabled = true
            ),
            AutomationRecipeEntity(
                name = "تجهيز البث والنقل اللاسلكي",
                triggerType = "MANUAL",
                actionChainJson = encodeSteps(
                    listOf(
                        PipelineStepAction.REFRESH_LIBRARY,
                        PipelineStepAction.START_WIFI_PORTAL,
                        PipelineStepAction.DISCOVER_DLNA
                    )
                ),
                isEnabled = true
            ),
            AutomationRecipeEntity(
                name = "فحص قدرات العتاد وتجهيز مسودة",
                triggerType = "MANUAL",
                actionChainJson = encodeSteps(
                    listOf(
                        PipelineStepAction.INSPECT_CODECS,
                        PipelineStepAction.CREATE_REVIEW_DRAFT
                    )
                ),
                isEnabled = true
            )
        )
        defaults.forEach { recipeDao.insert(it) }
    }

    suspend fun runRecipe(recipe: AutomationRecipeEntity): String = withContext(Dispatchers.IO) {
        val steps = decodeSteps(recipe.actionChainJson)
        if (steps.isEmpty()) return@withContext "الوصفة لا تحتوي على خطوات صالحة"

        val taskId = "recipe_${recipe.id}_${System.currentTimeMillis()}"
        taskCenterManager.startTask(
            id = taskId,
            title = "تشغيل وصفة: ${recipe.name}",
            detail = "بدء تنفيذ ${steps.size} خطوات متتالية...",
            category = TaskCategory.AUTOMATION_PIPELINE,
            indeterminate = false
        )

        val summaryParts = mutableListOf<String>()
        var allOk = true

        steps.forEachIndexed { idx, step ->
            taskCenterManager.updateTask(
                id = taskId,
                progress = idx.toFloat() / steps.size.toFloat(),
                detail = "الخطوة ${idx + 1}/${steps.size}: ${step.titleAr}"
            )
            val resultText = runCatching { executeStep(step) }.getOrElse { err ->
                allOk = false
                "خطأ: ${err.localizedMessage ?: "تعذر التنفيذ"}"
            }
            summaryParts += "• ${step.titleAr}: $resultText"
            taskCenterManager.updateTask(
                id = taskId,
                progress = (idx + 1).toFloat() / steps.size.toFloat(),
                detail = "اكتملت: ${step.titleAr}"
            )
        }

        recipeDao.recordExecution(recipe.id)
        val finalSummary = summaryParts.joinToString("\n")
        taskCenterManager.finishTask(
            id = taskId,
            taskType = "AUTOMATION_PIPELINE",
            title = "وصفة: ${recipe.name}",
            detail = finalSummary,
            success = allOk
        )
        "تم تنفيذ وصفة (${recipe.name}) — ${steps.size} خطوات"
    }

    private suspend fun executeStep(step: PipelineStepAction): String {
        return when (step) {
            PipelineStepAction.REFRESH_LIBRARY -> {
                mediaRepository.refreshVideos()
                val count = mediaRepository.indexedVideos.first().size
                "تم فهرسة $count فيديو"
            }
            PipelineStepAction.SCAN_DUPLICATES -> {
                val videos = mediaRepository.indexedVideos.first().ifEmpty {
                    mediaRepository.refreshVideos()
                }
                val groups = mediaRepository.scanDuplicates(videos, maxHamming = 8) {}
                "رُصدت ${groups.size} مجموعات مكررة"
            }
            PipelineStepAction.AUDIT_STORAGE -> {
                mediaRepository.refreshVideos()
                val totalVideos = mediaRepository.indexedVideos.first()
                val largeCount = totalVideos.count { it.sizeBytes >= 100L * 1024L * 1024L }
                "فيديوهات ضخمة (>100MB): $largeCount"
            }
            PipelineStepAction.INSPECT_CODECS -> {
                val codecs = mediaRepository.inspectCodecs()
                "توفر ${codecs.size} وحدة ترميز"
            }
            PipelineStepAction.START_WIFI_PORTAL -> {
                val info = localWifiServer.start()
                withContext(Dispatchers.Main) {
                    val intent = Intent(context, WifiShareService::class.java).apply {
                        action = WifiShareService.ACTION_START
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                }
                "البوابة نشطة على ${info.serverUrl}"
            }
            PipelineStepAction.DISCOVER_DLNA -> {
                val devices = dlnaMediaCaster.discoverDevices(timeoutMs = 2200)
                "تم اكتشاف ${devices.size} شاشة"
            }
            PipelineStepAction.CLEAR_HASH_CACHE -> {
                videoHashCacheDao.clearAll()
                "تم تصفير ذاكرة البصمات"
            }
            PipelineStepAction.CREATE_REVIEW_DRAFT -> {
                projectDraftDao.insert(
                    ProjectDraftEntity(
                        title = "مسودة أتمتة سريعة",
                        sourceUri = "",
                        aspectRatio = "9:16"
                    )
                )
                "تمت إضافة مسودة جديدة"
            }
        }
    }

    companion object {
        fun encodeSteps(steps: List<PipelineStepAction>): String {
            val arr = JSONArray()
            steps.forEach { arr.put(it.name) }
            return arr.toString()
        }

        fun decodeSteps(json: String): List<PipelineStepAction> {
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val name = arr.optString(i)
                    PipelineStepAction.entries.firstOrNull { it.name == name }
                }
            }.getOrDefault(emptyList())
        }
    }
}
