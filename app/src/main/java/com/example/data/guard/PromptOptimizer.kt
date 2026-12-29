package com.example.data.guard

import java.security.MessageDigest

object PromptOptimizer {

    const val DEFAULT_MAX_CHARS = 1800

    fun normalizeAndTrim(raw: String, maxChars: Int = DEFAULT_MAX_CHARS): String {
        val cleaned = raw
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ")
            .replace(Regex("[ \\t\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()

        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars).trimEnd()
    }

    fun buildCacheHash(
        providerId: String,
        modelId: String,
        normalizedPrompt: String,
    ): String {
        val input = "${providerId.lowercase().trim()}|${modelId.lowercase().trim()}|$normalizedPrompt"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
