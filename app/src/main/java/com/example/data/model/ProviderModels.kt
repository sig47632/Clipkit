package com.example.data.model

enum class AiProvider(
    val id: String,
    val displayName: String,
    val shortName: String,
    val defaultBaseUrl: String,
    val isFreeTier: Boolean,
    val supportsNativeVideoUrl: Boolean,
    val tierNote: String,
    val keyPlaceholder: String,
) {
    GEMINI(
        id = "gemini",
        displayName = "Gemini Free",
        shortName = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        isFreeTier = true,
        supportsNativeVideoUrl = true,
        tierNote = "Tier gratis mendukung analisis video YouTube publik langsung. Batas RPM/RPD mengikuti akun/project Google AI Studio kamu.",
        keyPlaceholder = "AIza…",
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter Free",
        shortName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        isFreeTier = true,
        supportsNativeVideoUrl = false,
        tierNote = "Menyediakan banyak model berlabel :free. Batas RPM/RPD mengikuti akun OpenRouter kamu (analisis berbasis prompt/teks link).",
        keyPlaceholder = "sk-or-v1-…",
    ),
    GROQ(
        id = "groq",
        displayName = "Groq Free",
        shortName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        isFreeTier = true,
        supportsNativeVideoUrl = false,
        tierNote = "Inferensi sangat cepat dengan kuota gratis. Batas RPM/RPD/TPM mengikuti akun GroqCloud kamu (analisis berbasis prompt/teks link).",
        keyPlaceholder = "gsk_…",
    );

    companion object {
        fun fromId(id: String?): AiProvider =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GEMINI
    }
}

enum class KeySlot(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    PRIMARY(id = "primary", label = "Key Utama", shortLabel = "Utama"),
    BACKUP(id = "backup", label = "Key Cadangan", shortLabel = "Cadangan");

    fun other(): KeySlot = if (this == PRIMARY) BACKUP else PRIMARY

    companion object {
        fun fromId(id: String?): KeySlot =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: PRIMARY
    }
}

data class ProviderConfig(
    val provider: AiProvider,
    val baseUrl: String = provider.defaultBaseUrl,
    val activeKeySlot: KeySlot = KeySlot.PRIMARY,
    val selectedModelId: String? = null,
    val customModelId: String = "",
    val dailyLimit: Int = DEFAULT_DAILY_LIMIT,
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
    val freeModelsOnly: Boolean = false,
) {
    val effectiveModelId: String?
        get() = customModelId.trim().takeIf { it.isNotEmpty() } ?: selectedModelId?.takeIf { it.isNotBlank() }

    companion object {
        const val DEFAULT_DAILY_LIMIT = 100
        const val DEFAULT_COOLDOWN_SECONDS = 12
    }
}

enum class LimitWarningLevel {
    NORMAL,      // < 70%
    INFO_70,     // 70% - 89% (kuning/info)
    HARD_90,     // 90% - 99% (oranye/peringatan keras + konfirmasi)
    LOCKED_100,  // >= 100% (merah/terkunci)
}

data class QuotaStatus(
    val dateKey: String,
    val usedToday: Int,
    val dailyLimit: Int,
) {
    val safeLimit: Int get() = dailyLimit.coerceAtLeast(1)
    val ratio: Float get() = (usedToday.toFloat() / safeLimit.toFloat()).coerceAtLeast(0f)
    val percent: Int get() = ((usedToday * 100f) / safeLimit).toInt().coerceAtMost(999)
    val warningLevel: LimitWarningLevel
        get() = when {
            usedToday >= safeLimit -> LimitWarningLevel.LOCKED_100
            ratio >= 0.90f -> LimitWarningLevel.HARD_90
            ratio >= 0.70f -> LimitWarningLevel.INFO_70
            else -> LimitWarningLevel.NORMAL
        }
    val isLocked: Boolean get() = warningLevel == LimitWarningLevel.LOCKED_100
    val needsConfirmation: Boolean get() = warningLevel == LimitWarningLevel.HARD_90
}

enum class LimitEventType(val label: String, val badge: String) {
    RPM_429("Rate Limit per Menit (RPM)", "429 RPM"),
    RPD_429("Kuota Harian Habis (RPD)", "429 RPD"),
    DAILY_GUARD_100("Batas Aman Harian Tercapai", "100%"),
    COOLDOWN_ACTIVE("Jeda Rate Limit Aktif", "Cooldown");

    companion object {
        fun fromName(name: String): LimitEventType =
            entries.firstOrNull { it.name == name } ?: RPM_429
    }
}

data class LimitEvent(
    val id: Long = 0L,
    val occurredAtMillis: Long = System.currentTimeMillis(),
    val provider: AiProvider,
    val modelId: String,
    val keySlot: KeySlot,
    val eventType: LimitEventType,
    val detail: String,
)

data class CachedMomentResponse(
    val cacheKey: String,
    val providerId: String,
    val modelId: String,
    val responseJson: String,
    val createdAtMillis: Long,
    val lastAccessedMillis: Long,
)

data class KeySlotSummary(
    val provider: AiProvider,
    val slot: KeySlot,
    val hasKey: Boolean,
    val maskedPreview: String?,
    val isVerified: Boolean,
)

data class AiAnalysisOutcome(
    val moments: List<ClipMoment>,
    val fromCache: Boolean,
    val retryCount: Int,
    val provider: AiProvider,
    val modelId: String,
    val keySlot: KeySlot,
    val optimizedPromptChars: Int,
)
