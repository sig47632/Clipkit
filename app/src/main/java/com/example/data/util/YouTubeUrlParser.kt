package com.example.data.util

import java.net.URI
import java.util.Locale

object YouTubeUrlParser {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val ALLOWED_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "youtu.be",
        "www.youtu.be",
        "music.youtube.com",
    )

    fun extractVideoId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in ALLOWED_HOSTS) return null

        val path = uri.path.orEmpty().trim('/')
        val candidate = when {
            host.endsWith("youtu.be") -> path.substringBefore('/')
            path == "watch" -> parseQueryParam(uri.rawQuery, "v")
            path.startsWith("shorts/") -> path.removePrefix("shorts/").substringBefore('/')
            path.startsWith("live/") -> path.removePrefix("live/").substringBefore('/')
            path.startsWith("embed/") -> path.removePrefix("embed/").substringBefore('/')
            else -> null
        }

        return candidate?.takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    fun isValidYouTubeUrl(rawUrl: String): Boolean = extractVideoId(rawUrl) != null

    fun normalizeToWatchUrl(rawUrl: String): String? {
        val id = extractVideoId(rawUrl) ?: return null
        return "https://www.youtube.com/watch?v=$id"
    }

    fun buildTimestampUrl(rawUrlOrVideoId: String, startSeconds: Int): String? {
        val id = if (VIDEO_ID_REGEX.matches(rawUrlOrVideoId.trim())) {
            rawUrlOrVideoId.trim()
        } else {
            extractVideoId(rawUrlOrVideoId)
        } ?: return null
        val safeSec = startSeconds.coerceAtLeast(0)
        return "https://www.youtube.com/watch?v=$id&t=${safeSec}s"
    }

    fun parseTimestampToSeconds(raw: String): Int {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return 0

        // Handle pure integer/decimal seconds like "75" or "75s"
        val withoutS = cleaned.removeSuffix("s").removeSuffix("S").trim()
        withoutS.toDoubleOrNull()?.let { return it.toInt().coerceAtLeast(0) }

        val parts = withoutS.split(":").map { it.trim().toIntOrNull() }
        if (parts.any { it == null }) return 0
        val ints = parts.filterNotNull()
        return when (ints.size) {
            1 -> ints[0].coerceAtLeast(0)
            2 -> (ints[0] * 60 + ints[1]).coerceAtLeast(0)
            3 -> (ints[0] * 3600 + ints[1] * 60 + ints[2]).coerceAtLeast(0)
            else -> 0
        }
    }

    fun formatSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun parseQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (pair in rawQuery.split("&")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = pair.substring(0, idx)
            if (k == key) return pair.substring(idx + 1)
        }
        return null
    }
}
