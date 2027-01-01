package com.jarvis.assistant.planner

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.TreeMap

/** Explicit state machine phases for the closed-loop observe -> decide -> execute -> verify controller. */
enum class LoopState {
    INIT,
    OBSERVING,
    DECIDING,
    EXECUTING,
    VERIFYING,
    WAITING_CONFIRMATION,
    PAUSED_USER_ACTION,
    COMPLETED,
    STOPPED_NO_PROGRESS,
    STOPPED_MAX_STEPS,
    STOPPED_ERROR,
    CANCELLED
}

/** One structured JSON action returned by Gemini for direct UI control (apps & Chrome websites). */
data class LoopUiAction(
    val type: String,
    val x: Float? = null,
    val y: Float? = null,
    val x1: Float? = null,
    val y1: Float? = null,
    val x2: Float? = null,
    val y2: Float? = null,
    val durationMs: Long = 320L,
    val text: String? = null,
    val submit: Boolean = false,
    val packageName: String? = null,
    val url: String? = null
)

sealed interface LoopDecision {
    data class Completed(val summary: String, val thought: String? = null) : LoopDecision
    data class Wait(val thought: String? = null) : LoopDecision
    data class Actions(val actions: List<LoopUiAction>, val thought: String? = null) : LoopDecision
    data class Invalid(val reason: String) : LoopDecision
    data object NotStructured : LoopDecision
}

/**
 * Closed-loop controller state & protocol helpers layered cleanly on top of Jarvis's existing
 * [AgentTaskRunner] tool dispatch without rewriting existing tools or Gemini clients.
 *
 * Guarantees:
 * - Hard step limit (`maxSteps = 25`)
 * - Unchanged screen state counter (`>= 3` consecutive unchanged steps -> stop honestly)
 * - Unhandled tool error retry budget (feed back once, stop if the same error throws again)
 * - Canonical deduplication cache for non-observation tool calls ("do not repeat")
 * - Verbatim Gemini 3+ `thought_signature` preservation and ordered parallel `functionResponses`
 * - Structured JSON loop decision parser (`COMPLETED`, `IN_PROGRESS` + `NONE`, `actions` array)
 */
