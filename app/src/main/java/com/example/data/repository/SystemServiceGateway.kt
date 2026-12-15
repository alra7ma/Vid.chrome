package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.example.service.FloatingToolboxService

class SystemServiceGateway(private val context: Context) {
    private val appContext = context.applicationContext

    fun canDrawOverlays(): Boolean =
        runCatching { Settings.canDrawOverlays(appContext) }.getOrDefault(false)

    fun startFloatingToolbox() {
        FloatingToolboxService.start(appContext)
    }

    fun stopFloatingToolbox() {
        FloatingToolboxService.stop(appContext)
    }

    fun startWifiShareService() {
        val intent = Intent(appContext, com.example.service.WifiShareService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
    }

    fun stopWifiShareService() {
        appContext.stopService(Intent(appContext, com.example.service.WifiShareService::class.java))
    }

    fun buildTextShareIntent(
        streamUri: android.net.Uri,
        subject: String,
        mimeType: String = "text/plain"
    ): Intent {
        val filePath = streamUri.path
        val safeUri = if (streamUri.scheme.equals("file", ignoreCase = true) && !filePath.isNullOrBlank()) {
            androidx.core.content.FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                java.io.File(filePath)
            )
        } else {
            streamUri
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, safeUri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
