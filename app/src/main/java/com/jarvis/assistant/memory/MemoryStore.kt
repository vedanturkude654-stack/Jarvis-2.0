package com.jarvis.assistant.memory

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.jarvis.assistant.service.ServiceLogBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Encrypted on-device memory store that learns from past conversations, deduplicates updates,
 * blocks sensitive secrets, and injects relevant context into every Jarvis voice session.
 */
class MemoryStore(
    context: Context,
    private val onNameLearned: (String) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val gson = Gson()
    private val securePrefs: SharedPreferences = createEncryptedPrefs(appContext)
    private val plainPrefs: SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)

    private val _learningEnabled = MutableStateFlow(
        plainPrefs.getBoolean(KEY_LEARNING_ENABLED, true)
    )
    val learningEnabled: StateFlow<Boolean> = _learningEnabled.asStateFlow()

    private val _memories = MutableStateFlow(loadMemories())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private val _recentTurns = MutableStateFlow(loadTurns())
    val recentTurns: StateFlow<List<ConversationTurn>> = _recentTurns.asStateFlow()

    fun setLearningEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_LEARNING_ENABLED, enabled).apply()
        _learningEnabled.value = enabled
        ServiceLogBuffer.log("memory", "auto-learning=${if (enabled) "on" else "off"}")
    }

    /** Adds a new memory or updates an existing entry matching category + normalized key. */
    @Synchronized
    fun remember(
        category: MemoryCategory,
        key: String,
        value: String,
        source: String = "auto"
    ): Boolean {
        val cleanKey = key.trim().replace(Regex("\\s+"), " ").take(48)
        val cleanVal = value.trim().replace(Regex("\\s+"), " ").take(200)
        if (cleanKey.isBlank() || cleanVal.isBlank()) return false
        if (isSensitiveContent(cleanKey) || isSensitiveContent(cleanVal)) {
            ServiceLogBuffer.log("memory", "blocked sensitive content from saving")
            return false
        }

        val now = System.currentTimeMillis()
        val existingIdx = _memories.value.indexOfFirst {
            it.category == category && it.key.equals(cleanKey, ignoreCase = true)
        }
        val updated = _memories.value.toMutableList()
        if (existingIdx >= 0) {
            val prev = updated[existingIdx]
            updated[existingIdx] = prev.copy(
                key = cleanKey,
                value = cleanVal,
                source = if (source == "manual") "manual" else prev.source,
                updatedAtMs = now
            )
        } else {
            updated.add(
                0,
                MemoryItem(
                    id = UUID.randomUUID().toString(),
                    category = category,
                    key = cleanKey,
                    value = cleanVal,
                    source = source,
                    updatedAtMs = now
                )
            )
        }
        val bounded = updated.sortedByDescending { it.updatedAtMs }.take(MAX_MEMORIES)
        _memories.value = bounded
        persistMemories(bounded)
        if (category == MemoryCategory.FACT && cleanKey.equals("name", ignoreCase = true)) {
            onNameLearned(cleanVal)
        }
        ServiceLogBuffer.log("memory", "saved ${category.id}: $cleanKey")
        return true
    }

    @Synchronized
    fun updateMemory(id: String, category: MemoryCategory, key: String, value: String): Boolean {
        val cleanKey = key.trim().replace(Regex("\\s+"), " ").take(48)
        val cleanVal = value.trim().replace(Regex("\\s+"), " ").take(200)
        if (cleanKey.isBlank() || cleanVal.isBlank()) return false
        if (isSensitiveContent(cleanKey) || isSensitiveContent(cleanVal)) return false
        val idx = _memories.value.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val updated = _memories.value.toMutableList()
        updated[idx] = updated[idx].copy(
            category = category,
            key = cleanKey,
            value = cleanVal,
            source = "manual",
            updatedAtMs = System.currentTimeMillis()
        )
        val sorted = updated.sortedByDescending { it.updatedAtMs }
        _memories.value = sorted
        persistMemories(sorted)
        if (category == MemoryCategory.FACT && cleanKey.equals("name", ignoreCase = true)) {
            onNameLearned(cleanVal)
        }
        return true
    }

    @Synchronized
    fun deleteMemory(id: String) {
        val updated = _memories.value.filterNot { it.id == id }
        _memories.value = updated
        persistMemories(updated)
    }

    @Synchronized
    fun forgetByKey(rawQuery: String): Int {
        val needle = rawQuery.trim().lowercase()
        if (needle.isBlank()) return 0
        val before = _memories.value.size
        val remaining = _memories.value.filterNot {
            it.key.lowercase().contains(needle) || it.value.lowercase().contains(needle)
        }
        val removed = before - remaining.size
        if (removed > 0) {
            _memories.value = remaining
            persistMemories(remaining)
            ServiceLogBuffer.log("memory", "forgot $removed item(s) matching \"$needle\"")
        }
        return removed
    }

    @Synchronized
    fun clearMemories() {
        _memories.value = emptyList()
        securePrefs.edit().remove(KEY_MEMORIES).apply()
        ServiceLogBuffer.log("memory", "cleared all memories")
    }

    fun recall(query: String, limit: Int = 8): List<MemoryItem> {
        val clean = query.trim().lowercase()
        val all = _memories.value
        if (clean.isBlank()) return all.take(limit)
        val tokens = clean.split(Regex("\\s+")).filter { it.length >= 2 }
        return all.filter { item ->
            val hay = "${item.category.label} ${item.key} ${item.value}".lowercase()
            hay.contains(clean) || tokens.any { hay.contains(it) }
        }.take(limit)
    }

    /** Records a finalized turn from past conversation (skipping sensitive strings). */
    @Synchronized
    fun recordTurn(role: String, rawText: String) {
        if (!_learningEnabled.value) return
        val clean = rawText.trim().replace(Regex("\\s+"), " ").take(260)
        if (clean.length < 3 || isSensitiveContent(clean)) return
        val cur = _recentTurns.value
        // Merge fragmented streaming chunks from the same speaker within 3 seconds.
        val now = System.currentTimeMillis()
        val updated = if (cur.isNotEmpty() &&
            cur.last().role == role &&
            now - cur.last().timestampMs < 3_000L &&
            cur.last().text.length + clean.length < 240
        ) {
            val merged = cur.last().copy(text = "${cur.last().text} $clean".trim(), timestampMs = now)
            cur.dropLast(1) + merged
        } else {
            (cur + ConversationTurn(role = role, text = clean, timestampMs = now)).takeLast(MAX_TURNS)
        }
        _recentTurns.value = updated
        persistTurns(updated)
    }

    @Synchronized
    fun clearHistory() {
        _recentTurns.value = emptyList()
        securePrefs.edit().remove(KEY_TURNS).apply()
        ServiceLogBuffer.log("memory", "cleared recent conversation history")
    }

    /** Lightweight deterministic learner extracting clear facts/preferences from user speech. */
    fun extractAndLearnFromUserText(rawText: String) {
        if (!_learningEnabled.value) return
        val text = rawText.trim().replace(Regex("\\s+"), " ")
        if (text.length < 6 || isSensitiveContent(text)) return

        extractMatch(text, NAME_PATTERNS)?.let { name ->
            if (name.length in 2..28) remember(MemoryCategory.FACT, "name", name, source = "auto")
        }
        extractMatch(text, LOCATION_PATTERNS)?.let { place ->
            remember(MemoryCategory.FACT, "location", place, source = "auto")
        }
        extractMatch(text, LANGUAGE_PATTERNS)?.let { lang ->
            remember(MemoryCategory.PREFERENCE, "preferred language", lang, source = "auto")
        }
        FAVORITE_PATTERN.find(text)?.let { m ->
            val topic = m.groupValues[1].trim()
            val value = m.groupValues[2].trim()
            if (topic.length in 2..24 && value.length in 2..48) {
                remember(MemoryCategory.PREFERENCE, "favorite $topic", value, source = "auto")
            }
        }
        extractMatch(text, LIKE_PATTERNS)?.let { liked ->
            remember(MemoryCategory.PREFERENCE, "likes", liked, source = "auto")
        }
        extractMatch(text, WORK_PATTERNS)?.let { work ->
            remember(MemoryCategory.FACT, "work", work, source = "auto")
        }
        extractMatch(text, GOAL_PATTERNS)?.let { goal ->
            remember(MemoryCategory.HABIT, "goal", goal, source = "auto")
        }
        extractMatch(text, REMEMBER_PATTERNS)?.let { note ->
            val shortKey = note.split(" ").take(4).joinToString(" ").take(36)
            remember(MemoryCategory.NOTE, shortKey, note, source = "auto")
        }
    }

    /** Formats saved memories and recent past turns for injection into Gemini Live's system prompt. */
    fun buildPromptContext(maxMemories: Int = 20, maxTurns: Int = 8): String {
        val memList = _memories.value.take(maxMemories)
        val turnList = _recentTurns.value.takeLast(maxTurns)
        val sb = StringBuilder()
        sb.append("USER MEMORY & LEARNING\n")
        sb.append("- Learning enabled: ").append(_learningEnabled.value).append(".\n")
        sb.append("- Use saved details naturally to personalize answers, greetings, and suggestions without reciting the whole list.\n")
        if (_learningEnabled.value) {
            sb.append("- When you learn a helpful durable fact, preference, favorite, routine, or goal from the user, call save_memory(category, key, value).\n")
        }
        sb.append("- Never save passwords, PINs, OTP codes, card numbers, CVVs, or API keys.\n")

        if (memList.isNotEmpty()) {
            sb.append("- Saved memories:\n")
            memList.forEach { item ->
                sb.append("  * [${item.category.id}] ${item.key}: ${item.value}\n")
            }
        } else {
            sb.append("- Saved memories: (none yet)\n")
        }

        if (turnList.isNotEmpty()) {
            sb.append("- Recent conversation context from earlier chats:\n")
            turnList.forEach { turn ->
                val who = if (turn.role == "user") "User" else "Assistant"
                sb.append("  * $who: ${turn.text}\n")
            }
        }
        return sb.toString()
    }

    private fun extractMatch(text: String, patterns: List<Regex>): String? {
        for (regex in patterns) {
            val match = regex.find(text) ?: continue
            val captured = match.groupValues.getOrNull(1)
                ?.trim()
                ?.trimEnd('.', ',', '!', '?')
                ?.take(80)
            if (!captured.isNullOrBlank() && captured.length >= 2) return captured
        }
        return null
    }

    private fun isSensitiveContent(text: String): Boolean {
        val lower = text.lowercase()
        val keywords = listOf("password", "passcode", "pin code", "cvv", "otp", "api key", "aiza", "credit card", "debit card", "bank account", "ssn", "aadhaar")
        if (keywords.any { lower.contains(it) }) return true
        // Skip sequences containing 10+ consecutive digits (phone/card/ID numbers).
        return Regex("\\d{10,}").containsMatchIn(text.replace(" ", "").replace("-", ""))
    }

    private fun persistMemories(list: List<MemoryItem>) {
        val dtoList = list.map {
            StoredMemoryDto(it.id, it.category.id, it.key, it.value, it.source, it.updatedAtMs)
        }
        securePrefs.edit().putString(KEY_MEMORIES, gson.toJson(dtoList)).apply()
    }

    private fun loadMemories(): List<MemoryItem> {
        val raw = runCatching { securePrefs.getString(KEY_MEMORIES, null) }.getOrNull() ?: return emptyList()
        val type = object : TypeToken<List<StoredMemoryDto>>() {}.type
        val parsed = runCatching { gson.fromJson<List<StoredMemoryDto>>(raw, type) }.getOrNull() ?: return emptyList()
        return parsed.mapNotNull { dto ->
            val key = dto.key?.trim().orEmpty()
            val value = dto.value?.trim().orEmpty()
            if (key.isEmpty() || value.isEmpty()) null else MemoryItem(
                id = dto.id ?: UUID.randomUUID().toString(),
                category = MemoryCategory.fromId(dto.categoryId),
                key = key,
                value = value,
                source = dto.source ?: "auto",
                updatedAtMs = dto.updatedAtMs ?: 0L
            )
        }.take(MAX_MEMORIES)
    }

    private fun persistTurns(list: List<ConversationTurn>) {
        securePrefs.edit().putString(KEY_TURNS, gson.toJson(list)).apply()
    }

    private fun loadTurns(): List<ConversationTurn> {
        val raw = runCatching { securePrefs.getString(KEY_TURNS, null) }.getOrNull() ?: return emptyList()
        val type = object : TypeToken<List<ConversationTurn>>() {}.type
        return runCatching { gson.fromJson<List<ConversationTurn>>(raw, type) ?: emptyList() }
            .getOrDefault(emptyList())
            .takeLast(MAX_TURNS)
    }

    private data class StoredMemoryDto(
        val id: String? = null,
        val categoryId: String? = null,
        val key: String? = null,
        val value: String? = null,
        val source: String? = null,
        val updatedAtMs: Long? = null
    )

    companion object {
        private const val SECURE_PREFS_NAME = "jarvis_memory_secure"
        private const val PLAIN_PREFS_NAME = "jarvis_memory_prefs"
        private const val KEY_MEMORIES = "memories_json"
        private const val KEY_TURNS = "recent_turns_json"
        private const val KEY_LEARNING_ENABLED = "learning_enabled"
        private const val MAX_MEMORIES = 100
        private const val MAX_TURNS = 30

        private val NAME_PATTERNS = listOf(
            Regex("\\bmy name is\\s+([A-Za-z][A-Za-z '\\-]{1,26})", RegexOption.IGNORE_CASE),
            Regex("\\bcall me\\s+([A-Za-z][A-Za-z '\\-]{1,26})", RegexOption.IGNORE_CASE)
        )
        private val LOCATION_PATTERNS = listOf(
            Regex("\\bi live in\\s+([A-Za-z][A-Za-z ,\\-]{1,36})", RegexOption.IGNORE_CASE),
            Regex("\\bi am from\\s+([A-Za-z][A-Za-z ,\\-]{1,36})", RegexOption.IGNORE_CASE)
        )
        private val LANGUAGE_PATTERNS = listOf(
            Regex("\\b(?:speak|reply|talk to me) in\\s+([A-Za-z]{3,20})", RegexOption.IGNORE_CASE)
        )
        private val FAVORITE_PATTERN = Regex(
            "\\bmy fav(?:ou?rite)?\\s+([a-zA-Z ]{2,20}?)\\s+is\\s+([^.,!?]{2,48})",
            RegexOption.IGNORE_CASE
        )
        private val LIKE_PATTERNS = listOf(
            Regex("\\bi really like\\s+([^.,!?]{2,48})", RegexOption.IGNORE_CASE),
            Regex("\\bi prefer\\s+([^.,!?]{2,48})", RegexOption.IGNORE_CASE)
        )
        private val WORK_PATTERNS = listOf(
            Regex("\\bi work as(?: a| an)?\\s+([^.,!?]{2,48})", RegexOption.IGNORE_CASE)
        )
        private val GOAL_PATTERNS = listOf(
            Regex("\\bmy goal is(?: to)?\\s+([^.,!?]{3,60})", RegexOption.IGNORE_CASE)
        )
        private val REMEMBER_PATTERNS = listOf(
            Regex("\\bremember that\\s+([^.!?]{4,120})", RegexOption.IGNORE_CASE),
            Regex("\\byaad rakhna\\s+([^.!?]{4,120})", RegexOption.IGNORE_CASE)
        )

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
