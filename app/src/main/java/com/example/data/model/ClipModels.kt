package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject

enum class ClipStyle(
    val id: String,
    val label: String,
    val emoji: String,
    val promptInstruction: String,
) {
    LUCU(
        id = "lucu",
        label = "Lucu",
        emoji = "😂",
        promptInstruction = "momen paling lucu, kocak, punchline tak terduga, atau reaksi mengundang tawa"
    ),
    EMOSIONAL(
        id = "emosional",
        label = "Emosional",
        emoji = "🥹",
        promptInstruction = "momen menyentuh hati, haru, inspiratif, atau penuh energi emosional yang kuat"
    ),
    KONTROVERSIAL(
        id = "kontroversial",
        label = "Kontroversial",
        emoji = "🔥",
        promptInstruction = "opini berani, perdebatan panas, pernyataan mengejutkan, atau sudut pandang yang memicu diskusi"
    ),
    EDUKATIF(
        id = "edukatif",
        label = "Edukatif",
        emoji = "💡",
        promptInstruction = "wawasan penting, tips praktis, penjelasan jernih, atau fakta menarik yang langsung bermanfaat"
    );

    companion object {
        fun fromId(id: String): ClipStyle = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: EDUKATIF
    }
}

data class GeminiModelInfo(
    val id: String,
    val displayName: String,
    val description: String,
    val inputTokenLimit: Int,
    val outputTokenLimit: Int,
    val recommendedForVideo: Boolean,
    val isFreeTier: Boolean = false,
    val provider: AiProvider = AiProvider.GEMINI,
)

data class ClipMoment(
    val mulai: String,
    val selesai: String,
    val startSeconds: Int,
    val endSeconds: Int,
    val hook: String,
    val alasan: String,
    val skor: Int,
    val caption: String,
    val hashtag: List<String>,
) {
    val durationSeconds: Int
        get() = (endSeconds - startSeconds).coerceAtLeast(1)

    fun copyableText(): String {
        val tags = hashtag.joinToString(" ") { tag ->
            val clean = tag.trim()
            if (clean.startsWith("#")) clean else "#$clean"
        }
        return if (tags.isBlank()) caption.trim() else "${caption.trim()}\n\n$tags"
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("mulai", mulai)
        put("selesai", selesai)
        put("startSeconds", startSeconds)
        put("endSeconds", endSeconds)
        put("hook", hook)
        put("alasan", alasan)
        put("skor", skor)
        put("caption", caption)
        put("hashtag", JSONArray(hashtag))
    }

    companion object {
        fun fromJsonObject(obj: JSONObject): ClipMoment {
            val tagsArray = obj.optJSONArray("hashtag")
            val tags = buildList {
                if (tagsArray != null) {
                    for (i in 0 until tagsArray.length()) {
                        val t = tagsArray.optString(i).trim()
                        if (t.isNotEmpty()) add(if (t.startsWith("#")) t else "#$t")
                    }
                }
            }
            return ClipMoment(
                mulai = obj.optString("mulai", "00:00"),
                selesai = obj.optString("selesai", "00:30"),
                startSeconds = obj.optInt("startSeconds", 0),
                endSeconds = obj.optInt("endSeconds", 30),
                hook = obj.optString("hook"),
                alasan = obj.optString("alasan"),
                skor = obj.optInt("skor", 5).coerceIn(1, 10),
                caption = obj.optString("caption"),
                hashtag = tags,
            )
        }
    }
}

data class ClipAnalysisResult(
    val id: Long = 0L,
    val youtubeUrl: String,
    val videoId: String,
    val style: ClipStyle,
    val targetDurationSeconds: Int,
    val modelId: String,
    val moments: List<ClipMoment>,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val provider: AiProvider = AiProvider.GEMINI,
    val keySlot: KeySlot = KeySlot.PRIMARY,
    val fromCache: Boolean = false,
)

sealed class ClipperError(val userMessage: String) : Exception(userMessage) {
    class InvalidApiKey(detail: String = "API key Gemini tidak valid atau akses ditolak. Periksa kembali key kamu di tab Kunci.") :
        ClipperError(detail)

    class QuotaExceeded(detail: String = "Kuota API habis atau batas permintaan tercapai. Gunakan Key Cadangan atau pindah provider gratis.") :
        ClipperError(detail)

    class RateLimitRpm(
        val retryAfterSeconds: Int? = null,
        detail: String = "Batas permintaan per menit (429 RPM) tercapai. Tunggu jeda singkat atau coba lagi.",
    ) : ClipperError(detail)

    class RateLimitRpd(
        detail: String = "Kuota harian API habis (429 RPD). Retry dihentikan otomatis—ganti ke Key Cadangan atau pindah provider gratis.",
    ) : ClipperError(detail)

    class DailyGuardLocked(
        detail: String = "Batas aman kuota harian aplikasi (100%) tercapai. Reset counter di Pengaturan atau naikkan batas harian.",
    ) : ClipperError(detail)

    class CooldownActive(
        val remainingSeconds: Int,
        detail: String = "Jeda rate limit masih aktif. Tunggu ${remainingSeconds}d lagi sebelum mengirim permintaan baru.",
    ) : ClipperError(detail)

    class InvalidBaseUrl(
        detail: String = "Base URL provider tidak valid. Gunakan alamat https:// yang benar.",
    ) : ClipperError(detail)

    class InvalidYoutubeUrl(detail: String = "Link YouTube tidak valid. Gunakan link publik seperti youtube.com/watch?v=... atau youtu.be/...") :
        ClipperError(detail)

    class NetworkDisconnected(detail: String = "Koneksi internet terputus atau waktu tunggu habis. Periksa jaringan kamu lalu coba lagi.") :
        ClipperError(detail)

    class ModelUnavailable(detail: String = "Model yang dipilih tidak tersedia atau belum mendukung permintaan ini. Pilih model lain dari daftar API.") :
        ClipperError(detail)

    class InvalidResponse(detail: String = "Respons AI belum sesuai format yang diharapkan. Coba lagi atau pilih model lain.") :
        ClipperError(detail)

    class VideoPrivateOrUnsupported(detail: String = "Video tidak dapat ditonton AI. Pastikan video YouTube bersifat publik dan dapat diakses.") :
        ClipperError(detail)

    class ApiFailure(val httpCode: Int, detail: String) : ClipperError(detail)
}
