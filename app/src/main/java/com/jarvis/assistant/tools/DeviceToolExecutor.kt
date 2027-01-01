package com.jarvis.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.DecimalFormat
import kotlin.coroutines.resume

/** Executes direct Android intents, deep links, status queries, clipboard, calendar, email, DND, brightness, and hardware controls. */
class DeviceToolExecutor(context: Context) {

    private val appContext = context.applicationContext

    fun setAlarm(args: JsonObject): JsonObject {
        val hour = args.get("hour")?.asInt?.coerceIn(0, 23) ?: return err("missing hour")
        val minute = args.get("minute")?.asInt?.coerceIn(0, 59) ?: return err("missing minute")
        val label = args.get("label")?.asString.orEmpty()
        val silentIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(silentIntent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "alarm_intent_sent")
                addProperty("verified", false)
                addProperty("message", "Sent alarm request for $hour:${"%02d".format(minute)} to the Clock app.")
            }
        }.getOrElse {
            val fallback = Intent(silentIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) }
            startIntent(fallback, "alarm_opened").apply {
                addProperty("verified", false)
                addProperty("message", "Opened Clock app so you can confirm the alarm.")
            }
        }
    }

    fun setTimer(args: JsonObject): JsonObject {
        val seconds = args.get("seconds")?.asInt?.coerceAtLeast(1) ?: return err("missing seconds")
        val label = args.get("label")?.asString.orEmpty()
        val silentIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(silentIntent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "timer_intent_sent")
                addProperty("verified", false)
                addProperty("message", "Sent ${seconds}s timer request to the Clock app.")
            }
        }.getOrElse {
            val fallback = Intent(silentIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) }
            startIntent(fallback, "timer_opened").apply {
                addProperty("verified", false)
                addProperty("message", "Opened Clock app so you can start the timer.")
            }
        }
    }

    fun openUrl(args: JsonObject): JsonObject {
        val explicit = args.get("explicit_user_request")?.asBoolean ?: false
        if (!explicit) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "blocked_auto_browser")
                addProperty(
                    "message",
                    "Never open a browser automatically. Answer inside Jarvis using answer_with_search, or ask the user to tap the link."
                )
            }
        }
        val raw = args.get("url")?.asString?.trim().orEmpty()
        if (raw.isBlank()) return err("missing url")
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return err("invalid url")
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return err("blocked_url_scheme")
        }
        val domainBlocker = com.jarvis.assistant.scoped.DomainLockPolicy.checkActiveNavigation(raw)
        if (domainBlocker != com.jarvis.assistant.scoped.ScopedBlocker.NONE) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", domainBlocker.code)
                addProperty("message", "Blocked off-domain navigation outside ${com.jarvis.assistant.scoped.DomainLockPolicy.activeLock?.allowedHost.orEmpty()}.")
            }
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "url_opened")
    }

    /**
     * Opens an http/https URL in the specified browser (default Chrome) while enforcing optional
     * per-run [allowed_domain] scoping and [DomainLockPolicy].
     */
    fun openUrlInBrowser(args: JsonObject): JsonObject {
        val raw = args.get("url")?.asString?.trim().orEmpty()
        if (raw.isBlank()) return err("missing url")
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return err("invalid url")
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return err("blocked_url_scheme")

        val allowedDomain = args.get("allowed_domain")?.asString?.trim()?.takeIf { it.isNotEmpty() }
            ?: com.jarvis.assistant.agent.AgentExecutionBus.state.value.activeDomain
        if (!com.jarvis.assistant.agent.AgentRiskPolicy.isUrlAllowedForRun(raw, allowedDomain)) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "blocked_domain")
                addProperty("message", "Blocked off-domain navigation outside $allowedDomain.")
            }
        }
        val domainBlocker = com.jarvis.assistant.scoped.DomainLockPolicy.checkActiveNavigation(raw)
        if (domainBlocker != com.jarvis.assistant.scoped.ScopedBlocker.NONE) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", domainBlocker.code)
                addProperty("message", "Blocked off-domain navigation outside ${com.jarvis.assistant.scoped.DomainLockPolicy.activeLock?.allowedHost.orEmpty()}.")
            }
        }
        val pkg = args.get("package_name")?.asString?.trim()?.ifEmpty { "com.android.chrome" }
            ?: "com.android.chrome"
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(pkg)
        }
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val targetIntent = if (intent.resolveActivity(appContext.packageManager) != null) intent else fallbackIntent
        return startIntent(targetIntent, "browser_url_opened")
    }

    fun openChrome(args: JsonObject): JsonObject {
        val explicit = args.get("explicit_user_request")?.asBoolean ?: false
        if (!explicit) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "blocked_auto_browser")
                addProperty("message", "Open Chrome only when the user clearly says 'open Chrome'.")
            }
        }
        val pm = appContext.packageManager
        val launch = pm.getLaunchIntentForPackage("com.android.chrome")?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return err("chrome_not_installed")
        return startIntent(launch, "opened_chrome")
    }

    @SuppressLint("MissingPermission")
    suspend fun callContact(args: JsonObject): JsonObject {
        val target = args.get("target")?.asString?.trim().orEmpty()
        val confirmed = args.get("user_confirmed")?.asBoolean ?: false
        if (target.isBlank()) return err("missing target")

        val isDigits = target.any { it.isDigit() } && target.all { it.isDigit() || it in "+- ()" }
        val phoneNumber = if (isDigits) {
            if (!confirmed) {
                return JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "confirmation_required")
                    addProperty("message", "Ask the user to confirm calling this number first, then pass user_confirmed=true.")
                }
            }
            target.filter { it.isDigit() || it == '+' }
        } else {
            val hasContacts = PermissionProxyActivity.ensurePermission(appContext, Manifest.permission.READ_CONTACTS)
            if (!hasContacts) return err("contacts_permission_denied")
            lookupContactNumber(target) ?: return err("contact_not_found")
        }

        val hasCall = PermissionProxyActivity.ensurePermission(appContext, Manifest.permission.CALL_PHONE)
        val uri = Uri.fromParts("tel", phoneNumber, null)
        val intent = Intent(if (hasCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, if (hasCall) "calling" else "dialer_opened")
    }

    /** Opens WhatsApp chat composer with a pre-filled draft message (never auto-sends). */
    suspend fun sendWhatsAppMessage(args: JsonObject): JsonObject {
        val target = args.get("target")?.asString?.trim().orEmpty()
        val message = args.get("message")?.asString?.trim().orEmpty()
        if (target.isBlank() || message.isBlank()) return err("missing target or message")

        val isDigits = target.any { it.isDigit() } && target.all { it.isDigit() || it in "+- ()" }
        val rawNumber = if (isDigits) {
            target
        } else {
            val hasContacts = PermissionProxyActivity.ensurePermission(appContext, Manifest.permission.READ_CONTACTS)
            if (!hasContacts) return err("contacts_permission_denied")
            lookupContactNumber(target) ?: return err("contact_not_found")
        }
        val cleanPhone = rawNumber.filter { it.isDigit() }
        if (cleanPhone.length < 7) return err("invalid_phone_number")

        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$cleanPhone&text=${Uri.encode(message)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            appContext.startActivity(intent)
            true
        }.getOrElse {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(fallback); true }.getOrDefault(false)
        }
        return if (opened) {
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "whatsapp_draft_opened")
                addProperty("message", "Draft ready in WhatsApp. Confirm with the user before tapping Send.")
            }
        } else {
            err("whatsapp_not_available")
        }
    }

    /** Opens the default SMS composer with recipient and pre-filled message (never auto-sends). */
    suspend fun sendSms(args: JsonObject): JsonObject {
        val target = args.get("target")?.asString?.trim().orEmpty()
        val message = args.get("message")?.asString?.trim().orEmpty()
        if (target.isBlank() || message.isBlank()) return err("missing target or message")

        val isDigits = target.any { it.isDigit() } && target.all { it.isDigit() || it in "+- ()" }
        val phoneNumber = if (isDigits) {
            target.filter { it.isDigit() || it == '+' }
        } else {
            val hasContacts = PermissionProxyActivity.ensurePermission(appContext, Manifest.permission.READ_CONTACTS)
            if (!hasContacts) return err("contacts_permission_denied")
            lookupContactNumber(target) ?: return err("contact_not_found")
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "sms_draft_opened")
    }

    /** Launches Google Maps turn-by-turn navigation directly (falls back to geo: URI). */
    fun navigateTo(args: JsonObject): JsonObject {
        val destination = args.get("destination")?.asString?.trim().orEmpty()
        if (destination.isBlank()) return err("missing destination")
        val mode = when (args.get("mode")?.asString?.lowercase()?.trim()) {
            "walk", "walking" -> "w"
            "bike", "bicycling", "cycle" -> "b"
            "transit", "bus", "train" -> "r"
            else -> "d"
        }
        val navIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("google.navigation:q=${Uri.encode(destination)}&mode=$mode")
        ).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(navIntent)
            ok("navigation_started")
        }.getOrElse {
            val geoIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:0,0?q=${Uri.encode(destination)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startIntent(geoIntent, "map_opened")
        }
    }

    /** Searches and plays music/media directly without manual UI tapping. */
    fun playMediaQuery(args: JsonObject): JsonObject {
        val query = args.get("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) return err("missing query")
        val mediaIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(android.app.SearchManager.QUERY, query)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(mediaIntent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "media_search_sent")
                addProperty("verified", false)
                addProperty("auto_started", false)
                addProperty("message", "Sent play request for \"$query\". Confirm playback on screen before saying it is playing.")
            }
        }.getOrElse {
            val ytIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage("com.google.android.youtube")
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startIntent(ytIntent, "media_search_opened")
        }
    }

    /** Opens an Android system settings page directly (wifi, bluetooth, sound, display, battery, dnd, location). */
    fun openSystemSetting(args: JsonObject): JsonObject {
        val page = args.get("setting")?.asString?.lowercase()?.trim().orEmpty()
        val action = when (page) {
            "wifi", "wi-fi", "internet" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "dnd", "do not disturb", "notifications" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane", "flight" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "settings", "home" -> Settings.ACTION_SETTINGS
            else -> return err("unknown_setting")
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return startIntent(intent, "opened_${page}_settings")
    }

    /** Returns live battery, charging, network, and volume status for smart conditional commands. */
    fun getDeviceStatus(): JsonObject {
        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun pct(stream: Int): Int {
            val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            return ((audio.getStreamVolume(stream).toFloat() / max) * 100).toInt()
        }

        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val networkType = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "connected"
        }

        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("battery_percent", batteryPct)
            addProperty("charging", isCharging)
            addProperty("network", networkType)
            addProperty("media_volume_percent", pct(AudioManager.STREAM_MUSIC))
            addProperty("ring_volume_percent", pct(AudioManager.STREAM_RING))
            addProperty("alarm_volume_percent", pct(AudioManager.STREAM_ALARM))
        }
    }

    /** Evaluates arithmetic expressions offline with zero network latency. */
    fun calculate(args: JsonObject): JsonObject {
        val expr = args.get("expression")?.asString?.trim().orEmpty()
        if (expr.isBlank()) return err("missing expression")
        return SafeMathEvaluator.evaluate(expr).fold(
            onSuccess = { result ->
                val fmt = DecimalFormat("#.######")
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("expression", expr)
                    addProperty("result", fmt.format(result))
                }
            },
            onFailure = { e ->
                err(e.message ?: "invalid_expression")
            }
        )
    }

    fun mediaControl(args: JsonObject): JsonObject {
        val action = args.get("action")?.asString?.lowercase()?.trim().orEmpty()
        val keyCode = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return err("unknown media action")
        }
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("status", "media_key_dispatched")
            addProperty("action", action)
            addProperty("verified", false)
            addProperty("music_active", audio.isMusicActive)
        }
    }

    fun setVolume(args: JsonObject): JsonObject {
        val levelPct = args.get("level")?.asInt?.coerceIn(0, 100) ?: return err("missing level")
        val streamName = args.get("stream")?.asString?.lowercase()?.trim().orEmpty()
        val stream = when (streamName) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(stream)
        val target = ((levelPct / 100f) * max).toInt().coerceIn(0, max)
        return try {
            audio.setStreamVolume(stream, target, 0)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("level_percent", levelPct)
            }
        } catch (_: SecurityException) {
            err("dnd_permission_needed")
        } catch (_: Exception) {
            err("volume_failed")
        }
    }

    fun setFlashlight(args: JsonObject): JsonObject {
        val enabled = args.get("enabled")?.asBoolean ?: return err("missing enabled")
        val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return runCatching {
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return err("no_flashlight")
            manager.setTorchMode(cameraId, enabled)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("flashlight", if (enabled) "on" else "off")
            }
        }.getOrElse { err("flashlight_failed") }
    }

    fun openApp(args: JsonObject): JsonObject {
        val query = args.get("name")?.asString?.trim().orEmpty()
        if (query.isBlank()) return err("missing app name")
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(launcherIntent, 0)
        val lowered = query.lowercase()
        val match = candidates.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase()
            val pkg = it.activityInfo.packageName.lowercase()
            label == lowered || pkg == lowered
        } ?: candidates.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase()
            val pkg = it.activityInfo.packageName.lowercase()
            label.contains(lowered) || pkg.contains(lowered)
        } ?: return err("app_not_found")

        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm).toString()
        if (SafetyPolicy.isBlockedApp(pkg, label)) {
            return err("blocked_sensitive_app")
        }
        val currentPkg = runCatching {
            com.jarvis.assistant.service.JarvisAccessibilityService.instance
                ?.rootInActiveWindow?.packageName?.toString()
        }.getOrNull()
        if (isPackageAlreadyOpen(currentPkg, pkg)) {
            return JsonObject().apply {
                addProperty("ok", true)
                addProperty("already_open", true)
                addProperty("package", pkg)
                addProperty("status", "already_open_$label")
                addProperty("result", "App already open, next step karo")
                addProperty("message", "App already open, next step karo")
            }
        }
        val launch = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return err("cannot_launch_app")
        return startIntent(launch, "opened_$label")
    }

    /** Opens an app's Android App Info page (permissions, storage, notifications). */
    fun openAppSettings(args: JsonObject): JsonObject {
        val query = args.get("name")?.asString?.trim().orEmpty()
        if (query.isBlank()) return err("missing app name")
        val pm = appContext.packageManager
        val candidates = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0
        )
        val lowered = query.lowercase()
        val match = candidates.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase()
            val pkg = it.activityInfo.packageName.lowercase()
            label == lowered || pkg == lowered || label.contains(lowered) || pkg.contains(lowered)
        } ?: return err("app_not_found")
        val pkg = match.activityInfo.packageName
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "opened_app_settings")
    }

    /** Lists installed launchable apps matching an optional keyword (excludes blocked banking/UPI apps). */
    fun listInstalledApps(args: JsonObject): JsonObject {
        val query = args.get("query")?.asString?.lowercase()?.trim().orEmpty()
        val pm = appContext.packageManager
        val candidates = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0
        )
        val items = candidates
            .mapNotNull { info ->
                val pkg = info.activityInfo.packageName
                val label = info.loadLabel(pm).toString().trim()
                if (pkg == appContext.packageName || SafetyPolicy.isBlockedApp(pkg, label)) return@mapNotNull null
                if (query.isNotEmpty() && !label.lowercase().contains(query) && !pkg.lowercase().contains(query)) return@mapNotNull null
                label to pkg
            }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
            .take(40)

        val arr = JsonArray()
        items.forEach { (label, pkg) ->
            arr.add(JsonObject().apply {
                addProperty("name", label)
                addProperty("package", pkg)
            })
        }
        return JsonObject().apply {
            addProperty("ok", true)
            add("apps", arr)
            addProperty("count", arr.size())
        }
    }

    /** Copies text to the Android clipboard on the main thread (never logs the text). */
    suspend fun setClipboard(args: JsonObject): JsonObject {
        val text = args.get("text")?.asString ?: return err("missing text")
        val copied = suspendCancellableCoroutine<Boolean> { cont ->
            Handler(Looper.getMainLooper()).post {
                val ok = runCatching {
                    val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("jarvis_clipboard", text))
                    true
                }.getOrDefault(false)
                if (cont.isActive) cont.resume(ok)
            }
        }
        return if (copied) ok("clipboard_updated") else err("clipboard_failed")
    }

    /** Reads plain text from the clipboard (skips likely secrets/cards/OTPs, never logs content). */
    suspend fun getClipboard(): JsonObject {
        val raw = suspendCancellableCoroutine<String?> { cont ->
            Handler(Looper.getMainLooper()).post {
                val text = runCatching {
                    val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                    item?.coerceToText(appContext)?.toString()
                }.getOrNull()
                if (cont.isActive) cont.resume(text)
            }
        }
        if (raw.isNullOrBlank()) return err("clipboard_empty")
        val lower = raw.lowercase()
        val looksSensitive = lower.contains("otp") || lower.contains("password") || lower.contains("cvv") ||
            Regex("\\b\\d{13,19}\\b").containsMatchIn(raw.replace(" ", "").replace("-", ""))
        if (looksSensitive) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "clipboard_sensitive")
                addProperty("message", "Clipboard looks like it contains sensitive data (OTP/password/card), so I won't read it.")
            }
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("text", raw.take(2_000))
        }
    }

    /** Opens the Android Share sheet with prepared text. */
    fun shareText(args: JsonObject): JsonObject {
        val text = args.get("text")?.asString?.trim().orEmpty()
        if (text.isBlank()) return err("missing text")
        val title = args.get("title")?.asString?.trim().orEmpty().ifEmpty { "Share" }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(chooser, "share_sheet_opened")
    }

    /** Opens an email composer pre-filled with recipient, subject, and body (never auto-sends). */
    fun draftEmail(args: JsonObject): JsonObject {
        val to = args.get("to")?.asString?.trim().orEmpty()
        val subject = args.get("subject")?.asString?.trim().orEmpty()
        val body = args.get("body")?.asString?.trim().orEmpty()
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(to)}")
            if (subject.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "email_draft_opened")
    }

    /** Opens Calendar with a pre-filled event draft (user taps Save or Jarvis can guide). */
    fun createCalendarEvent(args: JsonObject): JsonObject {
        val title = args.get("title")?.asString?.trim().orEmpty()
        if (title.isBlank()) return err("missing title")
        val startMs = args.get("start_time_ms")?.asLong ?: (System.currentTimeMillis() + 3_600_000L)
        val endMs = args.get("end_time_ms")?.asLong ?: (startMs + 3_600_000L)
        val description = args.get("description")?.asString?.trim().orEmpty()
        val location = args.get("location")?.asString?.trim().orEmpty()

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            if (description.isNotEmpty()) putExtra(CalendarContract.Events.DESCRIPTION, description)
            if (location.isNotEmpty()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "calendar_draft_opened")
    }

    /** Enqueues a safe http/https file download into Downloads via Android DownloadManager. */
    fun downloadFile(args: JsonObject): JsonObject {
        val rawUrl = args.get("url")?.asString?.trim().orEmpty()
        val (safe, reason) = SafetyPolicy.isSafeDownloadUrl(rawUrl)
        if (!safe) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", reason ?: "invalid_url")
                addProperty(
                    "message",
                    when (reason) {
                        "blocked_executable_download" -> "For safety, I won't automatically download apps or executable files."
                        "blocked_url_scheme" -> "Only http and https downloads are supported."
                        else -> "Missing or invalid download URL."
                    }
                )
            }
        }
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return err("invalid_url")
        val rawFilename = args.get("filename")?.asString?.trim().orEmpty()
            .ifEmpty { uri.lastPathSegment?.substringBefore('?')?.substringBefore('#').orEmpty() }
            .ifEmpty { "jarvis_download_${System.currentTimeMillis()}" }
        val safeName = rawFilename.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
            .ifBlank { "jarvis_download_${System.currentTimeMillis()}" }
        return runCatching {
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
            val req = android.app.DownloadManager.Request(uri).apply {
                setTitle(safeName)
                setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, safeName)
            }
            val downloadId = dm.enqueue(req)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("status", "download_enqueued")
                addProperty("download_id", downloadId)
                addProperty("filename", safeName)
                addProperty("verified", false)
                addProperty("message", "Started downloading $safeName to Downloads.")
            }
        }.getOrElse {
            JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "download_failed")
                addProperty("message", "Could not start the download via Android DownloadManager.")
            }
        }
    }

    /** Sets screen brightness (0-100%) if WRITE_SETTINGS is granted; otherwise opens the permission screen. */
    fun setScreenBrightness(args: JsonObject): JsonObject {
        val levelPct = args.get("level")?.asInt?.coerceIn(1, 100) ?: return err("missing level")
        if (!Settings.System.canWrite(appContext)) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${appContext.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { appContext.startActivity(permIntent) }
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "write_settings_permission_needed")
                addProperty("message", "Please enable 'Modify system settings' for Jarvis so I can change brightness.")
            }
        }
        return runCatching {
            Settings.System.putInt(
                appContext.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            val value = ((levelPct / 100f) * 255f).toInt().coerceIn(1, 255)
            Settings.System.putInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("brightness_percent", levelPct)
                addProperty("status", "brightness_${levelPct}")
            }
        }.getOrElse { err("brightness_failed") }
    }

    /** Turns Do Not Disturb on or off if Notification Policy Access is granted; otherwise opens the permission screen. */
    fun setDndMode(args: JsonObject): JsonObject {
        val enabled = args.get("enabled")?.asBoolean ?: return err("missing enabled")
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            val permIntent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(permIntent) }
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "dnd_permission_needed")
                addProperty("message", "Please grant Do Not Disturb access to Jarvis so I can toggle DND.")
            }
        }
        val filter = if (enabled) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        return runCatching {
            nm.setInterruptionFilter(filter)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("dnd", if (enabled) "on" else "off")
                addProperty("status", if (enabled) "dnd_on" else "dnd_off")
            }
        }.getOrElse { err("dnd_failed") }
    }

    private fun lookupContactNumber(name: String): String? {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$name%")
        appContext.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            args,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(1)?.filter { it.isDigit() || it == '+' }
            }
        }
        return null
    }

    private fun startIntent(intent: Intent, status: String): JsonObject =
        runCatching {
            appContext.startActivity(intent)
            ok(status)
        }.getOrElse { err("intent_failed") }

    private fun ok(status: String): JsonObject = JsonObject().apply {
        addProperty("ok", true)
        addProperty("status", status)
    }

    private fun err(code: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
    }

    companion object {
        /** True when the active Accessibility window already belongs to [targetPkg]. */
        fun isPackageAlreadyOpen(currentPkg: String?, targetPkg: String?): Boolean {
            val cur = currentPkg?.trim().orEmpty()
            val target = targetPkg?.trim().orEmpty()
            return cur.isNotEmpty() && target.isNotEmpty() && cur.equals(target, ignoreCase = true)
        }
    }
}
