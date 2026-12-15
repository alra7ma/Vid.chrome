package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.util.MediaEdgeCaseGuards
import com.example.data.remote.downloader.NetworkClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DownloaderGateway(private val context: Context) {
    private val appContext = context.applicationContext

    fun isNetworkAvailable(): Boolean = MediaEdgeCaseGuards.isNetworkAvailable(appContext)

    suspend fun extractLinksFromTextUri(uri: Uri): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val text = appContext.contentResolver
                .openInputStream(uri)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            NetworkClientProvider.extractLinksFromText(text)
        }.getOrDefault(emptyList())
    }
}
