package com.jarvis.assistant.memory

/** Category tags for facts and preferences Jarvis learns from past conversations. */
enum class MemoryCategory(val id: String, val label: String) {
    PREFERENCE("preference", "preferences"),
    FACT("fact", "about you"),
    HABIT("habit", "routines"),
    NOTE("note", "notes");

    companion object {
        fun fromId(raw: String?): MemoryCategory =
            entries.firstOrNull {
                it.id.equals(raw?.trim(), ignoreCase = true) ||
                    it.label.equals(raw?.trim(), ignoreCase = true)
            } ?: NOTE
    }
}

/** A single learned or manually added memory entry stored encrypted on device. */
data class MemoryItem(
    val id: String,
    val category: MemoryCategory,
    val key: String,
    val value: String,
    val source: String = "auto",
    val updatedAtMs: Long = System.currentTimeMillis()
)

/** A compact past conversation utterance retained to keep cross-session continuity. */
data class ConversationTurn(
    val role: String, // "user" or "assistant"
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)
