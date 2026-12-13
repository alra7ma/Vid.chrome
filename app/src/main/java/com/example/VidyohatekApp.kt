package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import com.example.core.util.ThumbnailBitmapPoolAndCache
import com.example.di.AppContainer

class VidyohatekApp : Application(), ComponentCallbacks2 {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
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
