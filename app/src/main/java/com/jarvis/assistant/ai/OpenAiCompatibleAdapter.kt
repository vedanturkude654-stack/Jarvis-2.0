package com.jarvis.assistant.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Adapter for OpenAI-compatible providers (Groq, Gemini OpenAI endpoint, OpenRouter, OpenAI,
 * APInex, and any Custom OpenAI-compatible base URL).
 * Uses `POST {baseUrl}/chat/completions` and `GET {baseUrl}/models` with `Authorization: Bearer <key>`.
 */
class OpenAiCompatibleAdapter(
    private val httpClient: OkHttpClient = defaultClient()
) : AiProviderAdapter {

    override val formatId: String = "openai_compatible"
    @Volatile private var activeCall: okhttp3.Call? = null

    override fun cancelActiveRequest() {
        runCatching { activeCall?.cancel() }
        activeCall = null
    }

    override suspend fun chatCompletions(
        config: AiProviderConfig,
        messages: List<AiChatMessage>,
        tools: List<AiToolDefinition>
    ): AiChatResult = withContext(Dispatchers.IO) {
        val baseUrl = AiProviderErrorClassifier.normalizeBaseUrl(config.baseUrl)
        val apiKey = AiProviderErrorClassifier.sanitizeKey(config.apiKey)
        val model = config.model.trim()
        val providerName = config.provider.displayName

        if (!AiProviderErrorClassifier.isValidHttpUrl(baseUrl)) {
            return@withContext AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.NOT_FOUND, "Invalid base URL for $providerName. Start with https://")
            )
        }
        if (config.provider.requiresApiKey && apiKey.isBlank()) {
            return@withContext AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.INVALID_KEY, "Add an API key for $providerName in AI Provider settings.")
            )
        }
        if (model.isBlank()) {
            return@withContext AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.NOT_FOUND, "Select or type a model ID for $providerName.")
            )
        }

        val payload = JsonObject().apply {
            addProperty("model", model)
            add("messages", buildMessagesJson(messages))
            if (tools.isNotEmpty()) {
                add("tools", buildToolsJson(tools))
                addProperty("tool_choice", "auto")
            }
        }

        val url = "$baseUrl/chat/completions"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val startMs = System.currentTimeMillis()
        val call = httpClient.newCall(reqBuilder.build())
        activeCall = call
        try {
            call.execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val latency = System.currentTimeMillis() - startMs
                if (!res.isSuccessful) {
                    AiProviderErrorClassifier.logHttpError("chat", providerName, res.code, raw)
                    return@withContext AiChatResult(
                        ok = false,
                        error = AiProviderErrorClassifier.classifyHttp(res.code, raw, providerName, model),
                        latencyMs = latency
                    )
                }
                parseChatCompletion(raw, providerName, latency)
            }
        } catch (err: Throwable) {
            AiProviderErrorClassifier.logException("chat", providerName, err)
            AiChatResult(
                ok = false,
                error = AiProviderErrorClassifier.classifyThrowable(err, providerName),
                latencyMs = System.currentTimeMillis() - startMs
            )
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    override suspend fun listModels(config: AiProviderConfig): AiModelsResult =
        withContext(Dispatchers.IO) {
            val baseUrl = AiProviderErrorClassifier.normalizeBaseUrl(config.baseUrl)
            val apiKey = AiProviderErrorClassifier.sanitizeKey(config.apiKey)
            val providerName = config.provider.displayName

            if (!AiProviderErrorClassifier.isValidHttpUrl(baseUrl)) {
                return@withContext AiModelsResult(
                    ok = false,
                    error = AiProviderError(AiErrorKind.NOT_FOUND, "Invalid base URL. Start with https://")
                )
            }
            if (config.provider.requiresApiKey && apiKey.isBlank()) {
                return@withContext AiModelsResult(
                    ok = false,
                    error = AiProviderError(AiErrorKind.INVALID_KEY, "Enter your API key first to load models.")
                )
            }

            val reqBuilder = Request.Builder()
                .url("$baseUrl/models")
                .get()
            if (apiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        AiProviderErrorClassifier.logHttpError("models", providerName, res.code, raw)
                        return@withContext AiModelsResult(
                            ok = false,
                            error = AiProviderErrorClassifier.classifyHttp(res.code, raw, providerName)
                        )
                    }
                    val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
                    val ids = root?.getAsJsonArray("data")
                        ?.mapNotNull { el ->
                            runCatching { el.asJsonObject.get("id")?.asString?.trim() }.getOrNull()
                        }
                        ?.filter { it.isNotBlank() }
                        ?.distinct()
                        ?.sorted()
                        .orEmpty()
                    if (ids.isEmpty()) {
                        AiModelsResult(
                            ok = false,
                            error = AiProviderError(AiErrorKind.EMPTY_RESPONSE, "No models returned by $providerName. Type a model ID manually.")
                        )
                    } else {
                        AiProviderErrorClassifier.logInfo("models", "$providerName loaded ${ids.size} models")
                        AiModelsResult(ok = true, models = ids)
                    }
                }
            } catch (err: Throwable) {
                AiProviderErrorClassifier.logException("models", providerName, err)
                AiModelsResult(
                    ok = false,
                    error = AiProviderErrorClassifier.classifyThrowable(err, providerName)
                )
            }
        }

    override suspend fun testConnection(config: AiProviderConfig): AiConnectionTestResult {
        val result = chatCompletions(
            config = config,
            messages = listOf(AiChatMessage(role = "user", content = "Reply with OK."))
        )
        return if (result.ok) {
            AiConnectionTestResult(
                ok = true,
                message = "Connected to ${config.provider.displayName} (${config.model.trim()}) in ${result.latencyMs}ms",
                latencyMs = result.latencyMs
            )
        } else {
            val err = result.error ?: AiProviderError(AiErrorKind.UNKNOWN, "Connection failed.")
            AiConnectionTestResult(
                ok = false,
                message = err.userMessage,
                error = err,
                latencyMs = result.latencyMs
            )
        }
    }

    private fun buildMessagesJson(messages: List<AiChatMessage>): JsonArray = JsonArray().apply {
        messages.forEach { msg ->
            add(JsonObject().apply {
                addProperty("role", msg.role)
                if (msg.content != null) {
                    addProperty("content", msg.content)
                } else if (msg.toolCalls.isEmpty()) {
                    addProperty("content", "")
                }
                if (msg.toolCalls.isNotEmpty()) {
                    add("tool_calls", JsonArray().apply {
                        msg.toolCalls.forEach { tc ->
                            add(JsonObject().apply {
                                addProperty("id", tc.id)
                                addProperty("type", "function")
                                add("function", JsonObject().apply {
                                    addProperty("name", tc.name)
                                    addProperty("arguments", tc.argumentsJson.ifBlank { "{}" })
                                })
                            })
                        }
                    })
                }
                if (!msg.toolCallId.isNullOrBlank()) {
                    addProperty("tool_call_id", msg.toolCallId)
                }
                if (!msg.name.isNullOrBlank() && msg.role == "tool") {
                    addProperty("name", msg.name)
                }
            })
        }
    }

    private fun buildToolsJson(tools: List<AiToolDefinition>): JsonArray = JsonArray().apply {
        tools.forEach { tool ->
            add(JsonObject().apply {
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", tool.name)
                    addProperty("description", tool.description)
                    if (tool.parameters != null && tool.parameters.size() > 0) {
                        add("parameters", tool.parameters)
                    } else {
                        add("parameters", JsonObject().apply {
                            addProperty("type", "object")
                            add("properties", JsonObject())
                        })
                    }
                })
            })
        }
    }

    private fun parseChatCompletion(raw: String, providerName: String, latencyMs: Long): AiChatResult {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            ?: return AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.EMPTY_RESPONSE, "Invalid JSON response from $providerName."),
                latencyMs = latencyMs
            )

        val messageObj = root.getAsJsonArray("choices")
            ?.firstOrNull()
            ?.asJsonObject
            ?.getAsJsonObject("message")
            ?: return AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.EMPTY_RESPONSE, "$providerName returned no completion choices."),
                latencyMs = latencyMs
            )

        val content = messageObj.get("content")?.takeIf { !it.isJsonNull }?.let { el ->
            if (el.isJsonPrimitive) el.asString.trim() else ""
        }?.takeIf { it.isNotEmpty() }

        val rawToolCalls = messageObj.getAsJsonArray("tool_calls")
        val parsedCalls = rawToolCalls?.mapNotNull { el ->
            runCatching {
                val obj = el.asJsonObject
                val id = obj.get("id")?.asString?.trim().orEmpty().ifBlank { "call_${System.nanoTime()}" }
                val fn = obj.getAsJsonObject("function") ?: return@runCatching null
                val name = fn.get("name")?.asString?.trim().orEmpty()
                if (name.isBlank()) return@runCatching null
                val argsStr = fn.get("arguments")?.let { argEl ->
                    if (argEl.isJsonPrimitive) argEl.asString else argEl.toString()
                }.orEmpty().ifBlank { "{}" }
                AiToolCall(id = id, name = name, argumentsJson = argsStr)
            }.getOrNull()
        }.orEmpty()

        if (content.isNullOrBlank() && parsedCalls.isEmpty()) {
            return AiChatResult(
                ok = false,
                error = AiProviderError(AiErrorKind.EMPTY_RESPONSE, "$providerName returned an empty message."),
                latencyMs = latencyMs
            )
        }

        return AiChatResult(
            ok = true,
            text = content,
            toolCalls = parsedCalls,
            rawAssistantToolCallsJson = rawToolCalls,
            latencyMs = latencyMs
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
