package com.jarvis.assistant.routines

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** One executable tool action inside a multi-step Jarvis routine. */
data class RoutineStep(
    val label: String,
    val tool: String,
    val argsJson: String = "{}"
) {
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("label", label)
        addProperty("tool", tool)
        addProperty("args", argsJson)
    }

    companion object {
        fun fromJson(obj: JsonObject): RoutineStep? {
            val tool = obj.get("tool")?.asString?.trim().orEmpty()
            if (tool.isBlank()) return null
            val label = obj.get("label")?.asString?.trim()?.ifEmpty { tool } ?: tool
            val args = obj.get("args")?.asString?.trim()?.ifEmpty { "{}" } ?: "{}"
            return RoutineStep(label = label, tool = tool, argsJson = args)
        }
    }
}

/** A reusable multi-step macro triggered by one simple phrase or one tap. */
data class JarvisRoutine(
    val id: String,
    val name: String,
    val description: String,
    val triggers: List<String>,
    val steps: List<RoutineStep>,
    val isBuiltIn: Boolean = false
) {
    fun matches(query: String): Boolean {
        val norm = normalize(query)
        if (norm.isBlank()) return false
        if (normalize(id) == norm || normalize(name) == norm) return true
        return triggers.any { trigger ->
            val t = normalize(trigger)
            norm == t || norm.contains(t) || t.contains(norm)
        }
    }

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("id", id)
        addProperty("name", name)
        addProperty("description", description)
        add("triggers", JsonArray().apply { triggers.forEach { add(it) } })
        add("steps", JsonArray().apply { steps.forEach { add(it.toJson()) } })
    }

    companion object {
        fun normalize(text: String): String =
            text.trim().lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()

        fun fromJson(obj: JsonObject): JarvisRoutine? {
            val id = obj.get("id")?.asString?.trim().orEmpty()
            val name = obj.get("name")?.asString?.trim().orEmpty()
            if (id.isBlank() || name.isBlank()) return null
            val description = obj.get("description")?.asString?.trim().orEmpty()
            val triggers = obj.getAsJsonArray("triggers")
                ?.mapNotNull { it.asString?.trim()?.takeIf(String::isNotEmpty) }
                ?: listOf(name.lowercase())
            val steps = obj.getAsJsonArray("steps")
                ?.mapNotNull { el ->
                    runCatching { RoutineStep.fromJson(el.asJsonObject) }.getOrNull()
                }
                .orEmpty()
            if (steps.isEmpty()) return null
            return JarvisRoutine(
                id = id,
                name = name,
                description = description.ifEmpty { "${steps.size} steps" },
                triggers = triggers,
                steps = steps,
                isBuiltIn = false
            )
        }
    }
}
