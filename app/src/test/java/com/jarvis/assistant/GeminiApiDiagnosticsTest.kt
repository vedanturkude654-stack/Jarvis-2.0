package com.jarvis.assistant

import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.network.GeminiErrorKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class GeminiApiDiagnosticsTest {

    @Test
    fun classifiesAllHttpErrorKindsAccurately() {
        val invalidKey400 = GeminiApiDiagnostics.classifyHttpError(
            400,
            """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""",
            "gemini-3.5-flash-lite"
        )
        assertEquals(GeminiErrorKind.INVALID_KEY, invalidKey400.kind)
        assertFalse(invalidKey400.shouldTryFallbackModel)

        val forbidden403 = GeminiApiDiagnostics.classifyHttpError(403, """{"error":{"message":"PERMISSION_DENIED"}}""", "gemini-3.5-flash-lite")
        assertEquals(GeminiErrorKind.INVALID_KEY, forbidden403.kind)

        val quota429 = GeminiApiDiagnostics.classifyHttpError(429, """{"error":{"status":"RESOURCE_EXHAUSTED","message":"Quota exceeded"}}""", "gemini-3.5-flash-lite")
        assertEquals(GeminiErrorKind.QUOTA_EXCEEDED, quota429.kind)
        assertFalse(quota429.shouldTryFallbackModel)

        val notFound404 = GeminiApiDiagnostics.classifyHttpError(404, """{"error":{"status":"NOT_FOUND","message":"models/old is not found"}}""", "old")
        assertEquals(GeminiErrorKind.MODEL_NOT_FOUND, notFound404.kind)
        assertTrue(notFound404.shouldTryFallbackModel)

        val server503 = GeminiApiDiagnostics.classifyHttpError(503, """{"error":{"message":"Service unavailable"}}""", "gemini-3.5-flash-lite")
        assertEquals(GeminiErrorKind.SERVER_ERROR, server503.kind)
        assertTrue(server503.shouldTryFallbackModel)

        val badReq400 = GeminiApiDiagnostics.classifyHttpError(400, """{"error":{"message":"Invalid field foo"}}""", "gemini-3.5-flash-lite")
        assertEquals(GeminiErrorKind.BAD_REQUEST, badReq400.kind)
        assertTrue(badReq400.shouldTryFallbackModel)
    }

    @Test
    fun classifiesNetworkAndTimeoutExceptionsAndRedactsSecrets() {
        val noNet = GeminiApiDiagnostics.classifyThrowable(UnknownHostException("generativelanguage.googleapis.com"))
        assertEquals(GeminiErrorKind.NO_INTERNET, noNet.kind)

        val timeout = GeminiApiDiagnostics.classifyThrowable(SocketTimeoutException("timeout"))
        assertEquals(GeminiErrorKind.TIMEOUT, timeout.kind)

        val leaked = "GET https://example.com?key=AIzaSySecretToken1234567890&foo=1"
        val clean = GeminiApiDiagnostics.redactSecrets(leaked)
        assertFalse(clean.contains("AIzaSySecretToken"))
        assertTrue(clean.contains("key=***"))
    }
}
