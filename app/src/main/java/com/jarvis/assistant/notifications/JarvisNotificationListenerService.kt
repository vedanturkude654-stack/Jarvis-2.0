package com.jarvis.assistant.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.assistant.planner.SafetyPolicy
import java.util.concurrent.CopyOnWriteArrayList

data class CapturedNotification(
    val key: String,
    val appPackage: String,
    val title: String,
    val text: String,
    val postedAtMs: Long
)

/** Notification listener keeping a small privacy-filtered in-memory list (excludes financial/auth apps). */
class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        refreshCache()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.isOngoing || SafetyPolicy.isBlockedApp(sbn.packageName)) return
        val item = toCaptured(sbn) ?: return
        recentItems.removeAll { it.key == item.key }
        recentItems.add(0, item)
        while (recentItems.size > MAX_ITEMS) {
            recentItems.removeAt(recentItems.lastIndex)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        recentItems.removeAll { it.key == sbn.key }
    }

    private fun refreshCache() {
        recentItems.clear()
        runCatching { activeNotifications }.getOrNull()
            ?.filter { !it.isOngoing && !SafetyPolicy.isBlockedApp(it.packageName) }
            ?.mapNotNull(::toCaptured)
            ?.sortedByDescending { it.postedAtMs }
            ?.take(MAX_ITEMS)
            ?.let { recentItems.addAll(it) }
    }

    private fun toCaptured(sbn: StatusBarNotification): CapturedNotification? {
        val extras = sbn.notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        // Scoped OTP bridge: capture in volatile memory ONLY during an active user-initiated window.
        // Never cache, log, or forward OTP notifications to recentItems or any AI server.
        if (com.jarvis.assistant.agent.ScopedOtpBridge.isWindowActive()) {
            com.jarvis.assistant.agent.ScopedOtpBridge.onIncomingText(title, text)
        }
        // Never cache or forward OTPs, PINs, passwords, verification codes, or API keys from SMS/WhatsApp/Email.
        if (com.jarvis.assistant.security.SensitiveTextRedactor.isSensitiveNotification(title, text)) return null
        val safeTitle = com.jarvis.assistant.security.SensitiveTextRedactor.redact(title)
        val safeText = com.jarvis.assistant.security.SensitiveTextRedactor.redact(text)
        return CapturedNotification(
            key = sbn.key,
            appPackage = sbn.packageName,
            title = safeTitle.take(80),
            text = safeText.take(180),
            postedAtMs = sbn.postTime
        )
    }

    companion object {
        private const val MAX_ITEMS = 20
        private val recentItems = CopyOnWriteArrayList<CapturedNotification>()
        @Volatile private var instance: JarvisNotificationListenerService? = null

        fun getRecent(limit: Int = 8): List<CapturedNotification> =
            recentItems.take(limit.coerceIn(1, MAX_ITEMS))

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val expected = ComponentName(context, JarvisNotificationListenerService::class.java)
            return flat.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }
    }
}
