package com.example.data.network

import com.example.data.guard.PromptOptimizer
import com.example.data.guard.QuotaGuard
import com.example.data.guard.RateLimiter
import com.example.data.local.CacheRepository
import com.example.data.local.LimitEventRepository
import com.example.data.model.AiAnalysisOutcome
import com.example.data.model.AiProvider
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.model.ClipperError
import com.example.data.model.GeminiModelInfo
import com.example.data.model.LimitEventType
import com.example.data.model.ProviderConfig
import com.example.data.util.YouTubeUrlParser
import kotlinx.coroutines.delay
import org.json.JSONArray

class AiGatewayRepository(
    private val geminiClient: GeminiRestClient,
    private val openAiClient: OpenAiCompatibleClient,
    private val rateLimiter: RateLimiter,
    private val quotaGuard: QuotaGuard,
    private val cacheRepository: CacheRepository,
    private val limitEventRepository: LimitEventRepository,
    private val retryDelayFn: suspend (Long) -> Unit = { delay(it) },
) {

    suspend fun fetchModels(
        provider: AiProvider,
        apiKey: String,
        baseUrl: String,
    ): Result<List<GeminiModelInfo>> = when (provider) {
        AiProvider.GEMINI -> geminiClient.fetchAvailableModels(apiKey, overrideBaseUrl = baseUrl)
        AiProvider.OPENROUTER, AiProvider.GROQ ->
            openAiClient.fetchAvailableModels(provider, apiKey, baseUrl)
    }

    suspend fun testConnectionLight(
        config: ProviderConfig,
        apiKey: String,
    ): Result<Int> {
        val result = fetchModels(config.provider, apiKey, config.baseUrl)
        return result.map { it.size }
    }

    suspend fun analyzeVideoMoments(
        config: ProviderConfig,
        apiKey: String,
        youtubeUrl: String,
        style: ClipStyle,
        durationSeconds: Int,
        bypassCache: Boolean = false,
        onRetryStatus: (String) -> Unit = {},
    ): Result<AiAnalysisOutcome> {
        val canonicalUrl = YouTubeUrlParser.normalizeToWatchUrl(youtubeUrl)
            ?: return Result.failure(ClipperError.InvalidYoutubeUrl())

        val modelId = config.effectiveModelId
            ?: return Result.failure(ClipperError.ModelUnavailable("Pilih atau isi Model ID terlebih dahulu."))

        if (!HttpErrorClassifier.isSafeModelId(modelId)) {
            return Result.failure(ClipperError.ModelUnavailable("Format Model ID tidak valid."))
        }

        val rawPrompt = GeminiRestClient.buildClipPrompt(
            style = style,
            durationSeconds = durationSeconds.coerceIn(15, 60),
            isNativeVideo = config.provider.supportsNativeVideoUrl,
            youtubeUrl = canonicalUrl,
        )
        val optimizedPrompt = PromptOptimizer.normalizeAndTrim(rawPrompt)
        val cacheKey = PromptOptimizer.buildCacheHash(
            providerId = config.provider.id,
            modelId = modelId,
            normalizedPrompt = "$canonicalUrl|$optimizedPrompt",
        )

        // 1. Check local cache first (0 quota, 0 API call, 0 cooldown)
        if (!bypassCache) {
            val cached = cacheRepository.get(cacheKey)
            if (cached != null) {
                val parsed = runCatching {
                    parseCachedMoments(cached.responseJson)
                }.getOrNull()
                if (!parsed.isNullOrEmpty()) {
                    return Result.success(
                        AiAnalysisOutcome(
                            moments = parsed,
                            fromCache = true,
                            retryCount = 0,
                            provider = config.provider,
                            modelId = modelId,
                            keySlot = config.activeKeySlot,
                            optimizedPromptChars = optimizedPrompt.length,
                        )
                    )
                }
            }
        }

        // 2. Daily Quota Guard (100% locked)
        val quota = quotaGuard.getStatus(config.provider, config.dailyLimit)
        if (quota.isLocked) {
            val err = ClipperError.DailyGuardLocked(
                "Kuota harian ${config.provider.shortName} mencapai ${quota.usedToday}/${quota.safeLimit} (100%). Reset counter atau gunakan provider gratis lain."
            )
            limitEventRepository.record(
                provider = config.provider,
                modelId = modelId,
                keySlot = config.activeKeySlot,
                type = LimitEventType.DAILY_GUARD_100,
                detail = err.userMessage,
            )
            return Result.failure(err)
        }

        // 3. Mutex Rate Limiter (default 12s minimum gap)
        val waitSec = rateLimiter.tryAcquireOrRemaining(config.cooldownSeconds)
        if (waitSec > 0) {
            val err = ClipperError.CooldownActive(waitSec)
            limitEventRepository.record(
                provider = config.provider,
                modelId = modelId,
                keySlot = config.activeKeySlot,
                type = LimitEventType.COOLDOWN_ACTIVE,
                detail = "Masih jeda ${waitSec}d sebelum request berikutnya.",
            )
            return Result.failure(err)
        }

        // 4. Execute request with smart 429 RPM retry (max 2x: 5s then 15s) vs RPD stop
        var attempt = 0
        val backoffsSec = RPM_RETRY_BACKOFFS_SECONDS

        while (true) {
            val response = when (config.provider) {
                AiProvider.GEMINI -> geminiClient.analyzeYouTubeVideo(
                    apiKey = apiKey,
                    modelId = modelId,
                    youtubeUrl = canonicalUrl,
                    style = style,
                    durationSeconds = durationSeconds,
                    overrideBaseUrl = config.baseUrl,
                    preOptimizedPrompt = optimizedPrompt,
                )

                AiProvider.OPENROUTER, AiProvider.GROQ -> openAiClient.generateMoments(
                    provider = config.provider,
                    apiKey = apiKey,
                    baseUrl = config.baseUrl,
                    modelId = modelId,
                    optimizedPrompt = optimizedPrompt,
                )
            }

            if (response.isSuccess) {
                val moments = response.getOrThrow().sortedWith(
                    compareByDescending<ClipMoment> { it.skor }.thenBy { it.startSeconds }
                )
                cacheRepository.put(
                    cacheKey = cacheKey,
                    providerId = config.provider.id,
                    modelId = modelId,
                    responseJson = serializeMoments(moments),
                )
                quotaGuard.recordUsage(config.provider, config.dailyLimit)
                return Result.success(
                    AiAnalysisOutcome(
                        moments = moments,
                        fromCache = false,
                        retryCount = attempt,
                        provider = config.provider,
                        modelId = modelId,
                        keySlot = config.activeKeySlot,
                        optimizedPromptChars = optimizedPrompt.length,
                    )
                )
            }

            val err = response.exceptionOrNull()
            when (err) {
                is ClipperError.RateLimitRpd -> {
                    limitEventRepository.record(
                        provider = config.provider,
                        modelId = modelId,
                        keySlot = config.activeKeySlot,
                        type = LimitEventType.RPD_429,
                        detail = err.userMessage,
                    )
                    quotaGuard.recordUsage(config.provider, config.dailyLimit)
                    return Result.failure(err)
                }

                is ClipperError.RateLimitRpm -> {
                    limitEventRepository.record(
                        provider = config.provider,
                        modelId = modelId,
                        keySlot = config.activeKeySlot,
                        type = LimitEventType.RPM_429,
                        detail = "Percobaan ${attempt + 1}: ${err.userMessage}",
                    )
                    if (attempt < backoffsSec.size) {
                        val backoff = backoffsSec[attempt]
                        attempt++
                        rateLimiter.applyPenaltyCooldown(backoff)
                        onRetryStatus("Terkena 429 RPM, retry otomatis ($attempt/${backoffsSec.size}) dalam ${backoff}d…")
                        retryDelayFn(backoff * 1000L)
                        continue
                    }
                    rateLimiter.applyPenaltyCooldown(backoffsSec.last())
                    return Result.failure(
                        ClipperError.RateLimitRpm(
                            retryAfterSeconds = backoffsSec.last(),
                            detail = "429 RPM tetap terjadi setelah ${backoffsSec.size}x retry (5d & 15d). Tunggu jeda atau gunakan Key Cadangan."
                        )
                    )
                }

                else -> {
                    return Result.failure(err ?: ClipperError.InvalidResponse())
                }
            }
        }
    }

    private fun serializeMoments(moments: List<ClipMoment>): String {
        val arr = JSONArray()
        moments.forEach { arr.put(it.toJsonObject()) }
        return arr.toString()
    }

    private fun parseCachedMoments(json: String): List<ClipMoment> {
        val arr = JSONArray(json)
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(ClipMoment.fromJsonObject(it)) }
            }
        }.sortedWith(compareByDescending<ClipMoment> { it.skor }.thenBy { it.startSeconds })
    }

    companion object {
        val RPM_RETRY_BACKOFFS_SECONDS = listOf(5, 15)
    }
}
