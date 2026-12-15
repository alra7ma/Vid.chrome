package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.core.util.ThumbnailBitmapPoolAndCache
import com.example.di.AppContainer
import java.io.File

class VidyohatekApp : Application(), ComponentCallbacks2 {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Wipe any leftover decrypted temporary vault files from unexpected process kills
        runCatching { File(cacheDir, "vault_playback").deleteRecursively() }
        container = AppContainer(this)
        registerDynamicAppShortcuts()
    }

    private fun registerDynamicAppShortcuts() {
        runCatching {
            val shortcuts = listOf(
                ShortcutInfoCompat.Builder(this, "shortcut_gallery")
                    .setShortLabel(getString(R.string.shortcut_gallery_short))
                    .setLongLabel(getString(R.string.shortcut_gallery_long))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_gallery))
                    .setIntent(
                        Intent(MainActivity.ACTION_SHORTCUT_GALLERY)
                            .setClassName(packageName, MainActivity::class.java.name)
                    )
                    .build(),
                ShortcutInfoCompat.Builder(this, "shortcut_duplicates")
                    .setShortLabel(getString(R.string.shortcut_duplicates_short))
                    .setLongLabel(getString(R.string.shortcut_duplicates_long))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_duplicates))
                    .setIntent(
                        Intent(MainActivity.ACTION_SHORTCUT_DUPLICATES)
                            .setClassName(packageName, MainActivity::class.java.name)
                    )
                    .build(),
                ShortcutInfoCompat.Builder(this, "shortcut_storage")
                    .setShortLabel(getString(R.string.shortcut_storage_short))
                    .setLongLabel(getString(R.string.shortcut_storage_long))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_storage))
                    .setIntent(
                        Intent(MainActivity.ACTION_SHORTCUT_STORAGE)
                            .setClassName(packageName, MainActivity::class.java.name)
                    )
                    .build(),
                ShortcutInfoCompat.Builder(this, "shortcut_codecs")
                    .setShortLabel(getString(R.string.shortcut_codecs_short))
                    .setLongLabel(getString(R.string.shortcut_codecs_long))
                    .setIcon(IconCompat.createWithResource(this, R.drawable.ic_shortcut_codecs))
                    .setIntent(
                        Intent(MainActivity.ACTION_SHORTCUT_CODECS)
                            .setClassName(packageName, MainActivity::class.java.name)
                    )
                    .build()
            )
            ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ThumbnailBitmapPoolAndCache.shared.trimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ThumbnailBitmapPoolAndCache.shared.clearAll()
    }
}
