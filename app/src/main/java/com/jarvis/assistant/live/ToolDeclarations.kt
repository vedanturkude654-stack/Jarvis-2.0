package com.jarvis.assistant.live

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.VoiceOption

/** Declares all function tools exposed to Gemini Live (direct shortcuts, batch plans, routines, screen control, memory). */
object ToolDeclarations {

    fun buildToolsArray(): JsonArray {
        val decls = JsonArray().apply {
            add(decl(
                "execute_goal",
                "AUTONOMOUS MULTI-STEP EXECUTOR: Use this FIRST whenever a user asks for ANY complex task, multi-step workflow, or action inside an app (e.g. 'open YouTube and play lofi', 'mute ring, turn off flashlight, set a 20 min timer and check battery', 'draft a WhatsApp to Mom saying I will be late', 'research X and summarize'). Runs all required steps end-to-end autonomously without asking the user after each step, pauses only for safety confirmation, and returns the final result.",
                props(
                    "goal" to strProp("The complete user goal to finish end-to-end, preserving all exact names, times, queries, and messages."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly says yes to a confirmation prompt for sending, posting, buying, paying, booking, deleting, or calling an unknown number.")
                ),
                listOf("goal")
            ))
            add(decl(
                "run_command_batch",
                "Executes multiple independent device actions sequentially in ONE call for complex requests (e.g., set volume, turn flashlight off, start timer, open app). Reports per-step status and updates live UI progress.",
                props(
                    "goal" to strProp("Short label describing the overall user request."),
                    "steps" to JsonObject().apply {
                        addProperty("type", "ARRAY")
                        addProperty("description", "Ordered list of actions to run. Do not nest run_command_batch or run_routine.")
                        add("items", JsonObject().apply {
                            addProperty("type", "OBJECT")
                            add("properties", props(
                                "label" to strProp("Short human-readable step label (e.g. 'Set media volume to 70%')."),
                                "tool" to strProp("Exact tool name to call (e.g. set_volume, set_flashlight, set_alarm, set_timer, media_control, open_app, navigate_to, open_system_setting, get_device_status, answer_with_search, calculate, read_notifications)."),
                                "args_json" to strProp("JSON string of arguments object for that tool (e.g. '{\"level\":70,\"stream\":\"media\"}').")
                            ))
                            add("required", JsonArray().apply { add("label"); add("tool"); add("args_json") })
                        })
                    }
                ),
                listOf("goal", "steps")
            ))
            add(decl(
                "run_routine",
                "Runs a built-in or user-saved multi-step routine by id, name, or spoken trigger (e.g. 'morning', 'focus', 'bedtime', 'driving', 'quiet', 'music', or custom saved routines).",
                props(
                    "name" to strProp("Routine id, name, or phrase like 'good morning' or 'focus mode'.")
                ),
                listOf("name")
            ))
            add(decl(
                "save_routine",
                "Saves a reusable custom multi-step routine so the user can run complex workflows later with one simple phrase or one tap.",
                props(
                    "name" to strProp("Short routine name (e.g. 'Gym Mode')."),
                    "description" to strProp("One-line summary of what this routine does."),
                    "triggers" to JsonObject().apply {
                        addProperty("type", "ARRAY")
                        addProperty("description", "Spoken phrases that trigger this routine.")
                        add("items", JsonObject().apply { addProperty("type", "STRING") })
                    },
                    "steps" to JsonObject().apply {
                        addProperty("type", "ARRAY")
                        addProperty("description", "Ordered tool steps executed when the routine runs.")
                        add("items", JsonObject().apply {
                            addProperty("type", "OBJECT")
                            add("properties", props(
                                "label" to strProp("Short step label."),
                                "tool" to strProp("Tool name."),
                                "args_json" to strProp("JSON object string for tool args.")
                            ))
                            add("required", JsonArray().apply { add("label"); add("tool"); add("args_json") })
                        })
                    }
                ),
                listOf("name", "steps")
            ))
            add(decl(
                "list_routines",
                "Lists all built-in and custom saved routines with their triggers and step counts.",
                props(),
                emptyList()
            ))
            add(decl(
                "delete_routine",
                "Deletes a user-created custom routine by id or name. Built-in routines cannot be deleted.",
                props("name" to strProp("Custom routine id or name to remove.")),
                listOf("name")
            ))
            add(decl(
                "set_alarm",
                "Sets an alarm on the phone.",
                props(
                    "hour" to intProp("Hour in 24-hour format (0-23)."),
                    "minute" to intProp("Minute (0-59)."),
                    "label" to strProp("Optional alarm label.")
                ),
                listOf("hour", "minute")
            ))
            add(decl(
                "set_timer",
                "Starts a countdown timer.",
                props(
                    "seconds" to intProp("Duration in seconds."),
                    "label" to strProp("Optional timer label.")
                ),
                listOf("seconds")
            ))
            add(decl(
                "answer_with_search",
                "Looks up current information (news, weather, prices, scores) to answer inside Jarvis in text and voice without opening a browser.",
                props(
                    "query" to strProp("Search question to look up."),
                    "language" to strProp("Optional language code matching the user's speech (e.g. en, hi, mr, auto).")
                ),
                listOf("query")
            ))
            add(decl(
                "calculate",
                "Evaluates an arithmetic expression offline accurately (supports +, -, *, /, %, ^, parentheses).",
                props("expression" to strProp("Math expression such as '(1450 * 0.18) + 1450'.")),
                listOf("expression")
            ))
            add(decl(
                "get_device_status",
                "Returns live battery percentage, charging state, network type (wifi/mobile/offline), and current media/ring/alarm volume percentages.",
                props(),
                emptyList()
            ))
            add(decl(
                "send_whatsapp_message",
                "Opens WhatsApp directly to a contact or phone number with a pre-filled draft message. Never auto-sends; always ask user before tapping Send.",
                props(
                    "target" to strProp("Contact name or phone number with country code."),
                    "message" to strProp("Draft message text.")
                ),
                listOf("target", "message")
            ))
            add(decl(
                "send_sms",
                "Opens the default SMS app with recipient and pre-filled message draft. Never auto-sends.",
                props(
                    "target" to strProp("Contact name or phone number."),
                    "message" to strProp("Draft SMS text.")
                ),
                listOf("target", "message")
            ))
            add(decl(
                "navigate_to",
                "Starts turn-by-turn Google Maps navigation directly to a destination.",
                props(
                    "destination" to strProp("Place name, address, or landmark."),
                    "mode" to strProp("Optional travel mode: drive, walk, bike, transit. Default drive.")
                ),
                listOf("destination")
            ))
            add(decl(
                "play_media_query",
                "Plays or searches a song, artist, playlist, or video directly without manual screen tapping.",
                props("query" to strProp("Song, artist, podcast, or video query.")),
                listOf("query")
            ))
            add(decl(
                "open_system_setting",
                "Opens a specific Android settings screen directly.",
                props("setting" to strProp("One of: wifi, bluetooth, sound, display, battery, dnd, location, airplane, apps, settings.")),
                listOf("setting")
            ))
            add(decl(
                "open_url",
                "Opens an http or https URL ONLY when the user explicitly tapped a link or clearly asked to open a specific website in Chrome.",
                props(
                    "url" to strProp("Full http or https URL."),
                    "explicit_user_request" to boolProp("Must be true ONLY when the user clearly requested opening Chrome or a link.")
                ),
                listOf("url", "explicit_user_request")
            ))
            add(decl(
                "open_chrome",
                "Opens Google Chrome ONLY when the user clearly says 'open Chrome'. Never call this to answer a question.",
                props(
                    "explicit_user_request" to boolProp("Must be true ONLY when the user clearly said 'open Chrome'.")
                ),
                listOf("explicit_user_request")
            ))
            add(decl(
                "call_contact",
                "Places a phone call to a contact name or phone number.",
                props(
                    "target" to strProp("Exact contact name or phone number."),
                    "user_confirmed" to boolProp("True only after user explicitly confirms calling an unknown or new number.")
                ),
                listOf("target")
            ))
            add(decl(
                "media_control",
                "Controls active media playback without opening an app.",
                props("action" to strProp("One of: play, pause, toggle, next, previous, stop.")),
                listOf("action")
            ))
            add(decl(
                "set_volume",
                "Sets device stream volume as a percentage from 0 to 100.",
                props(
                    "level" to intProp("Volume percent (0-100)."),
                    "stream" to strProp("One of: media, ring, alarm, call. Default media.")
                ),
                listOf("level")
            ))
            add(decl(
                "set_flashlight",
                "Turns the rear flashlight torch on or off.",
                props("enabled" to boolProp("True to turn on, false to turn off.")),
                listOf("enabled")
            ))
            add(decl(
                "open_app",
                "Launches an installed app by its label or package name. Do NOT launch Chrome or any browser unless explicit_user_request is true.",
                props(
                    "name" to strProp("App display name or package name."),
                    "explicit_user_request" to boolProp("True only if user explicitly asked to open that browser app.")
                ),
                listOf("name")
            ))
            add(decl(
                "inspect_screen",
                "Reads the current foreground app and numbered UI elements on screen.",
                props(),
                emptyList()
            ))
            add(decl(
                "tap",
                "Taps a numbered UI element from the latest inspect_screen snapshot.",
                props(
                    "element" to intProp("Element number from the latest screen list."),
                    "label" to strProp("Exact label of the element from the latest screen list."),
                    "user_confirmed" to boolProp("True only after explicit user confirmation for send, post, buy, pay, book, order, or delete.")
                ),
                listOf("element", "label")
            ))
            add(decl(
                "type_text",
                "Types text into a numbered editable element from the latest screen list.",
                props(
                    "element" to intProp("Element number from the latest screen list."),
                    "label" to strProp("Exact label of the element."),
                    "text" to strProp("Text to enter."),
                    "submit" to boolProp("Whether to press search/enter after typing.")
                ),
                listOf("element", "label", "text")
            ))
            add(decl(
                "scroll",
                "Scrolls the current screen.",
                props("direction" to strProp("One of: down, up, left, right.")),
                listOf("direction")
            ))
            add(decl(
                "press_key",
                "Performs a system navigation action.",
                props("key" to strProp("One of: back, home, recents, notifications.")),
                listOf("key")
            ))
            add(decl(
                "wait",
                "Waits briefly for a loading screen and returns the refreshed screen.",
                props("ms" to intProp("Milliseconds to wait (200-3000).")),
                emptyList()
            ))
            add(decl(
                "task_done",
                "Marks the current phone task complete after proof is visible.",
                props("summary" to strProp("One short sentence describing the verified result.")),
                listOf("summary")
            ))
            add(decl(
                "set_voice",
                "Switches the assistant voice mid-session.",
                props("name" to strProp("Voice name: " + VoiceOption.entries.joinToString(", ") { it.voiceName })),
                listOf("name")
            ))
            add(decl(
                "read_notifications",
                "Returns recent non-financial notifications only when the user asks to hear them.",
                props("limit" to intProp("Max notifications to return (1-10).")),
                emptyList()
            ))
            add(decl(
                "save_memory",
                "Saves a helpful, non-sensitive fact, preference, favorite, routine, or note learned from the conversation so Jarvis remembers it in future chats. Never save passwords, PINs, OTPs, card numbers, or API keys.",
                props(
                    "category" to strProp("One of: preference, fact, habit, note."),
                    "key" to strProp("Short topic key (e.g. favorite food, location, name, morning routine)."),
                    "value" to strProp("Concise fact or preference to remember.")
                ),
                listOf("category", "key", "value")
            ))
            add(decl(
                "recall_memories",
                "Searches saved user memories and learned preferences by keyword.",
                props("query" to strProp("Keyword or topic to look up. Leave empty to list recent memories.")),
                emptyList()
            ))
            add(decl(
                "forget_memory",
                "Deletes saved memories matching a key or topic when the user asks Jarvis to forget something.",
                props("key" to strProp("Topic or keyword to forget.")),
                listOf("key")
            ))
        }

        val toolObj = JsonObject().apply {
            add("functionDeclarations", decls)
        }
        return JsonArray().apply { add(toolObj) }
    }

    private fun decl(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String>
    ): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("description", description)
        add("parameters", JsonObject().apply {
            addProperty("type", "OBJECT")
            add("properties", properties)
            if (required.isNotEmpty()) {
                add("required", JsonArray().apply { required.forEach { add(it) } })
            }
        })
    }

    private fun props(vararg entries: Pair<String, JsonObject>): JsonObject =
        JsonObject().apply { entries.forEach { (k, v) -> add(k, v) } }

    private fun strProp(desc: String): JsonObject = JsonObject().apply {
        addProperty("type", "STRING")
        addProperty("description", desc)
    }

    private fun intProp(desc: String): JsonObject = JsonObject().apply {
        addProperty("type", "INTEGER")
        addProperty("description", desc)
    }

    private fun boolProp(desc: String): JsonObject = JsonObject().apply {
        addProperty("type", "BOOLEAN")
        addProperty("description", desc)
    }
}
