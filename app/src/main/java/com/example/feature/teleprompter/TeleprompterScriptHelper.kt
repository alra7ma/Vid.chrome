package com.example.feature.teleprompter

import com.example.data.local.db.PrompterSceneEntity
import com.example.data.local.db.PrompterScriptEntity
import com.example.data.local.stage10.ReactionAndMultiTakeEngine
import com.example.data.repository.StudioRepository
import kotlinx.coroutines.flow.first

class TeleprompterScriptHelper(
    private val studioRepository: StudioRepository,
    private val reactionMultiTakeEngine: ReactionAndMultiTakeEngine
) {
    suspend fun ensureDefaultScriptIfEmpty() {
        val sid = studioRepository.savePrompterScript(
            PrompterScriptEntity(
                title = "سكريبت الحلقة الأولى",
                scrollSpeedWpm = 125,
                fontSizeSp = 28,
                mirrorMode = false
            )
        )
        studioRepository.savePrompterScene(
            PrompterSceneEntity(
                scriptId = sid,
                orderIndex = 0,
                heading = "المقدمة الترحيبية",
                bodyText = "أهلاً بكم في فيديوهاتك! في هذا المقطع السريع سنتعلم كيف نصنع محتوى احترافياً باستخدام المُلَقّن الذكي والتحكم الكامل بالكاميرا.",
                estimatedSeconds = 20
            )
        )
        studioRepository.savePrompterScene(
            PrompterSceneEntity(
                scriptId = sid,
                orderIndex = 1,
                heading = "النقطة الرئيسية",
                bodyText = "تأكد من إبقاء عينيك بمحاذاة خط النظر أعلى الشاشة، واضغط زر التمويه أو التجميد للإضاءة لتبدو الصورة سينمائية.",
                estimatedSeconds = 25
            )
        )
    }

    suspend fun createScript(
        title: String,
        initialBody: String,
        wpm: Int,
        fontSizeSp: Int,
        mirrorMode: Boolean
    ): PrompterScriptEntity? {
        val sid = studioRepository.savePrompterScript(
            PrompterScriptEntity(
                title = title.trim(),
                scrollSpeedWpm = wpm,
                fontSizeSp = fontSizeSp,
                mirrorMode = mirrorMode
            )
        )
        studioRepository.savePrompterScene(
            PrompterSceneEntity(
                scriptId = sid,
                orderIndex = 0,
                heading = "المشهد 1",
                bodyText = initialBody.ifBlank { "اكتب نص المشهد الأول هنا أو استخدم الإملاء الصوتي بالعربية..." },
                estimatedSeconds = 30
            )
        )
        return studioRepository.scripts.first().firstOrNull { it.id == sid }
    }

    suspend fun deleteScript(scriptId: Long) {
        reactionMultiTakeEngine.clearTakesForScript(scriptId)
        studioRepository.deletePrompterScript(scriptId)
    }

    suspend fun saveScene(
        scriptId: Long,
        existingScenes: List<PrompterSceneEntity>,
        sceneId: Long,
        heading: String,
        bodyText: String,
        estimatedSeconds: Int
    ): Long {
        val existing = existingScenes.firstOrNull { it.id == sceneId }
        val entity = if (existing != null) {
            existing.copy(
                heading = heading.trim().ifBlank { existing.heading },
                bodyText = bodyText.trim(),
                estimatedSeconds = estimatedSeconds.coerceIn(5, 600)
            )
        } else {
            PrompterSceneEntity(
                scriptId = scriptId,
                orderIndex = existingScenes.size,
                heading = heading.trim().ifBlank { "المشهد ${existingScenes.size + 1}" },
                bodyText = bodyText.trim(),
                estimatedSeconds = estimatedSeconds.coerceIn(5, 600)
            )
        }
        return studioRepository.savePrompterScene(entity)
    }
}
