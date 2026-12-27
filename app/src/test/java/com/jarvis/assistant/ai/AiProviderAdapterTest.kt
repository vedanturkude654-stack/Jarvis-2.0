package com.jarvis.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class AiProviderAdapterTest {

    @Test
    fun presetUrlsMatchSpecification() {
        assertEquals("https://api.groq.com/openai/v1", AiProviderPreset.GROQ.defaultBaseUrl)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", AiProviderPreset.GEMINI.defaultBaseUrl)
        assertEquals("https://openrouter.ai/api/v1", AiProviderPreset.OPENROUTER.defaultBaseUrl)
        assertEquals("https://api.openai.com/v1", AiProviderPreset.OPENAI.defaultBaseUrl)
        assertEquals("https://api.apinex.bond/v1", AiProviderPreset.APINEX.defaultBaseUrl)
        assertEquals("", AiProviderPreset.CUSTOM.defaultBaseUrl)
    }

    @Test
    fun normalizeBaseUrlTrimsSpacesSlashesAndSuffixes() {
        assertEquals(
            "https://api.groq.com/openai/v1",
            AiProviderErrorClassifier.normalizeBaseUrl("  https://api.groq.com/openai/v1///  ")
        )
        assertEquals(
            "https://api.openai.com/v1",
            AiProviderErrorClassifier.normalizeBaseUrl("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://openrouter.ai/api/v1",
            AiProviderErrorClassifier.normalizeBaseUrl("https://openrouter.ai/api/v1/models/")
        )
        assertEquals(
            "https://api.apinex.bond/v1",
            AiProviderErrorClassifier.normalizeBaseUrl(" https://api.apinex.bond/v1\n")
        )
    }

    @Test
    fun sanitizeKeyStripsWhitespaceAndNewlines() {
        assertEquals("sk-test123456", AiProviderErrorClassifier.sanitizeKey("  sk-test123456 \r\n "))
    }

    @Test
    fun redactSecretsHidesBearerAndProviderKeys() {
        val raw = "Authorization: Bearer abcdef123456 key=AIzaSyTest1234567890 sk-proj99999999999 gsk_secretkey12345"
        val redacted = AiProviderErrorClassifier.redactSecrets(raw)
        assertFalse(redacted.contains("abcdef123456"))
        assertFalse(redacted.contains("AIzaSyTest1234567890"))
        assertFalse(redacted.contains("sk-proj99999999999"))
        assertFalse(redacted.contains("gsk_secretkey12345"))
        assertTrue(redacted.contains("Bearer ***"))
        assertTrue(redacted.contains("key=***"))
        assertTrue(redacted.contains("sk-***"))
        assertTrue(redacted.contains("gsk_***"))
    }

    @Test
    fun classifyHttpCoversAllRequestedErrorCategories() {
        val e401 = AiProviderErrorClassifier.classifyHttp(401, """{"error":{"message":"Incorrect API key"}}""", "OpenAI")
        assertEquals(AiErrorKind.INVALID_KEY, e401.kind)
        assertEquals(401, e401.httpStatus)
        assertTrue(e401.userMessage.contains("401"))

        val e403 = AiProviderErrorClassifier.classifyHttp(403, """{"error":{"message":"Forbidden"}}""", "Groq")
        assertEquals(AiErrorKind.INVALID_KEY, e403.kind)
        assertEquals(403, e403.httpStatus)

        val e400InvalidKey = AiProviderErrorClassifier.classifyHttp(
            400,
            """{"error":{"status":"INVALID_ARGUMENT","message":"API_KEY_INVALID: API key not valid"}}""",
            "Gemini"
        )
        assertEquals(AiErrorKind.INVALID_KEY, e400InvalidKey.kind)

        val e404 = AiProviderErrorClassifier.classifyHttp(404, """{"error":{"message":"model_not_found"}}""", "APInex", "foo-model")
        assertEquals(AiErrorKind.NOT_FOUND, e404.kind)
        assertTrue(e404.userMessage.contains("404"))
        assertTrue(e404.userMessage.contains("foo-model"))

        val e429 = AiProviderErrorClassifier.classifyHttp(429, """{"error":{"message":"Rate limit exceeded"}}""", "OpenRouter")
        assertEquals(AiErrorKind.RATE_LIMITED, e429.kind)
        assertTrue(e429.userMessage.contains("429"))

        val e500 = AiProviderErrorClassifier.classifyHttp(500, """{"error":{"message":"Internal error"}}""", "Groq")
        assertEquals(AiErrorKind.SERVER_ERROR, e500.kind)
        assertTrue(e500.userMessage.contains("500"))
    }

    @Test
    fun classifyThrowableCoversNoInternetTimeoutAndTls() {
        assertEquals(
            AiErrorKind.NO_INTERNET,
            AiProviderErrorClassifier.classifyThrowable(UnknownHostException("api.groq.com"), "Groq").kind
        )
        assertEquals(
            AiErrorKind.NO_INTERNET,
            AiProviderErrorClassifier.classifyThrowable(ConnectException("unreachable"), "OpenAI").kind
        )
        assertEquals(
            AiErrorKind.TIMEOUT,
            AiProviderErrorClassifier.classifyThrowable(SocketTimeoutException("timeout"), "OpenRouter").kind
        )
        val tls = AiProviderErrorClassifier.classifyThrowable(SSLException("handshake"), "Custom")
        assertTrue(tls.userMessage.contains("TLS"))
    }

    @Test
    fun registryReturnsOpenAiCompatibleAdapterForEveryPreset() {
        AiProviderPreset.entries.forEach { preset ->
            val adapter = AiProviderRegistry.adapterFor(preset)
            assertEquals("openai_compatible", adapter.formatId)
        }
    }
}
