package com.example.data.network

import com.example.data.model.ClipperError
import org.json.JSONObject
import java.net.URI
import java.util.Locale

object HttpErrorClassifier {

    private val SAFE_MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._:/-]+$")

    fun isSafeModelId(modelId: String): Boolean {
        val clean = modelId.trim()
        return clean.isNotEmpty() &&
            !clean.contains("..") &&
            !clean.contains("//") &&
            SAFE_MODEL_ID_REGEX.matches(clean)
    }

    fun normalizeHttpsBaseUrl(raw: String, fallback: String): String {
        val candidate = raw.trim().ifEmpty { fallback }.trimEnd('/')
        val uri = runCatching { URI(candidate) }.getOrNull()
            ?: throw ClipperError.InvalidBaseUrl()
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "https" || host.isBlank()) {
            throw ClipperError.InvalidBaseUrl("Base URL wajib menggunakan https:// yang valid.")
        }
        if (host == "localhost" || host == "127.0.0.1" || host == "0.0.0.0" ||
            host == "169.254.169.254" || host.startsWith("10.") ||
            host.startsWith("192.168.") || host.startsWith("172.16.")
        ) {
            throw ClipperError.InvalidBaseUrl("Alamat lokal/privat tidak diizinkan sebagai Base URL.")
        }
        return candidate
    }

    fun classifyHttpError(
        code: Int,
        body: String,
        retryAfterHeader: String? = null,
    ): ClipperError {
        val errorObj = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val apiMsg = errorObj?.optString("message").orEmpty()
            .ifBlank { runCatching { JSONObject(body).optString("message") }.getOrDefault("") }
        val apiStatus = errorObj?.optString("status").orEmpty()
        val apiType = errorObj?.optString("type").orEmpty()
        val lower = "$apiStatus $apiType $apiMsg".lowercase(Locale.ROOT)

        return when {
            code == 429 || lower.contains("resource_exhausted") || lower.contains("rate_limit") -> {
                if (looksLikeDailyQuota(lower)) {
                    ClipperError.RateLimitRpd(
                        "Kuota harian habis (429 RPD). Retry dihentikan—gunakan Key Cadangan atau pindah provider gratis."
                    )
                } else {
                    val retrySec = parseRetryAfterSeconds(retryAfterHeader, lower)
                    val waitHint = if (retrySec != null) " (${retrySec}d)" else ""
                    ClipperError.RateLimitRpm(
                        retryAfterSeconds = retrySec,
                        detail = "Batas permintaan per menit (429 RPM) tercapai$waitHint. Sistem akan mencoba ulang otomatis."
                    )
                }
            }

            code == 401 || code == 403 ||
                lower.contains("api_key_invalid") ||
                lower.contains("api key not valid") ||
                lower.contains("invalid api key") ||
                lower.contains("invalid_api_key") ||
                lower.contains("unauthorized") ->
                ClipperError.InvalidApiKey()

            code == 402 || lower.contains("insufficient_quota") || lower.contains("insufficient credits") ->
                ClipperError.RateLimitRpd(
                    "Kredit/kuota akun habis (RPD/Billing). Gunakan Key Cadangan atau pindah ke provider gratis."
                )

            code == 404 || lower.contains("model is not found") ||
                lower.contains("model_not_found") ||
                lower.contains("not supported for generatecontent") ->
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
                    "Permintaan ke API gagal (kode HTTP $code)."
                }
                ClipperError.ApiFailure(code, safeDetail)
            }
        }
    }

    internal fun looksLikeDailyQuota(lowerText: String): Boolean {
        val dailyIndicators = listOf(
            "per day",
            "per_day",
            "perday",
            "daily",
            "rpd",
            "requests per day",
            "tokens per day",
            "billing",
            "credit",
            "exceeded your current quota",
            "quota exceeded for metric",
            "free_tier_requests",
        )
        val minuteIndicators = listOf(
            "per minute",
            "per_minute",
            "rpm",
            "tpm",
            "try again in",
            "please retry in",
        )
        val hasDaily = dailyIndicators.any { lowerText.contains(it) }
        val hasMinute = minuteIndicators.any { lowerText.contains(it) }
        // If it explicitly mentions per-day/billing/RPD without purely per-minute retry guidance, treat as RPD.
        return when {
            hasDaily && !lowerText.contains("per minute") && !lowerText.contains("rpm") -> true
            lowerText.contains("per day") || lowerText.contains("daily") || lowerText.contains("rpd") -> true
            hasMinute -> false
            else -> false
        }
    }

    private fun parseRetryAfterSeconds(header: String?, lowerBody: String): Int? {
        header?.trim()?.toDoubleOrNull()?.let { return it.toInt().coerceIn(1, 120) }
        val regex = Regex("(?:retry in|try again in)\\s*([0-9]+(?:\\.[0-9]+)?)\\s*s")
        val match = regex.find(lowerBody)
        return match?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt()?.coerceIn(1, 120)
    }
}
