package com.example

import android.app.Application
import com.example.data.local.HistoryDatabase
import com.example.data.local.HistoryRepository
import com.example.data.media.VideoClipExporter
import com.example.data.network.GeminiRestClient
import com.example.data.preferences.AppPreferences
import com.example.data.security.ApiKeyVault

class AppContainer(application: Application) {
    val apiKeyVault: ApiKeyVault by lazy { ApiKeyVault.create(application) }
    val appPreferences: AppPreferences by lazy { AppPreferences(application) }
    val geminiClient: GeminiRestClient by lazy { GeminiRestClient() }
    val historyRepository: HistoryRepository by lazy {
        HistoryRepository(HistoryDatabase.getInstance(application).historyDao())
    }
    val videoClipExporter: VideoClipExporter by lazy { VideoClipExporter(application) }
}

class ClipperKitApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
