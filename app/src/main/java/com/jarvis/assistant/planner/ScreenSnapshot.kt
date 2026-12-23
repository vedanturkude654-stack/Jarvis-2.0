package com.jarvis.assistant.planner

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** One numbered interactive element captured from the active Accessibility window. */
data class ScreenElement(
    val id: Int,
    val label: String,
    val role: String,
    val clickable: Boolean,
    val editable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val enabled: Boolean,
    val isPassword: Boolean,
    val viewId: String,
    val boundsKey: String
)

/** Immutable snapshot returned by inspect_screen and after every UI action. */
data class ScreenSnapshot(
    val snapshotId: Long,
    val packageName: String,
    val elements: List<ScreenElement>,
    val isLoading: Boolean
) {
    fun signature(): String = buildString {
        append(packageName)
        append('|')
        elements.take(40).forEach { e ->
            append(e.label).append(':').append(e.checked).append(':').append(e.enabled).append(';')
        }
    }

    fun toJson(screenChanged: Boolean? = null): JsonObject = JsonObject().apply {
        addProperty("snapshot_id", snapshotId)
        addProperty("foreground_app", packageName)
        addProperty("is_loading", isLoading)
        if (screenChanged != null) {
            addProperty("screen_changed", screenChanged)
        }
        val arr = JsonArray()
        elements.forEach { e ->
            arr.add(JsonObject().apply {
                addProperty("id", e.id)
                addProperty("label", e.label)
                addProperty("role", e.role)
                if (e.clickable) addProperty("clickable", true)
                if (e.editable) addProperty("editable", true)
                if (e.checkable) {
                    addProperty("checked", e.checked)
                }
                if (!e.enabled) addProperty("enabled", false)
                if (e.isPassword) addProperty("password_field", true)
            })
        }
        add("elements", arr)
    }
}
