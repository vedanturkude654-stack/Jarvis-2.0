package com.jarvis.assistant.live

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.network.ConnectionTestResult
import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.network.GeminiApiError
import com.jarvis.assistant.network.GeminiErrorKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/** Event callbacks emitted by GeminiLiveClient from the OkHttp WebSocket thread. */
interface GeminiLiveListener {
    fun onSetupComplete()
    fun onAudioPcm(pcm24k: ByteArray)
    fun onInputTranscript(text: String)
    fun onOutputTranscript(text: String) = Unit
    fun onInterrupted()
    fun onTurnComplete()
    fun onToolCall(callId: String, name: String, args: JsonObject)
    fun onGoAway()
    fun onClosed(code: Int, reason: String)
    fun onError(message: String)
}

/** Low-level OkHttp WebSocket client for the Gemini Live BidiGenerateContent API. */
class GeminiLiveClient(
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val gson = Gson()
    @Volatile private var webSocket: WebSocket? = null

    fun connect(
        apiKey: String,
        voice: VoiceOption,
        systemInstruction: String,
        includeTools: Boolean,
        crowdMode: Boolean = false,
        modelName: String = LIVE_MODEL,
        listener: GeminiLiveListener
    ) {
        close()
        val request = Request.Builder()
            .url(ENDPOINT_BASE)
            .header("x-goog-api-key", apiKey.trim())
            .build()

        GeminiApiDiagnostics.logInfo("live", "connecting model=$modelName")
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                GeminiApiDiagnostics.logInfo("live", "ws open HTTP=${response.code} model=$modelName")
                val setup = buildSetupPayload(voice, systemInstruction, includeTools, crowdMode, modelName)
                webSocket.send(gson.toJson(setup))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJsonMessage(text, listener)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleJsonMessage(bytes.utf8(), listener)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                val safeReason = GeminiApiDiagnostics.redactSecrets(reason)
                GeminiApiDiagnostics.logInfo("live", "ws closing code=$code reason=$safeReason")
                webSocket.close(1000, null)
                listener.onClosed(code, safeReason.ifBlank { "closed" })
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val safeReason = GeminiApiDiagnostics.redactSecrets(reason)
                GeminiApiDiagnostics.logInfo("live", "ws closed code=$code reason=$safeReason")
                listener.onClosed(code, safeReason.ifBlank { "closed" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code
                val rawBody = runCatching { response?.body?.string().orEmpty() }.getOrDefault("")
                val classified = if (status != null) {
                    GeminiApiDiagnostics.logHttpError("live", modelName, status, rawBody.ifBlank { t.message.orEmpty() })
                    GeminiApiDiagnostics.classifyHttpError(status, rawBody.ifBlank { t.message.orEmpty() }, modelName)
                } else {
                    GeminiApiDiagnostics.logException("live", modelName, t)
                    GeminiApiDiagnostics.classifyThrowable(t, modelName)
                }
                listener.onError(classified.userMessage)
            }
        })
    }

    fun sendAudioChunk(pcm16k: ByteArray): Boolean {
        val ws = webSocket ?: return false
        val encoded = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        val payload = JsonObject().apply {
            add("realtimeInput", JsonObject().apply {
                add("audio", JsonObject().apply {
                    addProperty("mimeType", "audio/pcm;rate=16000")
                    addProperty("data", encoded)
                })
            })
        }
        return ws.send(gson.toJson(payload))
    }

    fun sendVideoFrame(jpegBytes: ByteArray): Boolean {
        val ws = webSocket ?: return false
        val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = JsonObject().apply {
            add("realtimeInput", JsonObject().apply {
                add("video", JsonObject().apply {
                    addProperty("mimeType", "image/jpeg")
                    addProperty("data", encoded)
                })
            })
        }
        return ws.send(gson.toJson(payload))
    }

    fun sendClientText(text: String): Boolean {
        val ws = webSocket ?: return false
        val payload = JsonObject().apply {
            add("clientContent", JsonObject().apply {
                add("turns", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("role", "user")
                        add("parts", JsonArray().apply {
                            add(JsonObject().apply { addProperty("text", text) })
                        })
                    })
                })
                addProperty("turnComplete", true)
            })
        }
        return ws.send(gson.toJson(payload))
    }

    fun sendToolResponse(callId: String, name: String, responseObj: JsonObject): Boolean {
        val ws = webSocket ?: return false
        val json = buildToolResponseJson(callId, name, responseObj)
        runCatching { android.util.Log.d(LIVE_LOG_TAG, "OUT toolResponse: $json") }
        com.jarvis.assistant.service.ServiceLogBuffer.log("tool_ws", "OUT toolResponse id=$callId name=$name")
        return ws.send(json)
    }

    fun close() {
        val ws = webSocket
        webSocket = null
        ws?.close(1000, "client close")
    }

    private fun buildSetupPayload(
        voice: VoiceOption,
        systemInstruction: String,
        includeTools: Boolean,
        crowdMode: Boolean,
        modelName: String
    ): JsonObject = buildSetupPayloadJson(
        voice = voice,
        systemInstruction = systemInstruction,
        includeTools = includeTools,
        crowdMode = crowdMode,
        modelName = modelName
    )

    private fun handleJsonMessage(raw: String, listener: GeminiLiveListener) {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return

        if (root.has("setupComplete")) {
            runCatching { android.util.Log.d(LIVE_LOG_TAG, "IN setupComplete") }
            listener.onSetupComplete()
            return
        }

        if (root.has("goAway")) {
            runCatching { android.util.Log.d(LIVE_LOG_TAG, "IN goAway") }
            listener.onGoAway()
        }

        root.getAsJsonObject("toolCall")?.getAsJsonArray("functionCalls")?.forEach { elem ->
            val call = elem.asJsonObject
            val id = call.get("id")?.asString.orEmpty()
            val name = call.get("name")?.asString.orEmpty()
            val args = call.getAsJsonObject("args") ?: JsonObject()
            if (name.isNotBlank()) {
                runCatching { android.util.Log.d(LIVE_LOG_TAG, "IN toolCall id=$id name=$name") }
                listener.onToolCall(id, name, args)
            }
        }

        val serverContent = root.getAsJsonObject("serverContent") ?: return
        if (serverContent.get("interrupted")?.asBoolean == true) {
            runCatching { android.util.Log.d(LIVE_LOG_TAG, "IN serverContent interrupted=true") }
            listener.onInterrupted()
        }

        serverContent.getAsJsonObject("inputTranscription")
            ?.get("text")?.asString
            ?.takeIf { it.isNotBlank() }
            ?.let { listener.onInputTranscript(it) }

        serverContent.getAsJsonObject("outputTranscription")
            ?.get("text")?.asString
            ?.takeIf { it.isNotBlank() }
            ?.let { listener.onOutputTranscript(it) }

        serverContent.getAsJsonObject("modelTurn")
            ?.getAsJsonArray("parts")
            ?.forEach { partElem ->
                val part = partElem.asJsonObject
                val inline = part.getAsJsonObject("inlineData")
                val data = inline?.get("data")?.asString
                val mime = inline?.get("mimeType")?.asString.orEmpty()
                if (!data.isNullOrBlank() && (mime.contains("pcm", true) || mime.contains("audio", true))) {
                    val bytes = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        runCatching {
                            android.util.Log.d(LIVE_LOG_TAG, "IN serverContent audio chunk bytes=${bytes.size} mime=$mime")
                        }
                        listener.onAudioPcm(bytes)
                    }
                }
            }

        if (serverContent.get("turnComplete")?.asBoolean == true) {
            runCatching { android.util.Log.d(LIVE_LOG_TAG, "IN serverContent turnComplete=true") }
            listener.onTurnComplete()
        }
    }

    private fun sanitizeError(message: String): String {
        val redacted = message.replace(Regex("key=[^&\\s]+"), "key=***")
        return redacted.take(64).lowercase()
    }

    companion object {
        const val ENDPOINT_BASE = GeminiApiDiagnostics.LIVE_WS_ENDPOINT
        const val LIVE_LOG_TAG = "JarvisLive"
        const val DEFAULT_TEMPERATURE = 0.4
        val LIVE_MODEL: String = GeminiApiDiagnostics.LIVE_MODELS.first()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val TEST_TIMEOUT_MS = 10_000L

        /** Builds the setup JSON payload with locked temperature=0.4 and prebuilt voiceName. */
        fun buildSetupPayloadJson(
            voice: VoiceOption,
            systemInstruction: String,
            includeTools: Boolean,
            crowdMode: Boolean = false,
            modelName: String = LIVE_MODEL
        ): JsonObject = JsonObject().apply {
            add("setup", JsonObject().apply {
                addProperty("model", modelName)
                add("generationConfig", JsonObject().apply {
                    addProperty("temperature", DEFAULT_TEMPERATURE)
                    add("responseModalities", JsonArray().apply { add("AUDIO") })
                    add("speechConfig", JsonObject().apply {
                        add("voiceConfig", JsonObject().apply {
                            add("prebuiltVoiceConfig", JsonObject().apply {
                                addProperty("voiceName", voice.voiceName)
                            })
                        })
                    })
                })
                add("systemInstruction", JsonObject().apply {
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", systemInstruction) })
                    })
                })
                add("realtimeInputConfig", JsonObject().apply {
                    add("automaticActivityDetection", JsonObject().apply {
                        addProperty("disabled", false)
                        addProperty("silenceDurationMs", if (crowdMode) 950 else 700)
                    })
                })
                add("inputAudioTranscription", JsonObject())
                add("outputAudioTranscription", JsonObject())
                if (includeTools) {
                    add("tools", ToolDeclarations.buildToolsArray())
                }
            })
        }

        /**
         * Builds the exact camelCase Gemini Live toolResponse JSON payload copying `id` and `name`
         * verbatim and guaranteeing a human-readable `"result"` statusMessage for immediate voice confirmation.
         */
        fun buildToolResponseJson(callId: String, name: String, responseObj: JsonObject): String {
            val statusMessage = when {
                responseObj.has("result") && !responseObj.get("result").isJsonNull ->
                    responseObj.get("result").asString.takeIf { it.isNotBlank() }
                responseObj.has("message") && !responseObj.get("message").isJsonNull ->
                    responseObj.get("message").asString.takeIf { it.isNotBlank() }
                responseObj.has("status") && !responseObj.get("status").isJsonNull ->
                    responseObj.get("status").asString.takeIf { it.isNotBlank() }
                responseObj.has("error") && !responseObj.get("error").isJsonNull ->
                    "error: ${responseObj.get("error").asString}"
                responseObj.get("ok")?.asBoolean == true -> "done"
                else -> "completed"
            } ?: "done"

            val normalizedResponse = responseObj.deepCopy().apply {
                if (!has("result") || get("result").isJsonNull || get("result").asString.isBlank()) {
                    addProperty("result", statusMessage)
                }
            }

            val payload = JsonObject().apply {
                add("toolResponse", JsonObject().apply {
                    add("functionResponses", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("id", callId)
                            addProperty("name", name)
                            add("response", normalizedResponse)
                        })
                    })
                })
            }
            return Gson().toJson(payload)
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        /**
         * Runs a real Gemini REST generateContent check (captures exact HTTP status code and error body)
         * followed by a quick Live WebSocket setup check, returning a specific user-readable result.
         */
        suspend fun testConnectionDetailed(apiKey: String, voice: VoiceOption): ConnectionTestResult {
            val cleanKey = apiKey.trim().replace(Regex("[\\r\\n\\s]+"), "")
            if (cleanKey.isBlank()) {
                return ConnectionTestResult(false, "API key is empty.", GeminiErrorKind.INVALID_KEY)
            }

            // 1. Probe active REST model so we get exact HTTP status codes (400/401/403/404/429/5xx).
            val restCheck = withContext(Dispatchers.IO) {
                val client = GeminiApiDiagnostics.buildRestClient()
                val body = JsonObject().apply {
                    add("contents", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("role", "user")
                            add("parts", JsonArray().apply {
                                add(JsonObject().apply { addProperty("text", "Reply with ok.") })
                            })
                        })
                    })
                }
                var lastErr: GeminiApiError? = null
                for (model in GeminiApiDiagnostics.REST_MODELS) {
                    val req = Request.Builder()
                        .url(GeminiApiDiagnostics.generateContentUrl(model))
                        .header("x-goog-api-key", cleanKey)
                        .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    val (ok, err) = try {
                        client.newCall(req).execute().use { res ->
                            val raw = res.body?.string().orEmpty()
                            if (res.isSuccessful) {
                                GeminiApiDiagnostics.logInfo("test", "REST ok model=$model HTTP=${res.code}")
                                true to null
                            } else {
                                GeminiApiDiagnostics.logHttpError("test", model, res.code, raw)
                                false to GeminiApiDiagnostics.classifyHttpError(res.code, raw, model)
                            }
                        }
                    } catch (e: Throwable) {
                        GeminiApiDiagnostics.logException("test", model, e)
                        false to GeminiApiDiagnostics.classifyThrowable(e, model)
                    }
                    if (ok) return@withContext ConnectionTestResult(true, "Connected ($model)", modelUsed = model, httpStatus = 200)
                    lastErr = err
                    if (err != null && !err.shouldTryFallbackModel) {
                        return@withContext ConnectionTestResult(false, err.userMessage, err.kind, model, err.httpStatus)
                    }
                }
                val finalErr = lastErr ?: GeminiApiError(GeminiErrorKind.UNKNOWN, "Could not reach Gemini API.")
                ConnectionTestResult(false, finalErr.userMessage, finalErr.kind, finalErr.model, finalErr.httpStatus)
            }
            if (!restCheck.ok) return restCheck

            // 2. Verify Live WebSocket setupComplete quickly.
            for (liveModel in GeminiApiDiagnostics.LIVE_MODELS) {
                val deferred = CompletableDeferred<ConnectionTestResult>()
                val client = GeminiLiveClient()
                client.connect(
                    apiKey = cleanKey,
                    voice = voice,
                    systemInstruction = "Respond briefly.",
                    includeTools = false,
                    modelName = liveModel,
                    listener = object : GeminiLiveListener {
                        override fun onSetupComplete() {
                            deferred.complete(ConnectionTestResult(true, "OK — REST (${restCheck.modelUsed}) & Live ($liveModel) ready"))
                        }
                        override fun onAudioPcm(pcm24k: ByteArray) = Unit
                        override fun onInputTranscript(text: String) = Unit
                        override fun onInterrupted() = Unit
                        override fun onTurnComplete() = Unit
                        override fun onToolCall(callId: String, name: String, args: JsonObject) = Unit
                        override fun onGoAway() = Unit
                        override fun onClosed(code: Int, reason: String) {
                            if (!deferred.isCompleted) {
                                deferred.complete(ConnectionTestResult(false, "Live socket closed ($code): $reason", GeminiErrorKind.UNKNOWN, liveModel))
                            }
                        }
                        override fun onError(message: String) {
                            if (!deferred.isCompleted) {
                                deferred.complete(ConnectionTestResult(false, message, GeminiErrorKind.UNKNOWN, liveModel))
                            }
                        }
                    }
                )
                val res = withTimeoutOrNull(TEST_TIMEOUT_MS) { deferred.await() }
                    ?: ConnectionTestResult(false, "Live voice check timed out ($liveModel).", GeminiErrorKind.TIMEOUT, liveModel)
                client.close()
                if (res.ok) return res
            }

            return ConnectionTestResult(
                ok = true,
                message = "REST OK (${restCheck.modelUsed}), Live voice timed out — try starting a voice call."
            )
        }

        /** Backwards-compatible Boolean wrapper. */
        suspend fun testConnection(apiKey: String, voice: VoiceOption): Boolean =
            testConnectionDetailed(apiKey, voice).ok
    }
}
