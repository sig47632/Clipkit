package com.example.data.network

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

    suspend fun fetchAvailableModels(apiKey: String): Result<List<GeminiModelInfo>> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext Result.failure(ClipperError.InvalidApiKey("Masukkan API key Gemini terlebih dahulu."))
            }

            val request = Request.Builder()
                .url("$baseUrl/models?pageSize=100")
                .header(HEADER_API_KEY, cleanKey)
                .get()
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(mapHttpError(response.code, bodyStr))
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
    ): Result<List<ClipMoment>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(ClipperError.InvalidApiKey())
        }

        val normalizedModel = modelId.removePrefix("models/").trim()
        if (!SAFE_MODEL_ID_REGEX.matches(normalizedModel)) {
            return@withContext Result.failure(ClipperError.ModelUnavailable("Nama model dari API tidak valid."))
        }

        val canonicalUrl = YouTubeUrlParser.normalizeToWatchUrl(youtubeUrl)
            ?: return@withContext Result.failure(ClipperError.InvalidYoutubeUrl())

        val safeDuration = durationSeconds.coerceIn(15, 60)
        val payload = buildGenerateContentPayload(
            youtubeUrl = canonicalUrl,
            style = style,
            durationSeconds = safeDuration,
        )

        val request = Request.Builder()
            .url("$baseUrl/models/$normalizedModel:generateContent")
            .header(HEADER_API_KEY, cleanKey)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(mapHttpError(response.code, bodyStr))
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

            results.add(
                GeminiModelInfo(
                    id = rawName,
                    displayName = obj.optString("displayName").ifBlank { rawName },
                    description = obj.optString("description"),
                    inputTokenLimit = obj.optInt("inputTokenLimit", 0),
                    outputTokenLimit = obj.optInt("outputTokenLimit", 0),
                    recommendedForVideo = isRecommended,
                )
            )
        }

        // Dynamic capability sorting (never hardcodes any specific model name)
        return results.sortedWith(
            compareByDescending<GeminiModelInfo> { it.recommendedForVideo }
                .thenByDescending { it.inputTokenLimit }
                .thenBy { it.id }
        )
    }

    private fun buildGenerateContentPayload(
        youtubeUrl: String,
        style: ClipStyle,
        durationSeconds: Int,
    ): JSONObject {
        val prompt = buildString {
            appendLine("Tonton video YouTube ini secara menyeluruh dan temukan 5 sampai 10 momen paling menarik untuk dijadikan klip pendek vertikal (Reels/Shorts/TikTok).")
            appendLine("Gaya momen yang dicari: ${style.label} — fokus pada ${style.promptInstruction}.")
            appendLine("Target durasi setiap klip: sekitar $durationSeconds detik (rentang wajar ${ (durationSeconds - 5).coerceAtLeast(10) }-${ (durationSeconds + 5).coerceAtMost(65) } detik).")
            appendLine("Gunakan bahasa Indonesia yang natural, tajam, dan siap pakai.")
            appendLine("Urutkan berdasarkan skor paling tinggi (1-10).")
            appendLine("Pastikan setiap item memiliki:")
            appendLine("- mulai: timestamp format MM:SS atau HH:MM:SS")
            appendLine("- selesai: timestamp format MM:SS atau HH:MM:SS")
            appendLine("- hook: kalimat pembuka 1 baris yang memancing penonton bertahan 3 detik pertama")
            appendLine("- alasan: alasan singkat mengapa momen ini menarik sesuai gaya ${style.label}")
            appendLine("- skor: angka bulat 1 sampai 10")
            appendLine("- caption: caption menarik siap unggah dalam bahasa Indonesia")
            appendLine("- hashtag: array 3-5 hashtag relevan tanpa spasi (diawali #)")
            appendLine("Kembalikan HANYA JSON array valid sesuai skema.")
        }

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
            put(JSONObject().put("text", prompt))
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
            // Skip internal thought tokens if returned by reasoning models
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text")
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    internal fun mapHttpError(code: Int, body: String): ClipperError {
        val apiMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        val apiStatus = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("status").orEmpty()
        }.getOrDefault("")
        val lower = "$apiStatus $apiMsg".lowercase(Locale.ROOT)

        return when {
            code == 429 || lower.contains("resource_exhausted") || lower.contains("quota") ->
                ClipperError.QuotaExceeded()

            code == 401 || code == 403 ||
                lower.contains("api_key_invalid") ||
                lower.contains("api key not valid") ||
                lower.contains("invalid api key") ->
                ClipperError.InvalidApiKey()

            code == 404 || lower.contains("model is not found") || lower.contains("not supported for generatecontent") ->
                ClipperError.ModelUnavailable()

            lower.contains("private") || lower.contains("unavailable") || lower.contains("cannot fetch") ->
                ClipperError.VideoPrivateOrUnsupported()

            code == 400 && (lower.contains("file_uri") || lower.contains("youtube") || lower.contains("url")) ->
                ClipperError.InvalidYoutubeUrl("Link YouTube tidak dapat diproses oleh AI. Pastikan link valid dan video bersifat publik.")

            code == 400 && lower.contains("api key") ->
                ClipperError.InvalidApiKey()

            else -> {
                val safeDetail = if (apiMsg.isNotBlank()) {
                    "Permintaan gagal ($code): ${apiMsg.take(180)}"
                } else {
                    "Permintaan ke Gemini API gagal (kode HTTP $code)."
                }
                ClipperError.ApiFailure(code, safeDetail)
            }
        }
    }

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val HEADER_API_KEY = "x-goog-api-key"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SAFE_MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._-]+$")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
