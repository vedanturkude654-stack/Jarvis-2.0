package com.jarvis.assistant.live

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.VoiceOption
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.URLEncoder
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
        listener: GeminiLiveListener
    ) {
        close()
        val encodedKey = URLEncoder.encode(apiKey.trim(), Charsets.UTF_8.name())
        val url = "$ENDPOINT_BASE?key=$encodedKey"
        val request = Request.Builder().url(url).build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = buildSetupPayload(voice, systemInstruction, includeTools, crowdMode)
                webSocket.send(gson.toJson(setup))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleJsonMessage(text, listener)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleJsonMessage(bytes.utf8(), listener)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                listener.onClosed(code, reason.ifBlank { "closed" })
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                listener.onClosed(code, reason.ifBlank { "closed" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code
                val msg = when {
                    status != null -> "http $status"
                    !t.message.isNullOrBlank() -> sanitizeError(t.message!!)
                    else -> "connection failed"
                }
                listener.onError(msg)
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
        val payload = JsonObject().apply {
            add("toolResponse", JsonObject().apply {
                add("functionResponses", JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("id", callId)
                        addProperty("name", name)
                        add("response", responseObj)
                    })
                })
            })
        }
        return ws.send(gson.toJson(payload))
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
        crowdMode: Boolean
    ): JsonObject = JsonObject().apply {
        add("setup", JsonObject().apply {
            addProperty("model", LIVE_MODEL)
            add("generationConfig", JsonObject().apply {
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

    private fun handleJsonMessage(raw: String, listener: GeminiLiveListener) {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return

        if (root.has("setupComplete")) {
            listener.onSetupComplete()
            return
        }

        if (root.has("goAway")) {
            listener.onGoAway()
        }

        root.getAsJsonObject("toolCall")?.getAsJsonArray("functionCalls")?.forEach { elem ->
            val call = elem.asJsonObject
            val id = call.get("id")?.asString.orEmpty()
            val name = call.get("name")?.asString.orEmpty()
            val args = call.getAsJsonObject("args") ?: JsonObject()
            if (name.isNotBlank()) {
                listener.onToolCall(id, name, args)
            }
        }

        val serverContent = root.getAsJsonObject("serverContent") ?: return
        if (serverContent.get("interrupted")?.asBoolean == true) {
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
                        listener.onAudioPcm(bytes)
                    }
                }
            }

        if (serverContent.get("turnComplete")?.asBoolean == true) {
            listener.onTurnComplete()
        }
    }

    private fun sanitizeError(message: String): String {
        val redacted = message.replace(Regex("key=[^&\\s]+"), "key=***")
        return redacted.take(64).lowercase()
    }

    companion object {
        const val ENDPOINT_BASE =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val LIVE_MODEL = "models/gemini-3.1-flash-live-preview"
        private const val TEST_TIMEOUT_MS = 9_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        /** Opens a short-lived WebSocket, waits up to 9s for setupComplete, then closes cleanly. */
        suspend fun testConnection(apiKey: String, voice: VoiceOption): Boolean {
            if (apiKey.isBlank()) return false
            val result = CompletableDeferred<Boolean>()
            val client = GeminiLiveClient()
            client.connect(
                apiKey = apiKey,
                voice = voice,
                systemInstruction = "Respond briefly.",
                includeTools = false,
                listener = object : GeminiLiveListener {
                    override fun onSetupComplete() { result.complete(true) }
                    override fun onAudioPcm(pcm24k: ByteArray) = Unit
                    override fun onInputTranscript(text: String) = Unit
                    override fun onInterrupted() = Unit
                    override fun onTurnComplete() = Unit
                    override fun onToolCall(callId: String, name: String, args: JsonObject) = Unit
                    override fun onGoAway() = Unit
                    override fun onClosed(code: Int, reason: String) {
                        if (!result.isCompleted) result.complete(false)
                    }
                    override fun onError(message: String) {
                        if (!result.isCompleted) result.complete(false)
                    }
                }
            )
            val ok = withTimeoutOrNull(TEST_TIMEOUT_MS) { result.await() } ?: false
            client.close()
            return ok
        }
    }
}
