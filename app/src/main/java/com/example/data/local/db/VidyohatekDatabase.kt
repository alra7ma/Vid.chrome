package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectDraftEntity::class,
        PersonalTemplateEntity::class,
        AutomationRecipeEntity::class,
        DownloadHistoryEntity::class,
        PlaylistWatchEntity::class,
        PrompterScriptEntity::class,
        PrompterSceneEntity::class,
        VideoBookmarkEntity::class,
        VideoTagEntity::class,
        VaultItemEntity::class,
        TaskLogEntity::class,
        VideoHashCacheEntity::class,
        PlaybackProgressEntity::class,
        AbLoopBookmarkEntity::class,
        ClipboardLinkEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class VidyohatekDatabase : RoomDatabase() {
    abstract fun projectDraftDao(): ProjectDraftDao
    abstract fun personalTemplateDao(): PersonalTemplateDao
    abstract fun automationRecipeDao(): AutomationRecipeDao
    abstract fun downloadHistoryDao(): DownloadHistoryDao
    abstract fun playlistWatchDao(): PlaylistWatchDao
    abstract fun prompterDao(): PrompterDao
    abstract fun videoBookmarkDao(): VideoBookmarkDao
    abstract fun videoTagDao(): VideoTagDao
    abstract fun vaultItemDao(): VaultItemDao
    abstract fun taskLogDao(): TaskLogDao
    abstract fun videoHashCacheDao(): VideoHashCacheDao
    abstract fun playbackProgressDao(): PlaybackProgressDao
    abstract fun abLoopBookmarkDao(): AbLoopBookmarkDao
    abstract fun clipboardLinkDao(): ClipboardLinkDao

    companion object {
        @Volatile
        private var INSTANCE: VidyohatekDatabase? = null

        fun getInstance(context: Context): VidyohatekDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VidyohatekDatabase::class.java,
                    "vidyohatek_studio.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
