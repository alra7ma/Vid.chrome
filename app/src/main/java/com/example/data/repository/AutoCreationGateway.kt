package com.example.data.repository

import android.content.Context
import java.io.File

class AutoCreationGateway(context: Context) {
    private val appContext = context.applicationContext

    fun createStopMotionCaptureFile(): File {
        val dir = File(appContext.cacheDir, "stopmotion_frames").apply { mkdirs() }
        return File(dir, "frame_${System.currentTimeMillis()}.jpg")
    }
}
