package com.jarvis.assistant.planner

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class TaskHistoryStep(
    val label: String,
    val status: String, // "done", "failed", "skipped"
    val detail: String? = null
)

data class TaskHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val goal: String,
    val status: String, // "done", "partial", "failed", "cancelled"
    val summary: String,
    val doneItems: List<String>,
    val failedItems: List<String>,
    val steps: List<TaskHistoryStep>,
    val timestampMs: Long = System.currentTimeMillis()
)

/** Persistent deletable history of Agent Mode tasks, routines, and results. */
class TaskHistoryStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<TaskHistoryEntry>> = _entries.asStateFlow()

    @Synchronized
    fun record(entry: TaskHistoryEntry) {
        val updated = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
        persist(updated)
    }

    @Synchronized
    fun delete(id: String) {
        persist(_entries.value.filterNot { it.id == id })
    }

    @Synchronized
    fun clearAll() {
        persist(emptyList())
    }

    private fun load(): List<TaskHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<TaskHistoryEntry>>() {}.type
            gson.fromJson<List<TaskHistoryEntry>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<TaskHistoryEntry>) {
        _entries.value = list
        prefs.edit().putString(KEY_HISTORY, gson.toJson(list)).apply()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_task_history"
        private const val KEY_HISTORY = "history_json"
        private const val MAX_ENTRIES = 60
    }
}
