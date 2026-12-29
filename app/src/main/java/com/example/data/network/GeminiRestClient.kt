package com.example.data.network

import com.example.data.guard.PromptOptimizer
import com.example.data.model.AiProvider
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.model.ClipperError
import com.example.data.model.GeminiModelInfo
import com.example.data.util.YouTubeUrlParser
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
import java.util.concurrent.TimeUnit

class GeminiRestClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val baseUrl: String = BASE_URL,
) {

    suspend fun fetchAvailableModels(
        apiKey: String,
        overrideBaseUrl: String = baseUrl,
    ): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(ClipperError.InvalidApiKey("Masukkan API key Gemini terlebih dahulu."))
        }

        val resolvedBase = try {
            HttpErrorClassifier.normalizeHttpsBaseUrl(overrideBaseUrl, BASE_URL)
        } catch (e: ClipperError) {
            return@withContext Result.failure(e)
        }

        val request = Request.Builder()
            .url("$resolvedBase/models?pageSize=100")
            .header(HEADER_API_KEY, cleanKey)
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        mapHttpError(response.code, bodyStr, response.header("Retry-After"))
                    )
                }
                val models = parseModelsResponse(bodyStr)
                if (models.isEmpty()) {
                    return@withContext Result.failure(
                        ClipperError.ModelUnavailable("Tidak ditemukan model yang mendukung generateContent pada akun API key ini.")
                    )
                }
                Result.success(models)
            }
        } catch (e: UnknownHostException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: SocketTimeoutException) {
            Result.failure(ClipperError.NetworkDisconnected("Koneksi timeout saat memeriksa API key. Coba lagi."))
        } catch (e: IOException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: ClipperError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ClipperError.InvalidResponse("Gagal membaca daftar model dari API."))
        }
    }

    suspend fun analyzeYouTubeVideo(
        apiKey: String,
        modelId: String,
        youtubeUrl: String,
        style: ClipStyle,
        durationSeconds: Int,
        overrideBaseUrl: String = baseUrl,
        preOptimizedPrompt: String? = null,
    ): Result<List<ClipMoment>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(ClipperError.InvalidApiKey())
        }

        val resolvedBase = try {
            HttpErrorClassifier.normalizeHttpsBaseUrl(overrideBaseUrl, BASE_URL)
        } catch (e: ClipperError) {
            return@withContext Result.failure(e)
        }

        val normalizedModel = modelId.removePrefix("models/").trim()
        if (!HttpErrorClassifier.isSafeModelId(normalizedModel)) {
            return@withContext Result.failure(ClipperError.ModelUnavailable("Nama model dari API tidak valid."))
        }

        val canonicalUrl = YouTubeUrlParser.normalizeToWatchUrl(youtubeUrl)
            ?: return@withContext Result.failure(ClipperError.InvalidYoutubeUrl())

        val safeDuration = durationSeconds.coerceIn(15, 60)
        val promptText = PromptOptimizer.normalizeAndTrim(
            preOptimizedPrompt ?: buildClipPrompt(style, safeDuration, isNativeVideo = true)
        )
        val payload = buildGenerateContentPayload(canonicalUrl, promptText)

        val request = Request.Builder()
            .url("$resolvedBase/models/$normalizedModel:generateContent")
            .header(HEADER_API_KEY, cleanKey)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        mapHttpError(response.code, bodyStr, response.header("Retry-After"))
                    )
                }
                val text = extractModelText(bodyStr)
                    ?: return@withContext Result.failure(
                        ClipperError.InvalidResponse("Model tidak mengembalikan teks JSON. Coba model lain yang mendukung video.")
                    )
                val moments = MomentJsonParser.parseMomentsFromModelText(text)
                Result.success(moments)
            }
        } catch (e: UnknownHostException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: SocketTimeoutException) {
            Result.failure(
                ClipperError.NetworkDisconnected("Analisis video melewati batas waktu. Coba video lebih pendek atau koneksi lebih stabil.")
            )
        } catch (e: IOException) {
            Result.failure(ClipperError.NetworkDisconnected())
        } catch (e: ClipperError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ClipperError.InvalidResponse("Terjadi kendala saat memproses hasil AI."))
        }
    }

    internal fun parseModelsResponse(body: String): List<GeminiModelInfo> {
        val root = JSONObject(body)
        val arr = root.optJSONArray("models") ?: return emptyList()
        val results = mutableListOf<GeminiModelInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
            var supportsGenerate = false
            for (j in 0 until methods.length()) {
                if (methods.optString(j) == "generateContent") {
                    supportsGenerate = true
                    break
                }
            }
            if (!supportsGenerate) continue

            val rawName = obj.optString("name").removePrefix("models/").trim()
            if (rawName.isEmpty()) continue
            val lower = rawName.lowercase(Locale.ROOT)
            val isRecommended = !lower.contains("embedding") &&
                !lower.contains("aqa") &&
                !lower.contains("tts") &&
                !lower.contains("imagen") &&
                !lower.contains("image-generation") &&
                !lower.contains("learnlm")

            val isFreeLightweight = isRecommended && (
                lower.contains("flash") ||
                    lower.contains("lite") ||
                    lower.contains("free") ||
                    lower.contains("mini") ||
                    lower.contains("nano")
                )

            results.add(
                GeminiModelInfo(
                    id = rawName,
                    displayName = obj.optString("displayName").ifBlank { rawName },
                    description = obj.optString("description"),
                    inputTokenLimit = obj.optInt("inputTokenLimit", 0),
                    outputTokenLimit = obj.optInt("outputTokenLimit", 0),
                    recommendedForVideo = isRecommended,
                    isFreeTier = isFreeLightweight,
                    provider = AiProvider.GEMINI,
                )
            )
        }

        // Dynamic capability sorting (never hardcodes any specific model ID)
        return results.sortedWith(
            compareByDescending<GeminiModelInfo> { it.recommendedForVideo }
                .thenByDescending { it.isFreeTier }
                .thenByDescending { it.inputTokenLimit }
                .thenBy { it.id }
        )
    }

    private fun buildGenerateContentPayload(
        youtubeUrl: String,
        optimizedPrompt: String,
    ): JSONObject {
        val itemSchema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                put("mulai", JSONObject().put("type", "STRING"))
                put("selesai", JSONObject().put("type", "STRING"))
                put("hook", JSONObject().put("type", "STRING"))
                put("alasan", JSONObject().put("type", "STRING"))
                put("skor", JSONObject().put("type", "INTEGER"))
                put("caption", JSONObject().put("type", "STRING"))
                put("hashtag", JSONObject().apply {
                    put("type", "ARRAY")
                    put("items", JSONObject().put("type", "STRING"))
                })
            })
            put("required", JSONArray(listOf("mulai", "selesai", "hook", "alasan", "skor", "caption", "hashtag")))
        }

        val responseSchema = JSONObject().apply {
            put("type", "ARRAY")
            put("items", itemSchema)
        }

        val parts = JSONArray().apply {
            put(JSONObject().apply {
                put("file_data", JSONObject().apply {
                    put("mime_type", "video/mp4")
                    put("file_uri", youtubeUrl)
                })
            })
            put(JSONObject().put("text", optimizedPrompt))
        }

        return JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.7)
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema)
            })
        }
    }

    private fun extractModelText(body: String): String? {
        val root = JSONObject(body)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text")
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    internal fun mapHttpError(
        code: Int,
        body: String,
        retryAfterHeader: String? = null,
    ): ClipperError = HttpErrorClassifier.classifyHttpError(code, body, retryAfterHeader)

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val HEADER_API_KEY = "x-goog-api-key"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun buildClipPrompt(
            style: ClipStyle,
            durationSeconds: Int,
            isNativeVideo: Boolean,
            youtubeUrl: String = "",
        ): String = buildString {
            if (isNativeVideo) {
                appendLine("Tonton video YouTube ini dan temukan 5-10 momen terbaik untuk klip vertikal.")
            } else {
                appendLine("Buat 5-8 kandidat segmen klip vertikal untuk video YouTube publik: $youtubeUrl")
                appendLine("Catatan: kamu tidak mengakses stream video langsung, jadi rancang rekomendasi segmen, hook, alasan, caption, dan hashtag paling relevan.")
            }
            appendLine("Gaya: ${style.label} (${style.promptInstruction}).")
            appendLine("Target durasi: ~$durationSeconds dtk (rentang ${(durationSeconds - 5).coerceAtLeast(10)}-${(durationSeconds + 5).coerceAtMost(65)} dtk).")
            appendLine("Bahasa Indonesia natural, urut skor tertinggi 1-10.")
            appendLine("Field JSON array: mulai (MM:SS), selesai (MM:SS), hook, alasan, skor (int 1-10), caption, hashtag (array 3-5 string diawali #).")
            appendLine("Kembalikan HANYA JSON array valid.")
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
