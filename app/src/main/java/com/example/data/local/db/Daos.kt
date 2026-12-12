package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDraftDao {
    @Query("SELECT * FROM project_drafts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectDraftEntity>>

    @Query("SELECT * FROM project_drafts ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<ProjectDraftEntity>

    @Query("SELECT * FROM project_drafts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ProjectDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ProjectDraftEntity): Long

    @Update
    suspend fun update(item: ProjectDraftEntity)

    @Query("DELETE FROM project_drafts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PersonalTemplateDao {
    @Query("SELECT * FROM personal_templates ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PersonalTemplateEntity>>

    @Query("SELECT * FROM personal_templates ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<PersonalTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PersonalTemplateEntity): Long

    @Query("DELETE FROM personal_templates WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AutomationRecipeDao {
    @Query("SELECT * FROM automation_recipes ORDER BY id DESC")
    fun observeAll(): Flow<List<AutomationRecipeEntity>>

    @Query("SELECT * FROM automation_recipes ORDER BY id DESC")
    suspend fun getAllOnce(): List<AutomationRecipeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: AutomationRecipeEntity): Long

    @Query("UPDATE automation_recipes SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE automation_recipes SET runCount = runCount + 1, lastRunAt = :timestamp WHERE id = :id")
    suspend fun recordExecution(id: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM automation_recipes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadHistoryEntity?

    @Query("SELECT * FROM download_history WHERE (sourceUrl = :url OR resolvedUrl = :url) AND mode = :mode AND status IN ('COMPLETED', 'DOWNLOADING', 'QUEUED') LIMIT 1")
    suspend fun findExistingByUrlAndMode(url: String, mode: String): DownloadHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: DownloadHistoryEntity): Long

    @Update
    suspend fun update(item: DownloadHistoryEntity)

    @Query("UPDATE download_history SET status = :status, localUri = :localUri, fileSizeBytes = :sizeBytes, progressPercent = 100 WHERE id = :id")
    suspend fun updateDownloadResult(id: Long, status: String, localUri: String, sizeBytes: Long)

    @Query("UPDATE download_history SET status = :status, progressPercent = :percent, downloadedBytes = :downloadedBytes, fileSizeBytes = :totalBytes, speedLabel = :speed, etaLabel = :eta WHERE id = :id")
    suspend fun updateProgress(
        id: Long,
        status: String,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speed: String,
        eta: String
    )

    @Query("UPDATE download_history SET status = :status, errorMessage = :error WHERE id = :id")
    suspend fun updateFailure(id: Long, status: String, error: String)

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PlaylistWatchDao {
    @Query("SELECT * FROM playlist_watches ORDER BY lastCheckedAt DESC")
    fun observeAll(): Flow<List<PlaylistWatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PlaylistWatchEntity): Long

    @Query("UPDATE playlist_watches SET itemCount = :count, knownEntryIdsJson = :knownIdsJson, lastStatus = :status, lastCheckedAt = :checkedAt WHERE id = :id")
    suspend fun updateWatchState(id: Long, count: Int, knownIdsJson: String, status: String, checkedAt: Long)

    @Query("UPDATE playlist_watches SET autoDownloadNew = :autoDownload WHERE id = :id")
    suspend fun setAutoDownload(id: Long, autoDownload: Boolean)

    @Query("DELETE FROM playlist_watches WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ClipboardLinkDao {
    @Query("SELECT * FROM clipboard_links ORDER BY savedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<ClipboardLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ClipboardLinkEntity): Long

    @Query("DELETE FROM clipboard_links WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM clipboard_links")
    suspend fun clearAll()
}

@Dao
interface PrompterDao {
    @Query("SELECT * FROM prompter_scripts ORDER BY updatedAt DESC")
    fun observeScripts(): Flow<List<PrompterScriptEntity>>

    @Query("SELECT * FROM prompter_scripts ORDER BY updatedAt DESC")
    suspend fun getScriptsOnce(): List<PrompterScriptEntity>

    @Query("SELECT * FROM prompter_scripts WHERE id = :id LIMIT 1")
    suspend fun getScriptById(id: Long): PrompterScriptEntity?

    @Query("SELECT * FROM prompter_scenes WHERE scriptId = :scriptId ORDER BY orderIndex ASC")
    fun observeScenes(scriptId: Long): Flow<List<PrompterSceneEntity>>

    @Query("SELECT * FROM prompter_scenes WHERE scriptId = :scriptId ORDER BY orderIndex ASC")
    suspend fun getScenesOnce(scriptId: Long): List<PrompterSceneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScript(script: PrompterScriptEntity): Long

    @androidx.room.Update
    suspend fun updateScript(script: PrompterScriptEntity)

    @Query("DELETE FROM prompter_scripts WHERE id = :id")
    suspend fun deleteScriptById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScene(scene: PrompterSceneEntity): Long

    @androidx.room.Update
    suspend fun updateScene(scene: PrompterSceneEntity)

    @Query("DELETE FROM prompter_scenes WHERE id = :id")
    suspend fun deleteSceneById(id: Long)
}

@Dao
interface VideoBookmarkDao {
    @Query("SELECT * FROM video_bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<VideoBookmarkEntity>>

    @Query("SELECT * FROM video_bookmarks WHERE videoUri = :uri ORDER BY positionMs ASC")
    fun observeForVideo(uri: String): Flow<List<VideoBookmarkEntity>>

    @Query("SELECT * FROM video_bookmarks ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<VideoBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: VideoBookmarkEntity): Long

    @Query("DELETE FROM video_bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface VideoTagDao {
    @Query("SELECT * FROM video_tags ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<VideoTagEntity>>

    @Query("SELECT * FROM video_tags WHERE videoUri = :uri")
    fun observeForVideo(uri: String): Flow<List<VideoTagEntity>>

    @Query("SELECT * FROM video_tags ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<VideoTagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tag: VideoTagEntity): Long

    @Query("DELETE FROM video_tags WHERE videoUri = :uri AND tagName = :tagName")
    suspend fun deleteTag(uri: String, tagName: String)

    @Query("SELECT EXISTS(SELECT 1 FROM video_tags WHERE videoUri = :uri AND isFavorite = 1)")
    suspend fun isFavorite(uri: String): Boolean
}

@Dao
interface VaultItemDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<VaultItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VaultItemEntity): Long

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TaskLogDao {
    @Query("SELECT * FROM task_logs ORDER BY createdAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<TaskLogEntity>>

    @Query("SELECT * FROM task_logs ORDER BY createdAt DESC LIMIT 100")
    suspend fun getRecentOnce(): List<TaskLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: TaskLogEntity): Long

    @Query("DELETE FROM task_logs")
    suspend fun clearAll()
}

@Dao
interface VideoHashCacheDao {
    @Query("SELECT * FROM video_hash_cache WHERE videoUri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): VideoHashCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VideoHashCacheEntity)

    @Query("DELETE FROM video_hash_cache")
    suspend fun clearAll()
}

@Dao
interface PlaybackProgressDao {
    @Query("SELECT * FROM playback_progress WHERE videoUri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): PlaybackProgressEntity?

    @Query("SELECT * FROM playback_progress ORDER BY updatedAt DESC LIMIT 20")
    fun observeRecent(): Flow<List<PlaybackProgressEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PlaybackProgressEntity)
}

@Dao
interface AbLoopBookmarkDao {
    @Query("SELECT * FROM ab_loop_bookmarks WHERE videoUri = :uri ORDER BY startMs ASC")
    fun observeForVideo(uri: String): Flow<List<AbLoopBookmarkEntity>>

    @Query("SELECT * FROM ab_loop_bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AbLoopBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: AbLoopBookmarkEntity): Long

    @Query("DELETE FROM ab_loop_bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

