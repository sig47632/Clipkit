package com.example.data.network

import com.example.data.model.ClipMoment
import com.example.data.model.ClipperError
import com.example.data.util.YouTubeUrlParser
import org.json.JSONArray
import org.json.JSONObject

object MomentJsonParser {

    fun parseMomentsFromModelText(rawText: String): List<ClipMoment> {
        val cleanedJson = stripMarkdownFences(rawText).trim()
        if (cleanedJson.isEmpty()) {
            throw ClipperError.InvalidResponse("AI tidak mengembalikan data momen.")
        }

        val jsonArray = extractJsonArray(cleanedJson)
            ?: throw ClipperError.InvalidResponse("Format JSON momen tidak dapat dibaca. Coba ulangi pencarian.")

        val moments = mutableListOf<ClipMoment>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val parsed = parseSingleMoment(obj) ?: continue
            moments.add(parsed)
        }

        if (moments.isEmpty()) {
            throw ClipperError.InvalidResponse("Tidak ada momen valid yang berhasil diurai dari respons AI.")
        }

        return moments.sortedWith(
            compareByDescending<ClipMoment> { it.skor }.thenBy { it.startSeconds }
        )
    }

    private fun extractJsonArray(json: String): JSONArray? {
        // Direct array
        if (json.startsWith("[")) {
            return runCatching { JSONArray(json) }.getOrNull()
        }

        // Wrapped object (e.g. {"momen": [...]} or {"moments": [...]})
        if (json.startsWith("{")) {
            val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
            for (candidateKey in listOf("momen", "moments", "clips", "klip", "hasil", "data")) {
                obj.optJSONArray(candidateKey)?.let { return it }
            }
            // Fallback: pick first array property if present
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                obj.optJSONArray(key)?.let { return it }
            }
        }

        // Extract JSON array slice if surrounded by commentary
        val firstBracket = json.indexOf('[')
        val lastBracket = json.lastIndexOf(']')
        if (firstBracket >= 0 && lastBracket > firstBracket) {
            return runCatching { JSONArray(json.substring(firstBracket, lastBracket + 1)) }.getOrNull()
        }
        return null
    }

    private fun parseSingleMoment(obj: JSONObject): ClipMoment? {
        val hook = obj.optString("hook").trim()
        val alasan = obj.optString("alasan").trim()
        val caption = obj.optString("caption").trim()
        val rawMulai = obj.optString("mulai").trim()
        val rawSelesai = obj.optString("selesai").trim()

        if (hook.isEmpty() && caption.isEmpty()) return null

        val startSec = YouTubeUrlParser.parseTimestampToSeconds(rawMulai)
        val rawEndSec = YouTubeUrlParser.parseTimestampToSeconds(rawSelesai)
        val endSec = if (rawEndSec > startSec) rawEndSec else startSec + 30

        val normalizedStart = if (rawMulai.isNotEmpty() && rawMulai.contains(":")) {
            rawMulai
        } else {
            YouTubeUrlParser.formatSeconds(startSec)
        }
        val normalizedEnd = if (rawSelesai.isNotEmpty() && rawSelesai.contains(":") && rawEndSec > startSec) {
            rawSelesai
        } else {
            YouTubeUrlParser.formatSeconds(endSec)
        }

        val score = when (val rawScore = obj.opt("skor")) {
            is Number -> rawScore.toInt()
            is String -> rawScore.trim().toDoubleOrNull()?.toInt() ?: 5
            else -> 5
        }.coerceIn(1, 10)

        val hashtags = parseHashtags(obj.opt("hashtag"))

        return ClipMoment(
            mulai = normalizedStart,
            selesai = normalizedEnd,
            startSeconds = startSec,
            endSeconds = endSec,
            hook = hook.ifEmpty { "Momen Menarik" },
            alasan = alasan.ifEmpty { "Berpotensi tinggi untuk menarik perhatian penonton." },
            skor = score,
            caption = caption.ifEmpty { hook },
            hashtag = hashtags,
        )
    }

    private fun parseHashtags(raw: Any?): List<String> {
        return when (raw) {
            is JSONArray -> buildList {
                for (i in 0 until raw.length()) {
                    val token = raw.optString(i).trim().replace(" ", "")
                    if (token.isNotEmpty()) {
                        add(if (token.startsWith("#")) token else "#$token")
                    }
                }
            }
            is String -> raw.split(Regex("[\\s,]+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { if (it.startsWith("#")) it else "#$it" }
            else -> emptyList()
        }.distinct()
    }

    fun stripMarkdownFences(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        val endFence = withoutStart.lastIndexOf("```")
        return if (endFence >= 0) withoutStart.substring(0, endFence).trim() else withoutStart.trim()
    }
}
