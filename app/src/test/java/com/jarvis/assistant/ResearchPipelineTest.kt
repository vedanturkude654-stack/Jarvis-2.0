package com.jarvis.assistant

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.live.GeminiLiveClient
import com.jarvis.assistant.search.GeminiGroundedSearchRepository
import com.jarvis.assistant.search.SafeUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchPipelineTest {

    @Test
    fun sanitizeAnswerTextRejectsUndefinedNullAndBlank() {
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText(null))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText(""))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("   "))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("undefined"))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("UNDEFINED"))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("null"))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("NaN"))
        assertNull(GeminiGroundedSearchRepository.sanitizeAnswerText("[object Object]"))

        assertEquals(
            "ISRO launched Chandrayaan-3 successfully.",
            GeminiGroundedSearchRepository.sanitizeAnswerText("  ISRO launched Chandrayaan-3 successfully.  ")
        )
        assertEquals(
            "पुण्याचे आजचे हवामान उष्ण आहे.",
            GeminiGroundedSearchRepository.sanitizeAnswerText("पुण्याचे आजचे हवामान उष्ण आहे.")
        )
    }

    @Test
    fun parseGroundedResponseExtractsSourcesAndHandlesMalformedChunksSafely() {
        val raw = """
            {
              "candidates": [{
                "finishReason": "STOP",
                "content": {
                  "parts": [
                    {"text": "undefined"},
                    {"text": null},
                    {"text": "Mumbai weather is 31°C and humid today."},
                    "not-an-object"
                  ]
                },
                "groundingMetadata": {
                  "groundingChunks": [
                    {"web": {"uri": "https://weather.example.com/mumbai", "title": "Weather Example"}},
                    {"web": {"uri": "javascript:alert(1)", "title": "Bad Link"}},
                    {"web": {"uri": null, "title": "Null Url"}},
                    "bad-chunk"
                  ],
                  "webSearchQueries": ["Mumbai weather today", null, "Mumbai temperature"]
                }
              }]
            }
        """.trimIndent()

        val parsed = GeminiGroundedSearchRepository.parseGroundedResponse(
            raw = raw,
            query = "Mumbai weather",
            grounded = true,
            modelUsed = "gemini-3.5-flash-lite"
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.ok)
        assertTrue(parsed.grounded)
        assertEquals("Mumbai weather is 31°C and humid today.", parsed.answerText)
        assertEquals(1, parsed.sources.size)
        assertEquals("Weather Example", parsed.sources[0].title)
        assertEquals("https://weather.example.com/mumbai", parsed.sources[0].url)
        assertEquals(listOf("Mumbai weather today", "Mumbai temperature"), parsed.suggestions)
    }

    @Test
    fun parseGroundedResponseRejectsOnlyUndefinedTextAndExtractsBlockReason() {
        val onlyUndefined = """
            {"candidates":[{"content":{"parts":[{"text":"undefined"}]}}]}
        """.trimIndent()
        assertNull(
            GeminiGroundedSearchRepository.parseGroundedResponse(onlyUndefined, "test", grounded = true)
        )

        val blocked = """
            {"promptFeedback":{"blockReason":"SAFETY"}}
        """.trimIndent()
        assertEquals("SAFETY", GeminiGroundedSearchRepository.extractBlockReason(blocked))
    }

    @Test
    fun parseDuckDuckGoHtmlResultsUnwrapsRedirectsAndBlocksUnsafeSchemes() {
        val html = """
            <div class="result">
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fen.wikipedia.org%2Fwiki%2FKotlin_(programming_language)&amp;rut=1">Kotlin &amp; JVM</a>
              <div class="result__snippet">Kotlin is a cross-platform, statically typed language.</div>
            </div>
            <div class="result">
              <a class="result__a" href="javascript:alert(1)">Bad Script</a>
              <div class="result__snippet">Should be skipped.</div>
            </div>
        """.trimIndent()

        val results = GeminiGroundedSearchRepository.parseDuckDuckGoHtmlResults(html, maxResults = 4)
        assertEquals(1, results.size)
        assertEquals("Kotlin & JVM", results[0].title)
        assertEquals("https://en.wikipedia.org/wiki/Kotlin_(programming_language)", results[0].url)
        assertTrue(results[0].snippet.contains("statically typed"))
        assertTrue(SafeUrlValidator.isAllowedWebUrlJvm(results[0].url))
        assertFalse(SafeUrlValidator.isAllowedWebUrlJvm("javascript:alert(1)"))
    }

    @Test
    fun redactAndPreviewStripsApiKeys() {
        val raw = "GET ?key=AIzaSySecret1234567890 header x-goog-api-key: AIzaSyAnother987654321"
        val redacted = GeminiGroundedSearchRepository.redactAndPreview(raw)
        assertFalse(redacted.contains("AIzaSySecret"))
        assertFalse(redacted.contains("AIzaSyAnother"))
        assertTrue(redacted.contains("key=***"))
    }

    @Test
    fun buildToolResponseJsonUsesAnswerTextAndNeverDegradesToDoneOrUndefined() {
        val responseObj = JsonObject().apply {
            addProperty("ok", true)
            addProperty("answer", "Chandrayaan-3 landed on the lunar south pole in August 2023.")
            add("result", JsonNull.INSTANCE)
            add("sources", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("title", "ISRO")
                    addProperty("url", "https://www.isro.gov.in")
                })
            })
        }
        val json = GeminiLiveClient.buildToolResponseJson("call-123", "answer_with_search", responseObj)
        val parsed = JsonParser.parseString(json).asJsonObject
        val fr = parsed.getAsJsonObject("toolResponse")
            .getAsJsonArray("functionResponses")[0].asJsonObject
        assertEquals("call-123", fr.get("id").asString)
        assertEquals("answer_with_search", fr.get("name").asString)
        val resultText = fr.getAsJsonObject("response").get("result").asString
        assertEquals("Chandrayaan-3 landed on the lunar south pole in August 2023.", resultText)
        assertFalse(resultText.equals("done", ignoreCase = true))
        assertFalse(resultText.equals("undefined", ignoreCase = true))

        val undefinedObj = JsonObject().apply {
            addProperty("ok", false)
            addProperty("result", "undefined")
            addProperty("error", "quota_exceeded")
        }
        val errJson = GeminiLiveClient.buildToolResponseJson("call-456", "answer_with_search", undefinedObj)
        val errResult = JsonParser.parseString(errJson).asJsonObject
            .getAsJsonObject("toolResponse")
            .getAsJsonArray("functionResponses")[0].asJsonObject
            .getAsJsonObject("response").get("result").asString
        assertEquals("error: quota_exceeded", errResult)
    }
}
