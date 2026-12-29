package com.example.data.network

import com.example.data.guard.PromptOptimizer
import com.example.data.model.AiProvider
import com.example.data.model.ClipMoment
import com.example.data.model.ClipperError
import com.example.data.model.GeminiModelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = GeminiRestClient.defaultClient(),
) {

    suspend fun fetchAvailableModels(
        provider: AiProvider,
        apiKey: String,
        baseUrl: String,
    ): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(
                ClipperError.InvalidApiKey("Masukkan API key ${provider.shortName} terlebih dahulu.")
            )
        }

        val resolvedBase = try {
            HttpErrorClassifier.normalizeHttpsBaseUrl(baseUrl, provider.defaultBaseUrl)
        } catch (e: ClipperError) {
            return@withContext Result.failure(e)
        }

        val requestBuilder = Request.Builder()
            .url("$resolvedBase/models")
            .header("Authorization", "Bearer $cleanKey")
            .get()
        if (provider == AiProvider.OPENROUTER) {
            requestBuilder.header("X-Title", "ClipperKit")
        }

        try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        HttpErrorClassifier.classifyHttpError(
                            response.code,
                            bodyStr,
                            response.header("Retry-After"),
                        )
                    )
                }
                val models = parseModelsResponse(provider, bodyStr)
                if (models.isEmpty()) {
                    return@withContext Result.failure(
                        ClipperError.ModelUnavailable("Tidak ada model aktif ditemukan dari ${provider.displayName}.")
                    )
                }
                Result.success(models)
            }
        } catch (_: UnknownHostException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (_: SocketTimeoutException) {
            Result.failure(ClipperError.NetworkDisconnected("Koneksi timeout saat memeriksa key ${provider.shortName}."))
        } catch (_: IOException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: ClipperError) {
            Result.failure(e)
        } catch (_: Exception) {
            Result.failure(ClipperError.InvalidResponse("Gagal membaca daftar model dari ${provider.displayName}."))
        }
    }

    suspend fun generateMoments(
        provider: AiProvider,
        apiKey: String,
        baseUrl: String,
        modelId: String,
        optimizedPrompt: String,
    ): Result<List<ClipMoment>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(ClipperError.InvalidApiKey())
        }

        val resolvedBase = try {
            HttpErrorClassifier.normalizeHttpsBaseUrl(baseUrl, provider.defaultBaseUrl)
        } catch (e: ClipperError) {
            return@withContext Result.failure(e)
        }

        val cleanModel = modelId.trim()
        if (!HttpErrorClassifier.isSafeModelId(cleanModel)) {
            return@withContext Result.failure(ClipperError.ModelUnavailable("Nama model tidak valid."))
        }

        val safePrompt = PromptOptimizer.normalizeAndTrim(optimizedPrompt)
        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("temperature", 0.7)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put(
                                "content",
                                "Kamu asisten pembuat klip video pendek berbahasa Indonesia. Balas HANYA JSON array valid tanpa teks tambahan."
                            )
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", safePrompt)
                        }
                    )
                }
            )
        }

        val requestBuilder = Request.Builder()
            .url("$resolvedBase/chat/completions")
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (provider == AiProvider.OPENROUTER) {
            requestBuilder.header("X-Title", "ClipperKit")
        }

        try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        HttpErrorClassifier.classifyHttpError(
                            response.code,
                            bodyStr,
                            response.header("Retry-After"),
                        )
                    )
                }
                val text = extractCompletionText(bodyStr)
                    ?: return@withContext Result.failure(
                        ClipperError.InvalidResponse("Respons ${provider.shortName} kosong atau tidak sesuai format.")
                    )
                Result.success(MomentJsonParser.parseMomentsFromModelText(text))
            }
        } catch (_: UnknownHostException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (_: SocketTimeoutException) {
            Result.failure(ClipperError.NetworkDisconnected("Permintaan ke ${provider.shortName} melewati batas waktu."))
        } catch (_: IOException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: ClipperError) {
            Result.failure(e)
        } catch (_: Exception) {
            Result.failure(ClipperError.InvalidResponse("Gagal memproses respons dari ${provider.shortName}."))
        }
    }

    internal fun parseModelsResponse(provider: AiProvider, body: String): List<GeminiModelInfo> {
        val root = JSONObject(body)
        val arr = root.optJSONArray("data") ?: return emptyList()
        val list = mutableListOf<GeminiModelInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty()) continue
            val lower = id.lowercase(Locale.ROOT)
            val skip = lower.contains("whisper") || lower.contains("tts") || lower.contains("embed") ||
                lower.contains("guard") || lower.contains("moderation")
            if (skip) continue

            val pricingObj = obj.optJSONObject("pricing")
            val promptPrice = pricingObj?.optString("prompt")?.toDoubleOrNull()
            val completionPrice = pricingObj?.optString("completion")?.toDoubleOrNull()
            val isZeroPrice = promptPrice == 0.0 && completionPrice == 0.0

            val isFreeOrLight = lower.contains(":free") ||
                lower.contains("free") ||
                isZeroPrice ||
                lower.contains("instant") ||
                lower.contains("mini") ||
                lower.contains("flash") ||
                lower.contains("8b") ||
                lower.contains("7b") ||
                lower.contains("3b") ||
                provider == AiProvider.GROQ

            val contextLen = obj.optInt("context_length", obj.optInt("context_window", 0))
            val name = obj.optString("name").ifBlank { id }
            list.add(
                GeminiModelInfo(
                    id = id,
                    displayName = name,
                    description = obj.optString("description"),
                    inputTokenLimit = contextLen,
                    outputTokenLimit = 0,
                    recommendedForVideo = false,
                    isFreeTier = isFreeOrLight,
                    provider = provider,
                )
            )
        }

        return list.sortedWith(
            compareByDescending<GeminiModelInfo> { it.isFreeTier }
                .thenByDescending { it.id.contains(":free", ignoreCase = true) }
                .thenByDescending { it.inputTokenLimit }
                .thenBy { it.id }
        )
    }

    internal fun extractCompletionText(body: String): String? {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val content = choices.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        return content?.takeIf { it.isNotBlank() }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
