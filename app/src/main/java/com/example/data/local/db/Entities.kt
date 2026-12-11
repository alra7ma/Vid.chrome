package com.example.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "project_drafts")
data class ProjectDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceUri: String,
    val aspectRatio: String = "9:16",
    val durationMs: Long = 0L,
    val timelineJson: String = "[]",
    val status: String = "DRAFT", // DRAFT, RENDERING, COMPLETED
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "personal_templates")
data class PersonalTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String,
    val targetCodec: String = "HEVC",
    val targetResolution: String = "1080p",
    val targetFps: Int = 60,
    val configJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "automation_recipes")
data class AutomationRecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val triggerType: String, // FOLDER_WATCH, ON_IMPORT, MANUAL
    val actionChainJson: String = "[]",
    val isEnabled: Boolean = true,
    val runCount: Int = 0,
    val lastRunAt: Long? = null
)

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceUrl: String,
    val resolvedUrl: String = "",
    val localUri: String = "",
    val formatLabel: String = "MP4 1080p",
    val mode: String = "VIDEO", // VIDEO, EDITOR_READY, AUDIO_ONLY, LIVE_RECORD, SUBTITLES
    val platform: String = "",
    val thumbnailUrl: String = "",
    val durationMs: Long = 0L,
    val downloadedBytes: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val progressPercent: Int = 0,
    val speedLabel: String = "",
    val etaLabel: String = "",
    val errorMessage: String = "",
    val workerId: String = "",
    val status: String = "COMPLETED", // QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlist_watches")
data class PlaylistWatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val playlistUrl: String,
    val itemCount: Int = 0,
    val autoDownloadNew: Boolean = true,
    val wifiOnly: Boolean = true,
    val knownEntryIdsJson: String = "[]",
    val lastStatus: String = "بانتظار الفحص",
    val lastCheckedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "clipboard_links",
    indices = [Index(value = ["url"], unique = true)]
)
data class ClipboardLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val titleHint: String = "",
    val sourceType: String = "CLIPBOARD", // CLIPBOARD, SHARE_SHEET, SNIFFER, BATCH_TXT, DESCRIPTION
    val savedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "prompter_scripts")
data class PrompterScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val scrollSpeedWpm: Int = 120,
    val fontSizeSp: Int = 28,
    val mirrorMode: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "prompter_scenes",
    foreignKeys = [
        ForeignKey(
            entity = PrompterScriptEntity::class,
            parentColumns = ["id"],
            childColumns = ["scriptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("scriptId")]
)
data class PrompterSceneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scriptId: Long,
    val orderIndex: Int,
    val heading: String,
    val bodyText: String,
    val estimatedSeconds: Int = 30
)

@Entity(
    tableName = "video_bookmarks",
    indices = [Index("videoUri")]
)
data class VideoBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoUri: String,
    val videoTitle: String,
    val positionMs: Long,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "video_tags",
    indices = [Index(value = ["videoUri", "tagName"], unique = true)]
)
data class VideoTagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoUri: String,
    val tagName: String, // e.g. "__FAVORITE__" or user-defined tag
    val isFavorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val encryptedFileName: String,
    val originalMimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_logs")
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskType: String, // DUPLICATE_SCAN, STORAGE_AUDIT, CODEC_CHECK, SAF_EXPORT
    val title: String,
    val detail: String,
    val status: String = "SUCCESS", // RUNNING, SUCCESS, WARNING, ERROR
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "video_hash_cache",
    indices = [Index(value = ["videoUri"], unique = true)]
)
data class VideoHashCacheEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoUri: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val sha256: String,
    val dHashSamplesCsv: String, // 4 comma-separated 64-bit hex dHashes
    val computedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playback_progress",
    indices = [Index(value = ["videoUri"], unique = true)]
)
data class PlaybackProgressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoUri: String,
    val videoTitle: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val nightDialogueBoost: Boolean = false,
    val primarySubtitleUri: String = "",
    val secondarySubtitleUri: String = "",
    val subtitleOffsetMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ab_loop_bookmarks",
    indices = [Index("videoUri")]
)
data class AbLoopBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoUri: String,
    val videoTitle: String,
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