class MultiStepLoopController(
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val maxUnchangedSteps: Int = DEFAULT_MAX_UNCHANGED_STEPS
) {
    @Volatile var state: LoopState = LoopState.INIT
        private set
    @Volatile var unchangedScreenCount: Int = 0
        private set
    @Volatile var lastScreenSignature: String? = null
        private set

    private val callCache = LinkedHashMap<String, JsonObject>()
    private val unhandledErrorCounts = mutableMapOf<String, Int>()
    private val historySummaries = mutableListOf<String>()
    private val uiActionsOnScreen = mutableSetOf<String>()
    private val failedCallKeys = mutableSetOf<String>()
    private val passedCallKeys = mutableSetOf<String>()
    @Volatile var consecutiveDuplicateCalls: Int = 0
        private set

    fun reset() {
        state = LoopState.INIT
        unchangedScreenCount = 0
        lastScreenSignature = null
        consecutiveDuplicateCalls = 0
        callCache.clear()
        unhandledErrorCounts.clear()
        historySummaries.clear()
        uiActionsOnScreen.clear()
        failedCallKeys.clear()
        passedCallKeys.clear()
    }

    fun transition(newState: LoopState) {
        state = newState
    }

    fun recordHistory(entry: String) {
        historySummaries.add(entry.take(120))
        if (historySummaries.size > 16) historySummaries.removeAt(0)
    }

    fun recentHistory(): List<String> = historySummaries.toList()

    /**
     * Checks whether [screenSignature] changed relative to the previous observation.
     * Returns `true` when the loop should stop due to [maxUnchangedSteps] consecutive no-progress steps.
     */
    fun recordScreenProgress(screenSignature: String): Boolean {
        val prev = lastScreenSignature
        lastScreenSignature = screenSignature
        if (prev != null && screenSignature.isNotBlank() && prev == screenSignature) {
            unchangedScreenCount++
            if (unchangedScreenCount >= maxUnchangedSteps) {
                state = LoopState.STOPPED_NO_PROGRESS
                return true
            }
            return false
        }
        if (prev != null && screenSignature != prev) {
            uiActionsOnScreen.clear()
        }
        unchangedScreenCount = 0
        return false
    }

    /** Tracks a structured UI action executed against the current screen so it is not blindly repeated. */
    fun isRepeatedUiActionOnCurrentScreen(action: LoopUiAction): Boolean {
        if (action.type == "NONE" || action.type == "WAIT") return false
        val sig = lastScreenSignature ?: return false
        if (sig.isBlank()) return false
        val key = "$sig::${canonicalUiActionKey(action)}"
        return key in uiActionsOnScreen
    }

    fun recordUiActionOnCurrentScreen(action: LoopUiAction) {
        if (action.type == "NONE" || action.type == "WAIT") return
        val sig = lastScreenSignature ?: return
        if (sig.isBlank()) return
        uiActionsOnScreen.add("$sig::${canonicalUiActionKey(action)}")
    }

    /** Increments duplicate-call streak; returns true when the loop must stop to prevent repeating forever. */
    fun recordDuplicateCall(threshold: Int = MAX_CONSECUTIVE_DUPLICATES): Boolean {
        consecutiveDuplicateCalls++
        return consecutiveDuplicateCalls >= threshold
    }

    fun clearDuplicateCallStreak() {
        consecutiveDuplicateCalls = 0
    }

    /** Returns a cached duplicate-call response with "do not repeat" guidance when applicable. */
    fun checkDuplicateCall(toolName: String, args: JsonObject): JsonObject? {
        if (toolName in NON_CACHEABLE_TOOLS) return null
        val key = canonicalCallKey(toolName, args)
        val cached = callCache[key] ?: return null
        val alreadyPassed = key in passedCallKeys
        val alreadyFailed = key in failedCallKeys
        return cached.deepCopy().apply {
            addProperty("duplicate_call_cached", true)
            addProperty(
                "notice",
                when {
                    alreadyPassed ->
                        "Do not repeat this call: it already PASSED. Think: is the user's goal now done? If yes, call task_done(summary) right now. Otherwise choose a DIFFERENT next step."
                    alreadyFailed ->
                        "Do not repeat this call: it already FAILED. Think why it failed and try ONE genuinely different safe approach or stop honestly with task_done."
                    else ->
                        "This exact tool call with identical parameters already ran. Do not repeat it; check the current screen state and pick the next step or finish."
                }
            )
        }
    }

    /** Saves a successful or failed tool call result for future deduplication and pass/fail awareness. */
    fun cacheToolResult(toolName: String, args: JsonObject, result: JsonObject) {
        if (toolName in NON_CACHEABLE_TOOLS) return
        val key = canonicalCallKey(toolName, args)
        callCache[key] = result.deepCopy()
        val ok = result.get("ok")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true
        if (ok) {
            passedCallKeys.add(key)
            failedCallKeys.remove(key)
        } else {
            failedCallKeys.add(key)
        }
    }

    /**
     * Tracks unhandled tool exceptions per tool: first failure is fed back to Gemini once;
     * returning `true` indicates the same error occurred again and the loop must stop.
     */
    fun recordUnhandledToolError(toolName: String): Boolean {
        val count = (unhandledErrorCounts[toolName] ?: 0) + 1
        unhandledErrorCounts[toolName] = count
        if (count >= 2) {
            state = LoopState.STOPPED_ERROR
            return true
        }
        return false
    }

    fun clearUnhandledToolError(toolName: String) {
        unhandledErrorCounts.remove(toolName)
    }

    fun shouldStopMaxSteps(stepCount: Int): Boolean {
        if (stepCount >= maxSteps) {
            state = LoopState.STOPPED_MAX_STEPS
            return true
        }
        return false
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 25
        const val DEFAULT_MAX_UNCHANGED_STEPS = 3

        /** Tools whose output depends on changing live state and should not be deduplicated. */
        val NON_CACHEABLE_TOOLS = setOf(
            "inspect_screen",
            "read_screen",
            "wait",
            "tap",
            "find_and_tap",
            "long_press",
            "scroll",
            "swipe",
            "press_key",
            "set_plan",
            "ask_user",
            "task_done",
            "get_device_status",
            "get_clipboard",
            "read_notifications"
        )

        /** Exact center coordinates from Accessibility bounds [left, top, right, bottom]. */
        fun boundsCenter(left: Int, top: Int, right: Int, bottom: Int): Pair<Float, Float> =
            ((left + right) / 2f) to ((top + bottom) / 2f)

        /** Deterministic key for tool deduplication regardless of JSON key ordering. */
        fun canonicalCallKey(toolName: String, args: JsonObject): String =
            "$toolName:${canonicalizeJson(args)}"

        private fun canonicalizeJson(el: JsonElement): String = when {
            el.isJsonObject -> {
                val sorted = TreeMap<String, String>()
                el.asJsonObject.entrySet().forEach { (k, v) -> sorted[k] = canonicalizeJson(v) }
                sorted.entries.joinToString(",", "{", "}") { "${it.key}:${it.value}" }
            }
            el.isJsonArray -> el.asJsonArray.joinToString(",", "[", "]") { canonicalizeJson(it) }
            else -> el.toString()
        }

        /**
         * Preserves ALL model response parts verbatim — critically retaining Gemini 3+
         * `thought_signature` / `thoughtSignature` fields on `functionCall` parts
         * (first call for parallel batches, every call for sequential turns).
         */
        fun preserveModelParts(parts: JsonArray): JsonArray = JsonArray().apply {
            parts.forEach { el -> add(el.deepCopy()) }
        }

        /** Checks whether a Gemini model `parts` array contains any `thought_signature` field. */
        fun hasThoughtSignature(parts: JsonArray): Boolean = parts.any { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@any false
            obj.has("thought_signature") || obj.has("thoughtSignature")
        }

        /**
         * Packs all parallel `functionResponse` parts into a single `user` Content object
         * strictly preserving the exact order of the original `functionCalls`.
         */
        fun buildParallelFunctionResponsesContent(
            calls: List<JsonObject>,
            results: List<JsonObject>
        ): JsonObject {
            val responseParts = JsonArray()
            val count = minOf(calls.size, results.size)
            for (i in 0 until count) {
                val call = calls[i]
                val name = call.get("name")?.asString?.trim().orEmpty()
                val callId = call.get("id")?.asString?.trim()?.takeIf { it.isNotEmpty() }
                responseParts.add(JsonObject().apply {
                    add("functionResponse", JsonObject().apply {
                        if (callId != null) addProperty("id", callId)
                        addProperty("name", name)
                        add("response", results[i])
                    })
                })
            }
            return JsonObject().apply {
                addProperty("role", "user")
                add("parts", responseParts)
            }
        }

        /**
         * Builds a compact prompt block feeding the current screen state + Chrome guidance
         * safely wrapped inside untrusted boundaries.
         */
        fun formatLoopScreenObservation(
            screenState: CompactScreenState?,
            screenChanged: Boolean? = null,
            recentHistory: List<String> = emptyList(),
            reflection: String? = null
        ): String = buildString {
            if (screenState != null) {
                append("CURRENT_SCREEN_STATE")
                if (screenChanged != null) append(" (screen_changed=").append(screenChanged).append(')')
                append(":\n")
                append(screenState.formatUntrustedPromptBlock())
                if (screenState.isChrome) {
                    append("\nCHROME_BROWSER_HINT: Foreground app is Chrome. Use open_url(url, explicit_user_request=true) or tap the url_bar and SET_TEXT/type_text with submit=true to navigate websites. Use CLICK(x,y) on web buttons/links, SET_TEXT on web search/form inputs, and SWIPE to scroll pages. Never touch payment, bank, crypto, OTP, or CAPTCHA pages.")
                }
            }
            if (!reflection.isNullOrBlank()) {
                append('\n').append(reflection)
            }
            if (recentHistory.isNotEmpty()) {
                append("\nRECENT_ACTIONS: ").append(recentHistory.takeLast(8).joinToString(" -> "))
            }
        }

        const val MAX_ACTION_RETRIES = 1
        const val MAX_PLAN_STEPS = 12
        const val MAX_CONSECUTIVE_DUPLICATES = 2

        /** Irreversible actions that must NEVER be auto-retried or repeated on failure/timeout. */
        val IRREVERSIBLE_NO_RETRY_TOOLS = setOf(
            "send_whatsapp_message",
            "send_sms",
            "call_contact",
            "delete_note",
            "delete_routine",
            "forget_memory",
            "share_text",
            "draft_email",
            "download_file",
            "scopedSoftwareDownload"
        )

        private val COMPLEX_GOAL_REGEX = Regex(
            "(\\band\\b|\\bthen\\b|\\bafter\\b|\\bbefore\\b|\\balso\\b|\\bcompare\\b|\\bbook\\b|\\border\\b|\\bbuy\\b|\\bpay\\b|\\bfill\\b|\\bschedule\\b|\\bresearch\\b|\\bchrome\\b|\\bwebsite\\b|\\baur\\b|\\bphir\\b|\\btab\\b|आणि|त्यानंतर|नंतर|मग|आधी|और|फिर|बाद)",
            RegexOption.IGNORE_CASE
        )

        /**
         * Classifies whether a goal needs the stronger thinking planner model for its initial plan
         * (`turn == 0`), keeping simple single-step commands on the fastest model.
         */
        fun isComplexGoal(goal: String): Boolean {
            val clean = goal.trim()
            if (clean.isEmpty()) return false
            val wordCount = clean.split(Regex("\\s+")).count { it.isNotBlank() }
            if (wordCount >= 11) return true
            if (clean.contains(',') || clean.contains(';')) return true
            return COMPLEX_GOAL_REGEX.containsMatchIn(clean)
        }

        /** Native device/data tools that do not necessarily change the visible screen hierarchy. */
        val NON_UI_NATIVE_TOOLS = setOf(
            "set_alarm", "set_timer", "create_note", "list_notes", "delete_note",
            "calculate", "get_device_status", "answer_with_search",
            "set_volume", "set_brightness", "set_dnd", "set_flashlight",
            "set_clipboard", "get_clipboard", "share_text",
            "save_memory", "recall_memories", "forget_memory",
            "save_routine", "list_routines", "delete_routine",
            "read_notifications", "draft_email", "create_calendar_event",
            "download_file", "list_music_apps", "set_music_app", "list_installed_apps",
            "media_control"
        )

        /** Only truly transient UI errors should auto-retry without going back to the planner to think. */
        val TRANSIENT_RETRYABLE_ERRORS = setOf(
            "timeout", "screen_busy", "stale_screen", "transient_error", "loading"
        )

        fun shouldAutoRetryActionError(errorCode: String?): Boolean =
            errorCode != null && errorCode.lowercase() in TRANSIENT_RETRYABLE_ERRORS

        fun canonicalUiActionKey(action: LoopUiAction): String = when (action.type) {
            "CLICK", "TAP" -> "${action.type}:${action.x?.toInt()},${action.y?.toInt()}"
            "SWIPE" -> "SWIPE:${action.x1?.toInt()},${action.y1?.toInt()}->${action.x2?.toInt()},${action.y2?.toInt()}"
            "SET_TEXT" -> "SET_TEXT:${action.x?.toInt() ?: -1},${action.y?.toInt() ?: -1}:${action.text?.trim()?.lowercase().orEmpty()}"
            "OPEN_APP" -> "OPEN_APP:${action.packageName?.trim()?.lowercase().orEmpty()}"
            "OPEN_URL" -> "OPEN_URL:${action.url?.trim().orEmpty()}"
            else -> action.type
        }

        /**
         * Forces the planner to think about the outcome of the previous action before acting again,
         * preventing blind repeated attempts on both PASS and FAIL.
         */
        fun buildOutcomeReflectionBlock(
            actionLabel: String,
            ok: Boolean,
            errorCode: String? = null,
            detail: String? = null,
            isUiTool: Boolean = true,
            screenChanged: Boolean? = null
        ): String = when {
            ok && !isUiTool ->
                "OUTCOME_CHECK [$actionLabel -> PASSED]: Do NOT repeat this tool. Think: is the user's overall goal now satisfied? If YES, call task_done(summary) or return {\"status\":\"COMPLETED\",\"thought\":\"...\",\"summary\":\"...\"} immediately. Otherwise do ONLY the next remaining step."
            ok && screenChanged == false ->
                "OUTCOME_CHECK [$actionLabel -> PASSED BUT SCREEN UNCHANGED]: The action reported ok=true, but the screen did not change. Do NOT blindly repeat the same tap/action. Think WHY nothing changed (already selected, wrong target, loading, or overlay) and pick ONE different safe action, wait, or stop honestly."
            ok ->
                "OUTCOME_CHECK [$actionLabel -> PASSED & SCREEN CHANGED]: Think: does the NEW screen satisfy the user's goal? If YES, finish immediately with task_done or COMPLETED — do NOT repeat this action."
            else ->
                "OUTCOME_CHECK [$actionLabel -> FAILED (error=${errorCode ?: "failed"}, reason=${detail?.take(100) ?: "unknown"})]: Do NOT repeat the exact same action or arguments. Think briefly: (1) why did it fail? (2) is there ONE genuinely different safe alternative? If NO safe alternative exists, stop honestly with task_done explaining what failed and why."
        }

        val ALLOWED_ACTION_TYPES = setOf(
            "NONE", "WAIT", "CLICK", "TAP", "SWIPE", "SET_TEXT",
            "BACK", "HOME", "RECENTS", "OPEN_APP", "OPEN_URL"
        )

        /** Strictly validates a planner `set_plan` steps array (1..12 non-blank strings). */
        fun validatePlanSteps(rawSteps: JsonArray?): Result<List<String>> {
            if (rawSteps == null || rawSteps.size() == 0) {
                return Result.failure(IllegalArgumentException("Plan steps array is empty or missing."))
            }
            if (rawSteps.size() > MAX_PLAN_STEPS) {
                return Result.failure(IllegalArgumentException("Plan exceeds maximum of $MAX_PLAN_STEPS steps."))
            }
            val cleaned = mutableListOf<String>()
            rawSteps.forEachIndexed { idx, el ->
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) {
                    return Result.failure(IllegalArgumentException("Plan step #${idx + 1} must be a string."))
                }
                val s = el.asString.trim()
                if (s.isEmpty()) {
                    return Result.failure(IllegalArgumentException("Plan step #${idx + 1} is blank."))
                }
                cleaned.add(s.take(80))
            }
            return Result.success(cleaned)
        }

        /** Validates one structured UI action against strict type, coordinate, text, and URL rules. */
        fun validateAction(action: LoopUiAction): String? {
            if (action.type !in ALLOWED_ACTION_TYPES) {
                return "Unsupported action type '${action.type}'."
            }
            fun invalidCoord(v: Float?, name: String): Boolean =
                v == null || !v.isFinite() || v < 0f || v > 10_000f
            return when (action.type) {
                "NONE", "WAIT", "BACK", "HOME", "RECENTS" -> null
                "CLICK", "TAP" -> {
                    if (invalidCoord(action.x, "x") || invalidCoord(action.y, "y")) {
                        "${action.type} requires finite non-negative x and y coordinates."
                    } else null
                }
                "SWIPE" -> {
                    when {
                        invalidCoord(action.x1, "x1") || invalidCoord(action.y1, "y1") ||
                            invalidCoord(action.x2, "x2") || invalidCoord(action.y2, "y2") ->
                            "SWIPE requires finite non-negative x1, y1, x2, y2 coordinates."
                        action.durationMs !in 50L..3_000L ->
                            "SWIPE duration_ms must be between 50 and 3000."
                        else -> null
                    }
                }
                "SET_TEXT" -> {
                    when {
                        action.text.isNullOrBlank() -> "SET_TEXT requires non-blank text."
                        action.x != null && (!action.x.isFinite() || action.x < 0f) -> "SET_TEXT x must be finite >= 0."
                        action.y != null && (!action.y.isFinite() || action.y < 0f) -> "SET_TEXT y must be finite >= 0."
                        else -> null
                    }
                }
                "OPEN_APP" -> {
                    if (action.packageName.isNullOrBlank()) "OPEN_APP requires non-blank packageName." else null
                }
                "OPEN_URL" -> {
                    val url = action.url?.trim().orEmpty()
                    val schemeOk = url.startsWith("https://", ignoreCase = true) ||
                        url.startsWith("http://", ignoreCase = true)
                    if (!schemeOk || url.contains(' ')) {
                        "OPEN_URL requires a valid http:// or https:// URL."
                    } else null
                }
                else -> "Unsupported action type '${action.type}'."
            }
        }

        /**
         * Strictly parses Gemini's JSON loop output:
         * - `{"status": "COMPLETED", "thought": "...", "summary": "..."}`
         * - `{"status": "IN_PROGRESS", "thought": "...", "action": "NONE"}`
         * - `{"status": "IN_PROGRESS", "thought": "...", "actions": [{"type": "CLICK", "x": 540, "y": 1200}, ...]}`
         * Returns [LoopDecision.Invalid] for malformed JSON or schema violations so the runner
         * NEVER falsely treats invalid output as completed.
         */
        fun parseLoopDecision(rawText: String): LoopDecision {
            val cleaned = rawText
                .trim()
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            if (cleaned.isEmpty()) return LoopDecision.Invalid("Empty planner response.")
            if (!cleaned.startsWith("{") && !cleaned.startsWith("[")) {
                return LoopDecision.NotStructured
            }
            val obj = runCatching {
                val parsed = JsonParser.parseString(cleaned)
                if (parsed.isJsonObject) parsed.asJsonObject else null
            }.getOrNull()
                ?: return LoopDecision.Invalid("Malformed JSON object.")
            val status = obj.get("status")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.trim()?.uppercase()
                ?: return LoopDecision.Invalid("Missing string 'status' field.")
            val thought = obj.get("thought")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.trim()?.takeIf { it.isNotEmpty() }?.take(220)

            if (status == "COMPLETED") {
                val summary = obj.get("summary")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                return LoopDecision.Completed(summary = summary, thought = thought)
            }
            if (status != "IN_PROGRESS") {
                return LoopDecision.Invalid("Unknown status '$status'. Use IN_PROGRESS or COMPLETED.")
            }
            val singleAction = obj.get("action")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.trim()?.uppercase()
            if (singleAction == "NONE" || singleAction == "WAIT") {
                return LoopDecision.Wait(thought = thought)
            }

            val arr = obj.get("actions")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: return LoopDecision.Invalid("IN_PROGRESS requires an 'actions' array or action='NONE'.")
            if (arr.size() == 0) {
                return LoopDecision.Invalid("'actions' array cannot be empty.")
            }
            val parsed = mutableListOf<LoopUiAction>()
            arr.forEachIndexed { idx, el ->
                val a = el.takeIf { it.isJsonObject }?.asJsonObject
                    ?: return LoopDecision.Invalid("actions[$idx] must be a JSON object.")
                val type = a.get("type")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
                    ?: return LoopDecision.Invalid("actions[$idx] missing string 'type'.")
                val action = try {
                    LoopUiAction(
                        type = type,
                        x = a.get("x")?.takeIf { !it.isJsonNull }?.asFloat,
                        y = a.get("y")?.takeIf { !it.isJsonNull }?.asFloat,
                        x1 = a.get("x1")?.takeIf { !it.isJsonNull }?.asFloat,
                        y1 = a.get("y1")?.takeIf { !it.isJsonNull }?.asFloat,
                        x2 = a.get("x2")?.takeIf { !it.isJsonNull }?.asFloat,
                        y2 = a.get("y2")?.takeIf { !it.isJsonNull }?.asFloat,
                        durationMs = a.get("duration_ms")?.takeIf { !it.isJsonNull }?.asLong ?: 320L,
                        text = a.get("text")?.takeIf { !it.isJsonNull }?.asString,
                        submit = a.get("submit")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                        packageName = a.get("packageName")?.takeIf { !it.isJsonNull }?.asString
                            ?: a.get("package_name")?.takeIf { !it.isJsonNull }?.asString,
                        url = a.get("url")?.takeIf { !it.isJsonNull }?.asString
                    )
                } catch (_: Throwable) {
                    return LoopDecision.Invalid("actions[$idx] contains an invalid field type.")
                }
                val err = validateAction(action)
                if (err != null) return LoopDecision.Invalid("actions[$idx]: $err")
                parsed.add(action)
            }
            return LoopDecision.Actions(actions = parsed, thought = thought)
        }
    }
}
