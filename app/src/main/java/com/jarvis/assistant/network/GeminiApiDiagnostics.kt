package com.jarvis.assistant.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.google.gson.JsonParser
import com.jarvis.assistant.service.ServiceLogBuffer
import okhttp3.OkHttpClient
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

enum class GeminiErrorKind(val code: String) {
    NO_INTERNET("no_internet"),
    TIMEOUT("timeout"),
    INVALID_KEY("invalid_key"),
    QUOTA_EXCEEDED("quota_exceeded"),
    MODEL_NOT_FOUND("model_not_found"),
    BAD_REQUEST("bad_request"),
    SERVER_ERROR("server_error"),
    UNKNOWN("unknown")
}

data class GeminiApiError(
    val kind: GeminiErrorKind,
    val userMessage: String,
    val httpStatus: Int? = null,
    val model: String? = null,
    val detail: String? = null
) {
    /** True only when switching to a fallback model ID could realistically succeed. */
    val shouldTryFallbackModel: Boolean
        get() = kind == GeminiErrorKind.MODEL_NOT_FOUND ||
            kind == GeminiErrorKind.SERVER_ERROR ||
            kind == GeminiErrorKind.BAD_REQUEST
}

data class ConnectionTestResult(
    val ok: Boolean,
    val message: String,
    val errorKind: GeminiErrorKind? = null,
    val modelUsed: String? = null,
    val httpStatus: Int? = null
)

/**
 * Shared diagnostics, Logcat logging (strictly secret-redacted), active Gemini model IDs,
 * OkHttp timeouts, and human-readable error classification for all Jarvis network clients.
 */
object GeminiApiDiagnostics {

