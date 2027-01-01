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
                "Deletes a user-created custom routine by id or name. Always ask for confirmation first.",
                props(
                    "name" to strProp("Custom routine id or name to remove."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms deleting this routine.")
                ),
                listOf("name")
            ))
            add(decl(
                "create_note",
                "Creates or updates a persistent note inside Jarvis (e.g. study note, shopping list, reminder note). Supports Hindi, Marathi, Hinglish, and English.",
                props(
                    "title" to strProp("Short title for the note (e.g. 'Study plan' or 'अभ्यासाची नोट')."),
                    "content" to strProp("Full note content.")
                ),
                listOf("title", "content")
            ))
            add(decl(
                "list_notes",
                "Lists or searches notes saved inside Jarvis.",
                props("query" to strProp("Optional search keyword. Leave empty to list all notes.")),
                emptyList()
            ))
            add(decl(
                "delete_note",
                "Deletes a saved note by id or title. Always ask for confirmation first.",
                props(
                    "id_or_title" to strProp("Note id or title to delete."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms deleting this note.")
                ),
                listOf("id_or_title")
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
                "Opens WhatsApp directly to a contact or phone number with a pre-filled draft message. Always ask user confirmation before opening/sending.",
                props(
                    "target" to strProp("Contact name or phone number with country code."),
                    "message" to strProp("Draft message text."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms sending/drafting this WhatsApp message.")
                ),
                listOf("target", "message")
            ))
            add(decl(
                "send_sms",
                "Opens the default SMS app with recipient and pre-filled message draft. Always ask user confirmation before opening/sending.",
                props(
                    "target" to strProp("Contact name or phone number."),
                    "message" to strProp("Draft SMS text."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms sending/drafting this SMS.")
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
                "play_music",
                "Plays a song, artist, or playlist using the user's saved preferred music app via Android MediaStore play-from-search (or official deep link for YouTube). If no music app is saved, returns installed apps so you ask the user ONCE and save with set_music_app. Never claim playback started when auto_started=false.",
                props(
                    "query" to strProp("Song, artist, album, or playlist name."),
                    "preferred_app" to strProp("Optional app name ONLY if the user explicitly named an app in this command.")
                ),
                listOf("query")
            ))
            add(decl(
                "list_music_apps",
                "Lists installed music/media apps and shows the currently saved preferred music app.",
                props(),
                emptyList()
            ))
            add(decl(
                "set_music_app",
                "Saves the user's preferred music app for all future 'play <song>' requests (e.g. Spotify, YouTube Music, YouTube, JioSaavn).",
                props("app_name" to strProp("App display name or package name (e.g. 'Spotify', 'YouTube').")),
                listOf("app_name")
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
                "Places a phone call to a contact name or phone number. Always confirm with the user before calling.",
                props(
                    "target" to strProp("Exact contact name or phone number."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms placing this call.")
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
                "read_screen",
                "Reads all visible non-Jarvis text on the current screen (waits up to 8s for loading spinners to stop, skips passwords, falls back to EN/Devanagari OCR). Use for reading, summarizing, or answering questions about what is visible.",
                props(),
                emptyList()
            ))
            add(decl(
                "inspect_screen",
                "Captures numbered interactive UI elements (buttons, inputs, toggles, labels, bounds) on the current non-Jarvis screen after waiting for loading to settle. Call before tapping/typing by element ID.",
                props("timeout_ms" to intProp("Optional stability wait timeout in ms (500-8000, default 3500).")),
                emptyList()
            ))
            add(decl(
                "tap",
                "Taps a UI element on screen by element ID, text label, OR normalized x/y coordinates (0.0-1.0). Automatically enforces safety blocks on banking/UPI apps, password fields, permission popups, and confirmation actions.",
                props(
                    "element" to intProp("Optional element ID from inspect_screen."),
                    "label" to strProp("Optional expected label for safety verification when using element ID."),
                    "text" to strProp("Optional visible text or content description to find and tap automatically."),
                    "x" to numProp("Optional normalized X coordinate (0.0-1.0) fallback for custom canvas buttons."),
                    "y" to numProp("Optional normalized Y coordinate (0.0-1.0) fallback for custom canvas buttons."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms tapping a send/pay/buy/delete action.")
                ),
                emptyList()
            ))
            add(decl(
                "find_and_tap",
                "Automatically scrolls down/up searching for an element matching text, then taps it as soon as it appears. Ideal for multi-step navigation inside Settings or apps.",
                props(
                    "text" to strProp("Visible label or content description to find and tap."),
                    "direction" to strProp("Scroll direction: down (default) or up."),
                    "max_scrolls" to intProp("Maximum scroll attempts (1-8, default 4)."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms a send/pay/buy/delete action.")
                ),
                listOf("text")
            ))
            add(decl(
                "long_press",
                "Long-presses an element by ID or visible text to open context menus or selection mode.",
                props(
                    "element" to intProp("Optional element ID from inspect_screen."),
                    "text" to strProp("Optional visible text to long-press.")
                ),
                emptyList()
            ))
            add(decl(
                "type_text",
                "Types text into a non-sensitive input box (with clipboard paste fallback) and optionally presses Enter/Search. Never touches password, PIN, OTP, or card fields.",
                props(
                    "element" to intProp("Optional input element ID from inspect_screen."),
                    "label" to strProp("Optional input label/hint to match automatically."),
                    "text" to strProp("Text to type."),
                    "submit" to boolProp("If true, presses IME Enter/Search after typing.")
                ),
                listOf("text")
            ))
            add(decl(
                "scroll",
                "Scrolls the current screen or list in a direction (node scroll with smooth swipe fallback).",
                props("direction" to strProp("One of: down, up, left, right.")),
                listOf("direction")
            ))
            add(decl(
                "swipe",
                "Performs a custom touch swipe using normalized 0.0-1.0 screen coordinates.",
                props(
                    "start_x" to numProp("Start X (0.0-1.0)."),
                    "start_y" to numProp("Start Y (0.0-1.0)."),
                    "end_x" to numProp("End X (0.0-1.0)."),
                    "end_y" to numProp("End Y (0.0-1.0)."),
                    "duration_ms" to intProp("Optional duration in ms (80-1200, default 320).")
                ),
                listOf("start_x", "start_y", "end_x", "end_y")
            ))
            add(decl(
                "press_key",
                "Presses a global Android navigation or system action key.",
                props("key" to strProp("One of: back, home, recents, notifications, quick_settings, lock_screen, screenshot, power_dialog.")),
                listOf("key")
            ))
            add(decl(
                "wait",
                "Waits until the current screen finishes loading and stabilizes, then returns an updated interactive snapshot.",
                props("timeout_ms" to intProp("Max wait in ms (300-8000, default 2500).")),
                emptyList()
            ))
            add(decl(
                "list_installed_apps",
                "Lists installed non-blocked launchable app names and packages matching an optional keyword.",
                props("query" to strProp("Optional search filter. Leave empty to list up to 40 apps.")),
                emptyList()
            ))
            add(decl(
                "open_app_settings",
                "Opens Android's App Info screen for an app (useful for permissions, storage, or force-stop).",
                props("name" to strProp("App display name or package name.")),
                listOf("name")
            ))
            add(decl(
                "set_clipboard",
                "Copies plain text to the Android clipboard.",
                props("text" to strProp("Text to copy.")),
                listOf("text")
            ))
            add(decl(
                "get_clipboard",
                "Reads plain text from the Android clipboard (skips OTP/password/card data).",
                props(),
                emptyList()
            ))
            add(decl(
                "share_text",
                "Opens the Android Share sheet with prepared plain text.",
                props(
                    "text" to strProp("Text content to share."),
                    "title" to strProp("Optional chooser title.")
                ),
                listOf("text")
            ))
            add(decl(
                "download_file",
                "Starts downloading a safe http/https file into the phone's Downloads folder using Android DownloadManager. Refuses APK/executable files.",
                props(
                    "url" to strProp("Full http or https download URL."),
                    "filename" to strProp("Optional filename to save under Downloads.")
                ),
                listOf("url")
            ))
            add(decl(
                "ask_user",
                "Pauses the task and asks the user ONE clear question when required details are missing OR when the user must manually complete an OTP, captcha, password, or payment step.",
                props(
                    "question" to strProp("Short, specific question or instruction for the user."),
                    "reason" to strProp("One of: missing_details, otp, captcha, password, payment.")
                ),
                listOf("question")
            ))
            add(decl(
                "draft_email",
                "Opens the user's email app with a pre-filled draft (recipient, subject, body). Always confirm before sending.",
                props(
                    "to" to strProp("Recipient email address."),
                    "subject" to strProp("Email subject."),
                    "body" to strProp("Email body.")
                ),
                listOf("subject", "body")
            ))
            add(decl(
                "create_calendar_event",
                "Opens the Calendar app pre-filled with an event draft.",
                props(
                    "title" to strProp("Event title."),
                    "start_time_ms" to intProp("Optional start epoch timestamp in milliseconds."),
                    "end_time_ms" to intProp("Optional end epoch timestamp in milliseconds."),
                    "description" to strProp("Optional event notes."),
                    "location" to strProp("Optional event location.")
                ),
                listOf("title")
            ))
            add(decl(
                "set_brightness",
                "Sets screen brightness percentage (1-100). If 'Modify system settings' permission is not granted yet, opens that screen and pauses for user permission.",
                props("level" to intProp("Brightness percent (1-100).")),
                listOf("level")
            ))
            add(decl(
                "set_dnd",
                "Turns Do Not Disturb mode on or off. If DND access permission is not granted yet, opens that screen and pauses for user permission.",
                props("enabled" to boolProp("True to enable DND, false to disable.")),
                listOf("enabled")
            ))
            add(decl(
                "start_screen_vision",
                "Starts on-demand Screen Vision (prompts Android's MediaProjection permission popup if needed). Use when the user says 'look at my screen' or 'माझी स्क्रीन बघ'.",
                props(),
                emptyList()
            ))
            add(decl(
                "stop_screen_vision",
                "Stops Screen Vision and releases screen access immediately. Use when the user says 'stop looking' or 'बघणं थांबव'.",
                props(),
                emptyList()
            ))
            add(decl(
                "analyze_screen",
                "Captures ONE single frame on demand (only if Screen Vision is already active) and asks Gemini to explain, translate, summarise, or guide. Never saves screenshots.",
                props("question" to strProp("What to explain, translate, summarise, or answer from the current screen.")),
                listOf("question")
            ))
            add(decl(
                "task_done",
                "Marks the current Agent Mode task complete and reports what was done, what failed, and why.",
                props("summary" to strProp("Concise factual report of what succeeded, what failed, and why.")),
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
                "Deletes saved memories matching a key or topic. Always ask for confirmation first.",
                props(
                    "key" to strProp("Topic or keyword to forget."),
                    "user_confirmed" to boolProp("True ONLY after the user explicitly confirms deleting this memory.")
                ),
                listOf("key")
            ))
            add(decl(
                "scopedWebResearch",
                "DOMAIN-LOCKED WEB RESEARCH: Fetches and parses pages STRICTLY within allowedHost (no off-domain redirects or jumping to other websites). Returns grounded excerpts, URLs, confidence, and explicit BLOCKED_DOMAIN or NOT_FOUND_IN_DOMAIN status.",
                props(
                    "allowedHost" to strProp("Exact hostname to lock research to (e.g. 'docs.python.org', 'github.com')."),
                    "query" to strProp("Search query or HTTPS URL inside allowedHost."),
                    "allowedSubdomains" to boolProp("Allow verified subdomains of allowedHost. Defaults to true."),
                    "taskId" to strProp("Optional task ID for live tracking and cancellation."),
                    "maxSteps" to intProp("Max pages/steps inside allowedHost (1-20).")
                ),
                listOf("allowedHost", "query")
            ))
            add(decl(
                "scopedSoftwareDownload",
                "VERIFIED DOMAIN-LOCKED DOWNLOAD: Downloads a file STRICTLY from allowedHost via HTTPS + Android DownloadManager, verifies size and SHA-256 via MediaStore, and blocks auto-install behind a mandatory user confirmation sheet.",
                props(
                    "allowedHost" to strProp("Exact official hostname to lock download to (e.g. 'github.com', 'f-droid.org')."),
                    "urlOrQuery" to strProp("Direct HTTPS file URL or official download page URL inside allowedHost."),
                    "allowedSubdomains" to boolProp("Allow verified subdomains of allowedHost. Defaults to true."),
                    "taskId" to strProp("Optional task ID for live tracking and cancellation.")
                ),
                listOf("allowedHost", "urlOrQuery")
            ))
            add(decl(
                "scopedMediaLookup",
                "DOMAIN-LOCKED MEDIA METADATA: Looks up title, duration, and deep-link metadata strictly on allowedHost without scraping piracy or torrent mirrors.",
                props(
                    "allowedHost" to strProp("Exact official media host (e.g. 'youtube.com', 'open.spotify.com')."),
                    "query" to strProp("Title or HTTPS URL strictly inside allowedHost."),
                    "allowedSubdomains" to boolProp("Allow verified subdomains of allowedHost. Defaults to true."),
                    "taskId" to strProp("Optional task ID for live tracking and cancellation.")
                ),
                listOf("allowedHost", "query")
            ))
            add(decl(
                "cancelScopedTask",
                "Immediately aborts active network calls, DownloadManager jobs, and step loops for a running domain-locked task.",
                props(
                    "taskId" to strProp("Task ID to abort, or 'all' to cancel every active scoped task.")
                ),
                listOf("taskId")
            ))
            add(decl(
                "read_screen_nodes",
                "Reads compact interactive UI elements, text, and bounds from the current screen via AccessibilityService.",
                props("timeout_ms" to intProp("Optional stability wait timeout in ms (500-8000).")),
                emptyList()
            ))
            add(decl(
                "click_text",
                "Finds and taps an interactive element by its visible label or text (auto-scrolls if needed).",
                props(
                    "label" to strProp("Visible text or label to tap."),
                    "user_confirmed" to boolProp("True only after explicit user confirmation for risky actions.")
                ),
                listOf("label")
            ))
            add(decl(
                "click_bounds",
                "Taps normalized screen coordinates (x, y in 0.0..1.0) when an element has no accessibility node.",
                props(
                    "x" to numProp("Normalized X coordinate (0..1)."),
                    "y" to numProp("Normalized Y coordinate (0..1).")
                ),
                listOf("x", "y")
            ))
            add(decl(
                "type_into_field",
                "Types text into an editable field identified by target hint/label and optionally submits.",
                props(
                    "targetHint" to strProp("Field label or hint text."),
                    "text" to strProp("Text to enter (never pass OTPs, passwords, or card numbers)."),
                    "submit" to boolProp("Whether to press IME submit/search after typing.")
                ),
                listOf("text")
            ))
            add(decl(
                "scroll_screen",
                "Scrolls the active screen in a direction (down, up, left, right).",
                props("direction" to strProp("Scroll direction: down, up, left, or right.")),
                listOf("direction")
            ))
            add(decl(
                "navigate_back",
                "Performs the Android Back navigation action.",
                props(),
                emptyList()
            ))
            add(decl(
                "open_url_in_browser",
                "Opens an http/https URL in Chrome (or specified browser) while enforcing optional domain scoping.",
                props(
                    "url" to strProp("Full http/https URL to open."),
                    "package_name" to strProp("Optional browser package, defaults to com.android.chrome."),
                    "allowed_domain" to strProp("Optional domain lock restricting redirects/navigation.")
                ),
                listOf("url")
            ))
            add(decl(
                "query_media_downloads",
                "Lists recently completed files from DownloadManager / MediaStore.Downloads matching optional filters.",
                props(
                    "name_contains" to strProp("Optional filename substring filter."),
                    "since_ms" to intProp("Optional epoch millis lower bound."),
                    "limit" to intProp("Max files to return (1-30).")
                ),
                emptyList()
            ))
            add(decl(
                "send_downloaded_file_whatsapp",
                "Hands off the latest matching downloaded file to WhatsApp via FileProvider / ACTION_SEND. Requires confirmation for sensitive docs (Aadhaar/PAN/KYC).",
                props(
                    "name_contains" to strProp("Optional filename filter."),
                    "caption" to strProp("Optional message caption."),
                    "user_confirmed" to boolProp("True ONLY after explicit user confirmation.")
                ),
                emptyList()
            ))
            add(decl(
                "parse_or_format_data",
                "Formats or summarizes structured text/JSON/lines locally without opening apps.",
                props(
                    "data" to strProp("Raw input string."),
                    "mode" to strProp("One of: summary, pretty_json, extract_lines.")
                ),
                listOf("data")
            ))
            add(decl(
                "create_or_export_file",
                "Writes a safe non-executable file to app-private Downloads/jarvis_exports and returns a FileProvider URI.",
                props(
                    "filename" to strProp("Target filename (no executable extensions)."),
                    "content" to strProp("UTF-8 file contents.")
                ),
                listOf("filename", "content")
            ))
            add(decl(
                "open_otp_window",
                "Opens a temporary volatile-memory-only OTP capture window during a user-initiated verification step.",
                props("ttl_seconds" to intProp("Window duration in seconds (15-180). Default 120.")),
                emptyList()
            ))
            add(decl(
                "agent_control",
                "Controls active autonomous task execution: pause, takeover, resume, or abort.",
                props(
                    "action" to strProp("One of: pause, takeover, resume, abort."),
                    "approve_confirmation" to boolProp("True when resuming to approve a pending confirmation gate.")
                ),
                listOf("action")
            ))
            add(decl(
                "run_task_plan",
                "Runs an explicit multi-step DAG TaskPlan with dependencies, retries, risk gates, and checkpoint resume.",
                props(
                    "goal" to strProp("Overall task goal."),
                    "allowed_domain" to strProp("Optional domain lock host."),
                    "nodes_json" to strProp("JSON array of plan nodes with id, kind, label, tool, args_json, depends_on.")
                ),
                listOf("goal", "nodes_json")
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
        if (properties.size() > 0) {
            add("parameters", JsonObject().apply {
                addProperty("type", "OBJECT")
                add("properties", properties)
                if (required.isNotEmpty()) {
                    add("required", JsonArray().apply { required.forEach { add(it) } })
                }
            })
        }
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

    private fun numProp(desc: String): JsonObject = JsonObject().apply {
        addProperty("type", "NUMBER")
        addProperty("description", desc)
    }

    private fun boolProp(desc: String): JsonObject = JsonObject().apply {
        addProperty("type", "BOOLEAN")
        addProperty("description", desc)
    }
}
