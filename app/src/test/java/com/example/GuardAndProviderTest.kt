package com.example

import com.example.data.guard.DailyCounterStore
import com.example.data.guard.PromptOptimizer
import com.example.data.guard.QuotaGuard
import com.example.data.guard.RateLimiter
import com.example.data.model.AiProvider
import com.example.data.model.ClipperError
import com.example.data.model.LimitWarningLevel
import com.example.data.network.HttpErrorClassifier
import com.example.data.network.OpenAiCompatibleClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuardAndProviderTest {

    @Test
    fun `prompt optimizer collapses whitespace, trims length, and builds stable hash`() {
        val messy = "  Halo    dunia\t\t\n\n\n\nIni   contoh  prompt panjang   "
        val cleaned = PromptOptimizer.normalizeAndTrim(messy, maxChars = 200)
        assertEquals("Halo dunia\n\nIni contoh prompt panjang", cleaned)

        val capped = PromptOptimizer.normalizeAndTrim("a".repeat(500), maxChars = 50)
        assertEquals(50, capped.length)

        val h1 = PromptOptimizer.buildCacheHash("gemini", "model-a", cleaned)
        val h2 = PromptOptimizer.buildCacheHash("GEMINI", "MODEL-A", cleaned)
        val h3 = PromptOptimizer.buildCacheHash("groq", "model-a", cleaned)
        assertEquals(h1, h2)
        assertFalse(h1 == h3)
    }

    @Test
    fun `quota guard thresholds trigger 70 info, 90 hard confirmation, and 100 lock`() = runTest {
        val state = MutableStateFlow<Map<String, Int>>(emptyMap())
        val store = object : DailyCounterStore {
            override fun observeCount(provider: AiProvider, dateKey: String): Flow<Int> =
                state.map { it["${provider.id}_$dateKey"] ?: 0 }

            override suspend fun getCount(provider: AiProvider, dateKey: String): Int =
                state.value["${provider.id}_$dateKey"] ?: 0

            override suspend fun setCount(provider: AiProvider, dateKey: String, count: Int) {
                state.value = state.value + ("${provider.id}_$dateKey" to count)
            }
        }

        val guard = QuotaGuard(store) { "2026-12-29" }

        store.setCount(AiProvider.GEMINI, "2026-12-29", 69)
        assertEquals(LimitWarningLevel.NORMAL, guard.getStatus(AiProvider.GEMINI, 100).warningLevel)

        store.setCount(AiProvider.GEMINI, "2026-12-29", 70)
        assertEquals(LimitWarningLevel.INFO_70, guard.getStatus(AiProvider.GEMINI, 100).warningLevel)

        store.setCount(AiProvider.GEMINI, "2026-12-29", 90)
        val hard = guard.getStatus(AiProvider.GEMINI, 100)
        assertEquals(LimitWarningLevel.HARD_90, hard.warningLevel)
        assertTrue(hard.needsConfirmation)
        assertFalse(hard.isLocked)

        store.setCount(AiProvider.GEMINI, "2026-12-29", 100)
        val locked = guard.getStatus(AiProvider.GEMINI, 100)
        assertEquals(LimitWarningLevel.LOCKED_100, locked.warningLevel)
        assertTrue(locked.isLocked)

        val afterReset = guard.resetToday(AiProvider.GEMINI, 100)
        assertEquals(0, afterReset.usedToday)
        assertEquals(LimitWarningLevel.NORMAL, afterReset.warningLevel)
    }

    @Test
    fun `rate limiter enforces minimum cooldown gap using virtual clock`() = runTest {
        var nowMs = 10_000L
        val limiter = RateLimiter(clockMs = { nowMs }, scope = backgroundScope)

        assertEquals(0, limiter.tryAcquireOrRemaining(minGapSeconds = 12))
        nowMs += 3_000L
        assertEquals(9, limiter.tryAcquireOrRemaining(minGapSeconds = 12))
        nowMs += 10_000L
        assertEquals(0, limiter.tryAcquireOrRemaining(minGapSeconds = 12))
    }

    @Test
    fun `http error classifier distinguishes 429 RPM vs 429 RPD and validates base url`() {
        val rpm = HttpErrorClassifier.classifyHttpError(
            429,
            """{"error":{"message":"Rate limit exceeded: requests per minute (RPM). Try again in 7s"}}""",
            retryAfterHeader = "7",
        )
        assertTrue(rpm is ClipperError.RateLimitRpm)
        assertEquals(7, (rpm as ClipperError.RateLimitRpm).retryAfterSeconds)

        val rpd = HttpErrorClassifier.classifyHttpError(
            429,
            """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded: requests per day limit reached."}}""",
        )
        assertTrue(rpd is ClipperError.RateLimitRpd)

        val valid = HttpErrorClassifier.normalizeHttpsBaseUrl(
            "https://openrouter.ai/api/v1/",
            AiProvider.OPENROUTER.defaultBaseUrl,
        )
        assertEquals("https://openrouter.ai/api/v1", valid)

        var rejectedHttp = false
        try {
            HttpErrorClassifier.normalizeHttpsBaseUrl("http://insecure.example/v1", AiProvider.GROQ.defaultBaseUrl)
        } catch (_: ClipperError.InvalidBaseUrl) {
            rejectedHttp = true
        }
        assertTrue(rejectedHttp)

        var rejectedLocal = false
        try {
            HttpErrorClassifier.normalizeHttpsBaseUrl("https://127.0.0.1/v1", AiProvider.GROQ.defaultBaseUrl)
        } catch (_: ClipperError.InvalidBaseUrl) {
            rejectedLocal = true
        }
        assertTrue(rejectedLocal)
    }

    @Test
    fun `openai compatible client parses free models and completion text`() {
        val client = OpenAiCompatibleClient()
        val modelsJson = """
            {
              "data": [
                {
                  "id": "vendor/paid-large",
                  "name": "Paid Large",
                  "context_length": 128000,
                  "pricing": {"prompt": "0.001", "completion": "0.002"}
                },
                {
                  "id": "vendor/model-alpha:free",
                  "name": "Alpha Free",
                  "context_length": 64000,
                  "pricing": {"prompt": "0", "completion": "0"}
                },
                {
                  "id": "openai/whisper-v3",
                  "name": "Whisper"
                }
              ]
            }
        """.trimIndent()

        val models = client.parseModelsResponse(AiProvider.OPENROUTER, modelsJson)
        assertEquals(2, models.size) // whisper skipped
        assertEquals("vendor/model-alpha:free", models[0].id)
        assertTrue(models[0].isFreeTier)
        assertFalse(models[1].isFreeTier)

        val completion = """
            {"choices":[{"message":{"content":"[{\"mulai\":\"00:05\",\"selesai\":\"00:35\",\"hook\":\"H\",\"alasan\":\"A\",\"skor\":8,\"caption\":\"C\",\"hashtag\":[\"#fyp\"]}]"}}]}
        """.trimIndent()
        assertTrue(client.extractCompletionText(completion)?.startsWith("[") == true)
    }
}
