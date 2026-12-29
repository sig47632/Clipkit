package com.example

import com.example.data.model.ClipperError
import com.example.data.network.GeminiRestClient
import com.example.data.network.MomentJsonParser
import com.example.data.util.YouTubeUrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClipperKitUnitTest {

    @Test
    fun `extractVideoId supports watch, short, shorts, live, and mobile links`() {
        assertEquals("dQw4w9WgXcQ", YouTubeUrlParser.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlParser.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlParser.extractVideoId("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlParser.extractVideoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ&feature=share"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlParser.extractVideoId("https://www.youtube.com/live/dQw4w9WgXcQ"))
    }

    @Test
    fun `isValidYouTubeUrl rejects invalid domains and unsafe schemes`() {
        assertFalse(YouTubeUrlParser.isValidYouTubeUrl(""))
        assertFalse(YouTubeUrlParser.isValidYouTubeUrl("https://evil.example/watch?v=dQw4w9WgXcQ"))
        assertFalse(YouTubeUrlParser.isValidYouTubeUrl("javascript:alert(1)"))
        assertFalse(YouTubeUrlParser.isValidYouTubeUrl("https://www.youtube.com/watch?v=short"))
        assertNull(YouTubeUrlParser.normalizeToWatchUrl("https://vimeo.com/123456"))
    }

    @Test
    fun `buildTimestampUrl creates normalized link with seconds`() {
        val url = YouTubeUrlParser.buildTimestampUrl("https://youtu.be/dQw4w9WgXcQ", 95)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=95s", url)
    }

    @Test
    fun `timestamp parsing and formatting round trips`() {
        assertEquals(75, YouTubeUrlParser.parseTimestampToSeconds("01:15"))
        assertEquals(3665, YouTubeUrlParser.parseTimestampToSeconds("1:01:05"))
        assertEquals(42, YouTubeUrlParser.parseTimestampToSeconds("42s"))
        assertEquals("01:15", YouTubeUrlParser.formatSeconds(75))
        assertEquals("1:01:05", YouTubeUrlParser.formatSeconds(3665))
    }

    @Test
    fun `moment parser extracts markdown fenced JSON and sorts descending by score`() {
        val sample = """
            ```json
            [
              {
                "mulai": "02:10",
                "selesai": "02:40",
                "hook": "Reaksi paling pecah!",
                "alasan": "Punchline cepat di detik awal.",
                "skor": 7,
                "caption": "Gak nyangka banget bakal gini 😂",
                "hashtag": ["lucu", "#viral", "fyp"]
              },
              {
                "mulai": "00:45",
                "selesai": "01:15",
                "hook": "Plot twist gila di tengah podcast!",
                "alasan": "Momen mengejutkan dengan retensi tinggi.",
                "skor": 12,
                "caption": "Wajib nonton sampai habis!",
                "hashtag": ["#podcast", "clip"]
              }
            ]
            ```
        """.trimIndent()

        val parsed = MomentJsonParser.parseMomentsFromModelText(sample)
        assertEquals(2, parsed.size)
        assertEquals(10, parsed[0].skor) // clamped from 12 to 10
        assertEquals(45, parsed[0].startSeconds)
        assertEquals(listOf("#podcast", "#clip"), parsed[0].hashtag)
        assertEquals(7, parsed[1].skor)
        assertEquals(listOf("#lucu", "#viral", "#fyp"), parsed[1].hashtag)
    }

    @Test
    fun `moment parser handles wrapped object JSON`() {
        val wrapped = """
            {
              "momen": [
                {
                  "mulai": "00:10",
                  "selesai": "00:35",
                  "hook": "Tips hemat waktu 10x lipat",
                  "alasan": "Langsung ke poin utama.",
                  "skor": 9,
                  "caption": "Catat trik ini sekarang!",
                  "hashtag": "#tips #produktivitas"
                }
              ]
            }
        """.trimIndent()

        val parsed = MomentJsonParser.parseMomentsFromModelText(wrapped)
        assertEquals(1, parsed.size)
        assertEquals(9, parsed[0].skor)
        assertEquals(25, parsed[0].durationSeconds)
        assertEquals(listOf("#tips", "#produktivitas"), parsed[0].hashtag)
    }

    @Test(expected = ClipperError.InvalidResponse::class)
    fun `moment parser throws InvalidResponse on garbage text`() {
        MomentJsonParser.parseMomentsFromModelText("Maaf tidak ada json di sini")
    }

    @Test
    fun `gemini client maps HTTP errors to clear Indonesian error types`() {
        val client = GeminiRestClient()

        val badKey = client.mapHttpError(400, """{"error":{"status":"INVALID_ARGUMENT","message":"API key not valid."}}""")
        assertTrue(badKey is ClipperError.InvalidApiKey)

        val forbidden = client.mapHttpError(403, """{"error":{"message":"Permission denied"}}""")
        assertTrue(forbidden is ClipperError.InvalidApiKey)

        val quota = client.mapHttpError(429, """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded"}}""")
        assertTrue(quota is ClipperError.RateLimitRpm || quota is ClipperError.RateLimitRpd)

        val missingModel = client.mapHttpError(404, """{"error":{"message":"Model is not found"}}""")
        assertTrue(missingModel is ClipperError.ModelUnavailable)

        val badUrl = client.mapHttpError(400, """{"error":{"message":"Invalid youtube file_uri"}}""")
        assertTrue(badUrl is ClipperError.InvalidYoutubeUrl)
    }

    @Test
    fun `gemini client dynamically parses only generateContent models`() {
        val client = GeminiRestClient()
        val json = """
            {
              "models": [
                {
                  "name": "models/text-embed-alpha",
                  "displayName": "Embed Alpha",
                  "supportedGenerationMethods": ["embedContent"],
                  "inputTokenLimit": 2048
                },
                {
                  "name": "models/example-model-lite",
                  "displayName": "Example Lite",
                  "supportedGenerationMethods": ["generateContent"],
                  "inputTokenLimit": 32768
                },
                {
                  "name": "models/example-model-pro",
                  "displayName": "Example Pro",
                  "supportedGenerationMethods": ["generateContent"],
                  "inputTokenLimit": 1048576
                }
              ]
            }
        """.trimIndent()

        val models = client.parseModelsResponse(json)
        assertEquals(2, models.size)
        assertEquals("example-model-lite", models[0].id)
        assertTrue(models[0].isFreeTier)
        assertNotNull(models.firstOrNull { it.id == "example-model-pro" })
    }
}
