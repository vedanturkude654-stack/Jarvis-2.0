package com.jarvis.assistant.ai

import android.util.Log
import com.google.gson.JsonParser
import com.jarvis.assistant.service.ServiceLogBuffer
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Single adapter interface separating provider wire formats from Jarvis business logic.
 * Add future non-OpenAI adapters (e.g., native Anthropic/Ollama) by implementing this interface
 * and registering it in [AiProviderRegistry].
 */
interface AiProviderAdapter {
    val formatId: String

    suspend fun chatCompletions(
        config: AiProviderConfig,
        messages: List<AiChatMessage>,
        tools: List<AiToolDefinition> = emptyList()
    ): AiChatResult

    suspend fun listModels(config: AiProviderConfig): AiModelsResult

    suspend fun testConnection(config: AiProviderConfig): AiConnectionTestResult

    /** Aborts any in-flight HTTP request so Stop/"bas" cancels immediately. */
    fun cancelActiveRequest() {}
}

/** Shared URL normalization, secret redaction, Logcat logging, and HTTP error mapping. */
object AiProviderErrorClassifier {

    const val LOG_TAG = "JarvisAi"

    /**
     * Trims spaces and trailing slashes, and removes accidental `/chat/completions` or `/models`
     * suffixes so endpoint joining stays clean.
     */
    fun normalizeBaseUrl(raw: String): String {
        var cleaned = raw.trim().replace(Regex("[\\r\\n\\s]+"), "")
        while (cleaned.endsWith('/')) cleaned = cleaned.dropLast(1)
        val lower = cleaned.lowercase()
        when {
            lower.endsWith("/chat/completions") -> cleaned = cleaned.dropLast("/chat/completions".length)
            lower.endsWith("/models") -> cleaned = cleaned.dropLast("/models".length)
        }
        while (cleaned.endsWith('/')) cleaned = cleaned.dropLast(1)
        return cleaned
    }

    fun sanitizeKey(raw: String): String =
        raw.trim().replace(Regex("[\\r\\n\\s]+"), "")

    fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("https://") || lower.startsWith("http://")) && url.length > 10
    }

    /** Removes bearer tokens, API keys, and query secrets before logging or showing in UI. */
    fun redactSecrets(raw: String): String {
        return raw
            .replace(Regex("Bearer\\s+[A-Za-z0-9._\\-+/=]+", RegexOption.IGNORE_CASE), "Bearer ***")
            .replace(Regex("key=[^&\\s\"']+"), "key=***")
            .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "sk-***")
            .replace(Regex("gsk_[A-Za-z0-9_\\-]{8,}"), "gsk_***")
            .replace(Regex("AIza[A-Za-z0-9_\\-]{8,}"), "AIza***")
    }

    fun extractErrorMessage(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        val parsed = runCatching {
            val root = JsonParser.parseString(rawBody)
            when {
                root.isJsonObject -> {
                    val obj = root.asJsonObject
                    val err = obj.get("error")
                    when {
                        err != null && err.isJsonObject -> {
                            val errObj = err.asJsonObject
                            val msg = errObj.get("message")?.asString?.trim().orEmpty()
                            val code = errObj.get("code")?.asString?.trim().orEmpty()
                            val status = errObj.get("status")?.asString?.trim().orEmpty()
                            listOf(status, code, msg).filter { it.isNotBlank() }.distinct().joinToString(" - ")
                        }
                        err != null && err.isJsonPrimitive -> err.asString.trim()
                        obj.has("message") -> obj.get("message").asString.trim()
                        else -> ""
                    }
                }
                root.isJsonArray && root.asJsonArray.size() > 0 -> {
                    val first = root.asJsonArray[0]
                    if (first.isJsonObject) {
                        first.asJsonObject.getAsJsonObject("error")?.get("message")?.asString?.trim().orEmpty()
                    } else {
                        ""
                    }
                }
                else -> ""
            }
        }.getOrDefault("")
        val clean = parsed.ifBlank { rawBody.replace(Regex("\\s+"), " ").trim() }
        return redactSecrets(clean).take(220)
    }

    fun classifyHttp(httpStatus: Int, rawBody: String, providerName: String, model: String = ""): AiProviderError {
        val detail = extractErrorMessage(rawBody)
        val combined = "$detail ${redactSecrets(rawBody)}".lowercase()
        val msg = when {
            httpStatus == 401 || httpStatus == 403 ||
                combined.contains("api_key_invalid") ||
                combined.contains("invalid api key") ||
                combined.contains("incorrect api key") ||
                combined.contains("unauthorized") -> {
                "Invalid API key for $providerName (HTTP $httpStatus)." +
                    if (detail.isNotBlank()) " ${detail.take(100)}" else " Check your key in AI Provider settings."
            }
            httpStatus == 404 || combined.contains("model_not_found") || combined.contains("does not exist") -> {
                val hint = if (model.isNotBlank()) "model \"$model\" or URL" else "base URL or model"
                "Wrong $hint on $providerName (HTTP 404)." +
                    if (detail.isNotBlank()) " ${detail.take(100)}" else ""
            }
            httpStatus == 429 || combined.contains("rate limit") || combined.contains("quota") || combined.contains("resource_exhausted") -> {
                "Limit reached on $providerName (HTTP 429). Wait a moment or check your quota."
            }
            httpStatus in 500..599 -> {
                "$providerName server error (HTTP $httpStatus). Try again shortly."
            }
            httpStatus == 400 -> {
                "Bad request on $providerName (HTTP 400): ${detail.take(120).ifBlank { "check URL, model, or key format." }}"
            }
            else -> {
                "$providerName error (HTTP $httpStatus): ${detail.take(120).ifBlank { "request failed." }}"
            }
        }
        val kind = when {
            httpStatus == 401 || httpStatus == 403 || combined.contains("api_key_invalid") -> AiErrorKind.INVALID_KEY
            httpStatus == 404 -> AiErrorKind.NOT_FOUND
            httpStatus == 429 || combined.contains("rate limit") || combined.contains("quota") -> AiErrorKind.RATE_LIMITED
            httpStatus in 500..599 -> AiErrorKind.SERVER_ERROR
            httpStatus == 400 -> AiErrorKind.BAD_REQUEST
            else -> AiErrorKind.UNKNOWN
        }
        return AiProviderError(kind = kind, userMessage = msg, httpStatus = httpStatus, detail = detail)
    }

    fun classifyThrowable(err: Throwable, providerName: String): AiProviderError {
        val safeMsg = redactSecrets(err.message.orEmpty()).take(140)
        return when (err) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException -> AiProviderError(
                kind = AiErrorKind.NO_INTERNET,
                userMessage = "No internet connection or unreachable host for $providerName.",
                detail = "${err.javaClass.simpleName}: $safeMsg"
            )
            is SocketTimeoutException, is InterruptedIOException -> AiProviderError(
                kind = AiErrorKind.TIMEOUT,
                userMessage = "Request to $providerName timed out. Check your connection and try again.",
                detail = "${err.javaClass.simpleName}: $safeMsg"
            )
            is SSLException -> AiProviderError(
                kind = AiErrorKind.UNKNOWN,
                userMessage = "Secure TLS error reaching $providerName. Check device date/time or VPN.",
                detail = "${err.javaClass.simpleName}: $safeMsg"
            )
            else -> AiProviderError(
                kind = AiErrorKind.UNKNOWN,
                userMessage = "Connection error ($providerName): ${err.javaClass.simpleName}.",
                detail = safeMsg
            )
        }
    }

    fun logHttpError(tag: String, provider: String, httpStatus: Int, body: String) {
        val safeBody = redactSecrets(body.replace(Regex("\\s+"), " ").trim()).take(320)
        runCatching { Log.e(LOG_TAG, "[$tag] $provider HTTP=$httpStatus body=$safeBody") }
        ServiceLogBuffer.log("ai", "$provider HTTP $httpStatus: ${safeBody.take(120)}")
    }

    fun logException(tag: String, provider: String, err: Throwable) {
        val safeMsg = redactSecrets(err.message.orEmpty()).take(180)
        runCatching { Log.e(LOG_TAG, "[$tag] $provider ${err.javaClass.simpleName}: $safeMsg", err) }
        ServiceLogBuffer.log("ai", "$provider ${err.javaClass.simpleName}: $safeMsg")
    }

    fun logInfo(tag: String, message: String) {
        val safe = redactSecrets(message).take(200)
        runCatching { Log.i(LOG_TAG, "[$tag] $safe") }
        ServiceLogBuffer.log("ai", safe)
    }
}
