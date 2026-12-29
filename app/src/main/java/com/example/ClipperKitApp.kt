package com.example

import android.app.Application
import com.example.data.guard.QuotaGuard
import com.example.data.guard.RateLimiter
import com.example.data.local.CacheRepository
import com.example.data.local.HistoryDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.LimitEventRepository
import com.example.data.media.VideoClipExporter
import com.example.data.network.AiGatewayRepository
import com.example.data.network.GeminiRestClient
import com.example.data.network.OpenAiCompatibleClient
import com.example.data.preferences.AppPreferences
import com.example.data.security.ApiKeyVault

class AppContainer(application: Application) {
    private val database: HistoryDatabase by lazy { HistoryDatabase.getInstance(application) }

    val apiKeyVault: ApiKeyVault by lazy { ApiKeyVault.create(application) }
    val appPreferences: AppPreferences by lazy { AppPreferences(application) }
    val geminiClient: GeminiRestClient by lazy { GeminiRestClient() }
    val openAiClient: OpenAiCompatibleClient by lazy { OpenAiCompatibleClient() }
    val rateLimiter: RateLimiter by lazy { RateLimiter() }
    val quotaGuard: QuotaGuard by lazy { QuotaGuard(appPreferences) }
    val historyRepository: HistoryRepository by lazy { HistoryRepository(database.historyDao()) }
    val cacheRepository: CacheRepository by lazy { CacheRepository(database.responseCacheDao()) }
    val limitEventRepository: LimitEventRepository by lazy { LimitEventRepository(database.limitEventDao()) }
    val aiGateway: AiGatewayRepository by lazy {
        AiGatewayRepository(
            geminiClient = geminiClient,
            openAiClient = openAiClient,
            rateLimiter = rateLimiter,
            quotaGuard = quotaGuard,
            cacheRepository = cacheRepository,
            limitEventRepository = limitEventRepository,
        )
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
