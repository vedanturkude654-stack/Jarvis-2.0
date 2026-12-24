package com.jarvis.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.view.KeyEvent
import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy

/** Executes direct Android intents and hardware controls without UI tapping. */
class DeviceToolExecutor(context: Context) {

    private val appContext = context.applicationContext

    fun setAlarm(args: JsonObject): JsonObject {
        val hour = args.get("hour")?.asInt?.coerceIn(0, 23) ?: return err("missing hour")
        val minute = args.get("minute")?.asInt?.coerceIn(0, 59) ?: return err("missing minute")
        val label = args.get("label")?.asString.orEmpty()
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "alarm_set")
    }

    fun setTimer(args: JsonObject): JsonObject {
        val seconds = args.get("seconds")?.asInt?.coerceAtLeast(1) ?: return err("missing seconds")
        val label = args.get("label")?.asString.orEmpty()
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startIntent(intent, "timer_set")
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
        runCatching { audio.setStreamVolume(stream, target, 0) }
            .onFailure { return err("volume_failed") }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("level_percent", levelPct)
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
