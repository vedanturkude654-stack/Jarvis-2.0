package com.jarvis.assistant.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WakeServiceStatus(val label: String) {
    STOPPED("stopped"),
    STARTING("starting"),
    RUNNING("running"),
    PAUSED("paused"),
    ERROR("error")
}

data class ServiceLogEntry(
    val id: Long,
    val timestamp: String,
    val tag: String,
    val message: String
)

/** In-memory ring buffer tracking foreground service lifecycle, AudioRecord, Vosk, and voice checks. */
object ServiceLogBuffer {
    private const val MAX_ENTRIES = 100
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private var nextId = 1L

    private val _status = MutableStateFlow(WakeServiceStatus.STOPPED)
    val status: StateFlow<WakeServiceStatus> = _status.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _entries = MutableStateFlow<List<ServiceLogEntry>>(emptyList())
    val entries: StateFlow<List<ServiceLogEntry>> = _entries.asStateFlow()

    @Synchronized
    fun setStatus(next: WakeServiceStatus, error: String? = null) {
        val safeError = error?.let { com.jarvis.assistant.security.SensitiveTextRedactor.redact(it) }
        _status.value = next
        _lastError.value = if (next == WakeServiceStatus.ERROR) safeError else if (safeError != null) safeError else _lastError.value
        if (next == WakeServiceStatus.RUNNING && safeError == null) {
            _lastError.value = null
        }
        val detail = if (!safeError.isNullOrBlank()) "status=${next.label} ($safeError)" else "status=${next.label}"
        append("service", detail)
    }

    @Synchronized
    fun log(tag: String, message: String) {
        append(tag, message)
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
    }

    private fun append(tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val safe = com.jarvis.assistant.security.SensitiveTextRedactor.redact(message)
        val entry = ServiceLogEntry(
            id = nextId++,
            timestamp = ts,
            tag = tag.take(12),
            message = safe.take(220)
        )
        val current = _entries.value
        _entries.value = (current + entry).takeLast(MAX_ENTRIES)
    }
}
