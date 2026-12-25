package com.jarvis.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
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
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy
import java.text.DecimalFormat

/** Executes direct Android intents, deep links, status queries, and hardware controls without UI tapping. */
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
            ok("alarm_set")
        }.getOrElse {
            val fallback = Intent(silentIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) }
            startIntent(fallback, "alarm_opened")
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
            ok("timer_set")
        }.getOrElse {
            val fallback = Intent(silentIntent).apply { putExtra(AlarmClock.EXTRA_SKIP_UI, false) }
            startIntent(fallback, "timer_opened")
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
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "url_opened")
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
            ok("playing_$query")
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
        return ok("media_$action")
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
        val launch = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return err("cannot_launch_app")
        return startIntent(launch, "opened_$label")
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
}
