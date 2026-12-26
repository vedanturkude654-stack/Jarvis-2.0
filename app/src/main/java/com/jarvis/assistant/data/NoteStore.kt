package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class JarvisNote(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/** Persistent on-device notes store for goals like "उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव". */
class NoteStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _notes = MutableStateFlow(load())
    val notes: StateFlow<List<JarvisNote>> = _notes.asStateFlow()

    @Synchronized
    fun createOrUpdate(title: String, content: String): JarvisNote {
        val cleanTitle = title.trim().ifEmpty { "Note" }.take(80)
        val cleanContent = content.trim().take(2000)
        val now = System.currentTimeMillis()
        val existingIdx = _notes.value.indexOfFirst { it.title.equals(cleanTitle, ignoreCase = true) }
        val updated = _notes.value.toMutableList()
        val note = if (existingIdx >= 0) {
            updated[existingIdx].copy(title = cleanTitle, content = cleanContent, updatedAtMs = now).also {
                updated[existingIdx] = it
            }
        } else {
            JarvisNote(title = cleanTitle, content = cleanContent, updatedAtMs = now).also {
                updated.add(0, it)
            }
        }
        persist(updated.sortedByDescending { it.updatedAtMs }.take(MAX_NOTES))
        return note
    }

    fun list(query: String = ""): List<JarvisNote> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return _notes.value
        return _notes.value.filter {
            it.title.lowercase().contains(q) || it.content.lowercase().contains(q)
        }
    }

    @Synchronized
    fun delete(idOrTitle: String): Boolean {
        val target = idOrTitle.trim().lowercase()
        if (target.isBlank()) return false
        val remaining = _notes.value.filterNot {
            it.id.lowercase() == target || it.title.lowercase() == target || it.title.lowercase().contains(target)
        }
        if (remaining.size == _notes.value.size) return false
        persist(remaining)
        return true
    }

    @Synchronized
    fun clearAll() {
        persist(emptyList())
    }

    private fun load(): List<JarvisNote> {
        val raw = prefs.getString(KEY_NOTES, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<JarvisNote>>() {}.type
            gson.fromJson<List<JarvisNote>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<JarvisNote>) {
        _notes.value = list
        prefs.edit().putString(KEY_NOTES, gson.toJson(list)).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_notes"
        private const val KEY_NOTES = "notes_json"
        private const val MAX_NOTES = 100
    }
}
