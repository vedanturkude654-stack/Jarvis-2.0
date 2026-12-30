package com.jarvis.assistant.scoped

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Throttles spoken milestone updates so Gemini Live speaks sharp Hinglish, Marathi,
 * or English progress cues without interrupting active audio or spamming micro-steps.
 */
class VoiceProgressThrottler(
    private val minGapMs: Long = DEFAULT_MIN_GAP_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastTaskId: String? = null
    private var lastStage: ScopedStage? = null
    private var lastSpokenAtMs: Long = 0L

    @Synchronized
    fun shouldSpeak(event: ProgressEvent, isAudioPlaying: Boolean = false): Boolean {
        val now = clockMs()
        if (event.taskId != lastTaskId) {
            lastTaskId = event.taskId
            lastStage = null
            lastSpokenAtMs = 0L
        }

        val stageChanged = event.stage != lastStage
        // Terminal/confirmation milestones always speak once per stage change so the user
        // immediately hears blockers, cancellations, or ready-for-confirm prompts.
        if (event.stage.isTerminal) {
            if (!stageChanged) return false
            lastStage = event.stage
            lastSpokenAtMs = now
            return true
        }

        // Never interrupt active speech with intermediate progress pings.
        if (isAudioPlaying) return false

        val elapsed = now - lastSpokenAtMs
        if (stageChanged && (lastSpokenAtMs == 0L || elapsed >= minGapMs)) {
            lastStage = event.stage
            lastSpokenAtMs = now
            return true
        }
        if (!stageChanged && elapsed >= minGapMs && event.progressPercent != null) {
            lastSpokenAtMs = now
            return true
        }
        return false
    }

    @Synchronized
    fun reset() {
        lastTaskId = null
        lastStage = null
        lastSpokenAtMs = 0L
    }

    /** Formats a crisp single-sentence milestone line in English, Hinglish/Hindi, or Marathi. */
    fun formatMilestone(
        event: ProgressEvent,
        language: String = "auto",
        isFemale: Boolean = false
    ): String {
        val lang = language.trim().lowercase(Locale.ROOT)
        val pct = event.progressPercent?.let { " $it%" }.orEmpty()
        val host = event.host.ifBlank { "selected site" }
        val rahi = if (isFemale) "rahi" else "raha"
        val gaya = if (isFemale) "gayi" else "gaya"
        return when {
            lang.startsWith("mr") -> when (event.stage) {
                ScopedStage.LOCKED_DOMAIN -> "$host वर लॉक केले आहे."
                ScopedStage.FETCHING -> "$host वरून माहिती आणत आहे$pct."
                ScopedStage.PARSING -> "$host चे परिणाम तपासत आहे."
                ScopedStage.DOWNLOADING -> "$host वरून डाउनलोड सुरू आहे$pct."
                ScopedStage.VERIFYING -> "फाइलचा SHA-256 आणि साइज तपासत आहे."
                ScopedStage.READY_FOR_CONFIRM -> "डाउनलोड तयार आहे. कृपया स्क्रीनवर तपासून कन्फर्म करा."
                ScopedStage.BLOCKED -> if (event.blocker == ScopedBlocker.NOT_FOUND_IN_DOMAIN) {
                    "$host वर हे सापडले नाही. दुसऱ्या साइटवर गेलो नाही."
                } else {
                    "$host बाहेर रीडायरेक्ट आढळल्याने काम थांबवले."
                }
                ScopedStage.FAILED -> "टास्क पूर्ण झाले नाही: ${event.message.take(72)}"
                ScopedStage.CANCELLED -> "टास्क थांबवले."
            }
            lang.startsWith("hi") || lang.contains("hinglish") -> when (event.stage) {
                ScopedStage.LOCKED_DOMAIN -> "$host par lock kar diya hai."
                ScopedStage.FETCHING -> "$host se data la $rahi hoon$pct."
                ScopedStage.PARSING -> "$host ke results check kar $rahi hoon."
                ScopedStage.DOWNLOADING -> "$host se download chal raha hai$pct."
                ScopedStage.VERIFYING -> "File size aur SHA-256 verify kar $rahi hoon."
                ScopedStage.READY_FOR_CONFIRM -> "Download ready hai. Install ya open se pehle screen par confirm karo."
                ScopedStage.BLOCKED -> if (event.blocker == ScopedBlocker.NOT_FOUND_IN_DOMAIN) {
                    "$host par result nahi mila. Doosri site par nahi $gaya."
                } else {
                    "$host ke bahar redirect hua, isliye ruk $gaya."
                }
                ScopedStage.FAILED -> "Task fail ho gaya: ${event.message.take(72)}"
                ScopedStage.CANCELLED -> "Task cancel kar diya."
            }
            else -> when (event.stage) {
                ScopedStage.LOCKED_DOMAIN -> "Locked to $host."
                ScopedStage.FETCHING -> "Fetching from $host$pct."
                ScopedStage.PARSING -> "Parsing results from $host."
                ScopedStage.DOWNLOADING -> "Downloading from $host$pct."
                ScopedStage.VERIFYING -> "Verifying file size and SHA-256."
                ScopedStage.READY_FOR_CONFIRM -> "Download verified and ready. Please confirm on screen before opening."
                ScopedStage.BLOCKED -> if (event.blocker == ScopedBlocker.NOT_FOUND_IN_DOMAIN) {
                    "Nothing matched on $host. Staying on-domain."
                } else {
                    "Blocked off-domain redirect outside $host."
                }
                ScopedStage.FAILED -> "Task failed: ${event.message.take(72)}"
                ScopedStage.CANCELLED -> "Scoped task cancelled."
            }
        }
    }

    companion object {
        const val DEFAULT_MIN_GAP_MS = 2_500L
    }
}

/**
 * Singleton StateFlow publishing realtime [ProgressEvent] snapshots collected on
 * `Dispatchers.Main` via `collectAsStateWithLifecycle()`.
 */
object ScopedProgressPipeline {
    private val _progress = MutableStateFlow<ProgressEvent?>(null)
    val progress: StateFlow<ProgressEvent?> = _progress.asStateFlow()

    @Volatile
    private var listener: ((ProgressEvent) -> Unit)? = null

    fun setEventListener(onEvent: ((ProgressEvent) -> Unit)?) {
        listener = onEvent
    }

    fun emit(event: ProgressEvent) {
        _progress.value = event
        listener?.invoke(event)
    }

    fun clear(taskId: String? = null) {
        val current = _progress.value ?: return
        if (taskId == null || current.taskId == taskId) {
            _progress.value = null
        }
    }

    fun resetForTest() {
        _progress.value = null
        listener = null
    }
}