    const val LOG_TAG = "JarvisNet"
    const val REST_BASE = "https://generativelanguage.googleapis.com/v1beta/models"
    const val LIVE_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    /**
     * Active Gemini REST models (Dec 2026):
     * - gemini-2.0-flash was shut down June 1, 2026.
     * - gemini-2.5-flash was deprecated Nov 2, 2026 and auto-routes to gemini-3.5-flash-lite.
     */
    val REST_MODELS: List<String> = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-2.5-flash-lite"
    )

    /** Stronger model order used ONLY for initial planning (turn 0) of complex multi-step tasks. */
    val PLANNING_MODELS: List<String> = listOf(
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash-lite"
    )

    /**
     * Active Gemini Live WebSocket models (Dec 2026):
     * - models/gemini-3.1-flash-live-preview is the locked primary Live voice model.
     * - models/gemini-3.8-live kept as secondary fallback.
     */
    val LIVE_MODELS: List<String> = listOf(
        "models/gemini-3.1-flash-live-preview",
        "models/gemini-3.8-live"
    )

    fun buildRestClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun generateContentUrl(model: String): String = "$REST_BASE/$model:generateContent"

    fun isDeviceOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    /** Removes any API key query params, AIza tokens, or header values before logging or displaying. */
    fun redactSecrets(raw: String): String {
        return raw
            .replace(Regex("key=[^&\\s\"']+"), "key=***")
            .replace(Regex("x-goog-api-key[\"']?\\s*[:=]\\s*[\"']?[^\\s\"',}]+", RegexOption.IGNORE_CASE), "x-goog-api-key=***")
            .replace(Regex("AIza[0-9A-Za-z_\\-]{8,}"), "AIza***")
    }

    fun extractErrorDetail(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        val parsed = runCatching {
            val errObj = JsonParser.parseString(rawBody).asJsonObject.getAsJsonObject("error")
            val msg = errObj?.get("message")?.asString?.trim().orEmpty()
            val status = errObj?.get("status")?.asString?.trim().orEmpty()
            val reason = errObj?.getAsJsonArray("details")
                ?.mapNotNull { runCatching { it.asJsonObject.get("reason")?.asString }.getOrNull() }
                ?.firstOrNull()
                .orEmpty()
            listOf(status, reason, msg).filter { it.isNotBlank() }.distinct().joinToString(" - ")
        }.getOrDefault("")
        val clean = if (parsed.isNotBlank()) parsed else rawBody.replace(Regex("\\s+"), " ").trim()
        return redactSecrets(clean).take(220)
    }

    fun classifyHttpError(httpStatus: Int, rawBody: String, model: String? = null): GeminiApiError {
        val detail = extractErrorDetail(rawBody)
        val combined = "$detail ${redactSecrets(rawBody)}".lowercase()
        val modelLabel = model?.let { " ($it)" }.orEmpty()

        val (kind, msg) = when {
            httpStatus == 401 || httpStatus == 403 ||
                combined.contains("api_key_invalid") ||
                combined.contains("api key not valid") ||
                combined.contains("api key expired") ||
                combined.contains("permission_denied") ||
                combined.contains("unauthenticated") -> {
                GeminiErrorKind.INVALID_KEY to
                    "Invalid or restricted Gemini API key (HTTP $httpStatus). Update your key in Settings."
            }
            httpStatus == 429 || combined.contains("resource_exhausted") || combined.contains("quota") -> {
                GeminiErrorKind.QUOTA_EXCEEDED to
                    "Gemini quota exceeded (HTTP 429). Wait a minute or check your AI Studio billing/limits."
            }
            httpStatus == 404 || combined.contains("not found") || combined.contains("is not supported") -> {
                GeminiErrorKind.MODEL_NOT_FOUND to
                    "Gemini model not found$modelLabel (HTTP $httpStatus). Check model access or update Jarvis."
            }
            httpStatus in 500..599 -> {
                GeminiErrorKind.SERVER_ERROR to
                    "Gemini server error (HTTP $httpStatus). Please try again shortly."
            }
            httpStatus == 400 -> {
                val hint = detail.take(120).ifBlank { "invalid request payload" }
                GeminiErrorKind.BAD_REQUEST to
                    "Request rejected by Gemini (HTTP 400): $hint"
            }
            else -> {
                GeminiErrorKind.UNKNOWN to
                    "Gemini request failed (HTTP $httpStatus)${if (detail.isNotBlank()) ": ${detail.take(100)}" else "."}"
            }
        }
        return GeminiApiError(kind, msg, httpStatus = httpStatus, model = model, detail = detail)
    }

    fun classifyThrowable(err: Throwable, model: String? = null, deviceOnline: Boolean = true): GeminiApiError {
        val safeMsg = redactSecrets(err.message.orEmpty()).take(160)
        val (kind, msg) = when {
            !deviceOnline ||
                err is UnknownHostException ||
                err is ConnectException ||
                err is NoRouteToHostException -> {
                GeminiErrorKind.NO_INTERNET to
                    "No internet connection. Check Wi-Fi, mobile data, or Private DNS/VPN."
            }
            err is SocketTimeoutException || err is InterruptedIOException -> {
                GeminiErrorKind.TIMEOUT to
                    "Connection timed out waiting for Gemini. Check signal strength and try again."
            }
            err is SSLException -> {
                GeminiErrorKind.UNKNOWN to
                    "Secure TLS connection failed (${safeMsg.ifBlank { err.javaClass.simpleName }}). Check phone date/time or VPN."
            }
            else -> {
                GeminiErrorKind.UNKNOWN to
                    "Network error (${err.javaClass.simpleName}${if (safeMsg.isNotBlank()) ": $safeMsg" else ""})."
            }
        }
        return GeminiApiError(kind, msg, model = model, detail = "${err.javaClass.simpleName}: $safeMsg")
    }

    fun logHttpError(component: String, model: String, httpStatus: Int, rawBody: String) {
        val safeBody = redactSecrets(rawBody.replace(Regex("\\s+"), " ").trim()).take(400)
        val line = "[$component] model=$model HTTP=$httpStatus body=$safeBody"
        safeLogE(line)
        ServiceLogBuffer.log(component, "$model HTTP $httpStatus: ${safeBody.take(140)}")
    }

    fun logException(component: String, model: String, err: Throwable) {
        val safeMsg = redactSecrets(err.message.orEmpty()).take(200)
        val line = "[$component] model=$model exception=${err.javaClass.name} msg=$safeMsg"
        safeLogE(line, err)
        ServiceLogBuffer.log(component, "$model ${err.javaClass.simpleName}: $safeMsg")
    }

    fun logInfo(component: String, message: String) {
        val safe = redactSecrets(message).take(240)
        safeLogI("[$component] $safe")
        ServiceLogBuffer.log(component, safe)
    }

    private fun safeLogE(message: String, tr: Throwable? = null) {
        runCatching {
            if (tr != null) Log.e(LOG_TAG, message, tr) else Log.e(LOG_TAG, message)
        }
    }

    private fun safeLogI(message: String) {
        runCatching { Log.i(LOG_TAG, message) }
    }
}
