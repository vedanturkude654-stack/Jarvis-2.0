package com.jarvis.assistant.routines

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores built-in and user-created custom voice routines locally. */
class RoutineStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _routines = MutableStateFlow<List<JarvisRoutine>>(loadAll())
    val routines: StateFlow<List<JarvisRoutine>> = _routines.asStateFlow()

    fun findMatch(query: String): JarvisRoutine? {
        val norm = JarvisRoutine.normalize(query)
        if (norm.isBlank()) return null
        val all = _routines.value
        // Prefer exact id/name/trigger match first.
        all.firstOrNull { r ->
            JarvisRoutine.normalize(r.id) == norm ||
                JarvisRoutine.normalize(r.name) == norm ||
                r.triggers.any { JarvisRoutine.normalize(it) == norm }
        }?.let { return it }
        // Then longest matching trigger substring.
        return all
            .filter { it.matches(query) }
            .maxByOrNull { r -> r.triggers.maxOfOrNull { it.length } ?: r.name.length }
    }

    @Synchronized
    fun saveCustomRoutine(routine: JarvisRoutine): Boolean {
        val cleanedName = routine.name.trim()
        if (cleanedName.isBlank() || routine.steps.isEmpty()) return false
        val safeId = sanitizeId(routine.id.ifBlank { cleanedName })
        if (BUILT_IN_ROUTINES.any { it.id == safeId }) return false
        val normalized = routine.copy(
            id = safeId,
            name = cleanedName,
            triggers = (routine.triggers + cleanedName.lowercase())
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .distinct(),
            isBuiltIn = false
        )
        val customs = loadCustom().filterNot { it.id == safeId } + normalized
        persistCustom(customs)
        _routines.value = BUILT_IN_ROUTINES + customs
        return true
    }

    @Synchronized
    fun deleteCustomRoutine(idOrName: String): Boolean {
        val norm = JarvisRoutine.normalize(idOrName)
        val current = loadCustom()
        val remaining = current.filterNot {
            JarvisRoutine.normalize(it.id) == norm || JarvisRoutine.normalize(it.name) == norm
        }
        if (remaining.size == current.size) return false
        persistCustom(remaining)
        _routines.value = BUILT_IN_ROUTINES + remaining
        return true
    }

    fun builtInCount(): Int = BUILT_IN_ROUTINES.size

    fun customCount(): Int = _routines.value.count { !it.isBuiltIn }

    private fun loadAll(): List<JarvisRoutine> = BUILT_IN_ROUTINES + loadCustom()

    private fun loadCustom(): List<JarvisRoutine> {
        val raw = prefs.getString(KEY_CUSTOM_ROUTINES, null) ?: return emptyList()
        return runCatching {
            val arr = JsonParser.parseString(raw).asJsonArray
            arr.mapNotNull { el ->
                runCatching { JarvisRoutine.fromJson(el.asJsonObject) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun persistCustom(customs: List<JarvisRoutine>) {
        val arr = JsonArray().apply { customs.forEach { add(it.toJson()) } }
        prefs.edit().putString(KEY_CUSTOM_ROUTINES, arr.toString()).apply()
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "custom_${System.currentTimeMillis()}" }

    companion object {
        private const val PREFS_NAME = "jarvis_routines"
        private const val KEY_CUSTOM_ROUTINES = "custom_routines_json"

        val BUILT_IN_ROUTINES: List<JarvisRoutine> = listOf(
            JarvisRoutine(
                id = "morning",
                name = "Morning",
                description = "Volume 65%, torch off, device status, weather & news",
                triggers = listOf("good morning", "morning briefing", "morning mode", "subah ho gayi"),
                steps = listOf(
                    RoutineStep("Turn flashlight off", "set_flashlight", """{"enabled":false}"""),
                    RoutineStep("Set media volume to 65%", "set_volume", """{"level":65,"stream":"media"}"""),
                    RoutineStep("Check phone status", "get_device_status", "{}"),
                    RoutineStep("Read recent notifications", "read_notifications", """{"limit":5}"""),
                    RoutineStep("Fetch today's weather & headlines", "answer_with_search", """{"query":"today weather and top news headlines"}""")
                ),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "focus",
                name = "Focus",
                description = "Mute ringtone, media 25%, torch off, 25 min timer",
                triggers = listOf("focus mode", "study mode", "work mode", "pomodoro", "padhai mode"),
                steps = listOf(
                    RoutineStep("Turn flashlight off", "set_flashlight", """{"enabled":false}"""),
                    RoutineStep("Mute ring volume", "set_volume", """{"level":0,"stream":"ring"}"""),
                    RoutineStep("Lower media volume to 25%", "set_volume", """{"level":25,"stream":"media"}"""),
                    RoutineStep("Start 25-minute focus timer", "set_timer", """{"seconds":1500,"label":"Focus session"}""")
                ),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "bedtime",
                name = "Bedtime",
                description = "Pause media, lower volume, torch off, 7 AM alarm",
                triggers = listOf("good night", "bedtime", "sleep mode", "so ja"),
                steps = listOf(
                    RoutineStep("Pause media playback", "media_control", """{"action":"pause"}"""),
                    RoutineStep("Turn flashlight off", "set_flashlight", """{"enabled":false}"""),
                    RoutineStep("Lower media volume to 10%", "set_volume", """{"level":10,"stream":"media"}"""),
                    RoutineStep("Set ring volume to 15%", "set_volume", """{"level":15,"stream":"ring"}"""),
                    RoutineStep("Set 7:00 AM wake alarm", "set_alarm", """{"hour":7,"minute":0,"label":"Wake up"}""")
                ),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "driving",
                name = "Driving",
                description = "Media 85%, torch off, check unread alerts",
                triggers = listOf("driving mode", "car mode", "drive mode", "road mode"),
                steps = listOf(
                    RoutineStep("Turn flashlight off", "set_flashlight", """{"enabled":false}"""),
                    RoutineStep("Boost media volume to 85%", "set_volume", """{"level":85,"stream":"media"}"""),
                    RoutineStep("Check phone status", "get_device_status", "{}"),
                    RoutineStep("Read recent notifications", "read_notifications", """{"limit":4}""")
                ),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "quiet",
                name = "Quiet",
                description = "Pause media, mute ring & media, torch off",
                triggers = listOf("quiet mode", "mute everything", "silence mode", "shanti"),
                steps = listOf(
                    RoutineStep("Pause media", "media_control", """{"action":"pause"}"""),
                    RoutineStep("Turn flashlight off", "set_flashlight", """{"enabled":false}"""),
                    RoutineStep("Mute media volume", "set_volume", """{"level":0,"stream":"media"}"""),
                    RoutineStep("Mute ring volume", "set_volume", """{"level":0,"stream":"ring"}""")
                ),
                isBuiltIn = true
            ),
            JarvisRoutine(
                id = "music",
                name = "Music",
                description = "Media volume 80% and resume playback",
                triggers = listOf("music mode", "party mode", "play music"),
                steps = listOf(
                    RoutineStep("Set media volume to 80%", "set_volume", """{"level":80,"stream":"media"}"""),
                    RoutineStep("Resume playback", "media_control", """{"action":"play"}""")
                ),
                isBuiltIn = true
            )
        )
    }
}
