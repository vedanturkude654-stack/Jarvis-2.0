package com.jarvis.assistant.scoped

import androidx.compose.runtime.Immutable

/** Supported modes for domain-locked autonomous web operations. */
enum class TaskMode {
    RESEARCH,
    SOFTWARE_DOWNLOAD,
    MEDIA_LOOKUP
}

/** Realtime lifecycle stages emitted by the Domain-Locked Agent engine. */
enum class ScopedStage(val label: String) {
    LOCKED_DOMAIN("locked"),
    FETCHING("fetching"),
    PARSING("parsing"),
    DOWNLOADING("downloading"),
    VERIFYING("verifying"),
    READY_FOR_CONFIRM("ready"),
    BLOCKED("blocked"),
    FAILED("failed"),
    CANCELLED("cancelled");

    val isTerminal: Boolean
        get() = this == BLOCKED || this == FAILED || this == CANCELLED || this == READY_FOR_CONFIRM

    val isActive: Boolean
        get() = this == LOCKED_DOMAIN || this == FETCHING || this == PARSING ||
            this == DOWNLOADING || this == VERIFYING
}

/** Explicit blocker/error codes emitted instead of silently jumping off-domain. */
enum class ScopedBlocker(val code: String) {
    NONE("none"),
    BLOCKED_DOMAIN("BLOCKED_DOMAIN"),
    NOT_FOUND_IN_DOMAIN("NOT_FOUND_IN_DOMAIN"),
    INVALID_URL("INVALID_URL"),
    UNSAFE_SCHEME("UNSAFE_SCHEME"),
    NETWORK_OFFLINE("NETWORK_OFFLINE"),
    STORAGE_UNAVAILABLE("STORAGE_UNAVAILABLE"),
    CANCELLED("CANCELLED"),
    DOWNLOAD_FAILED("DOWNLOAD_FAILED")
}

/** Request contract defining the strict host allowlist for a scoped agent task. */
@Immutable
data class ScopedTaskRequest(
    val taskId: String,
    val allowedHost: String,
    val allowedSubdomains: Boolean = true,
    val mode: TaskMode,
    val queryOrUrl: String,
    val maxSteps: Int = 20
)

/** Verified download metadata shown inside the mandatory user confirmation sheet before opening/installing. */
@Immutable
data class VerifiedDownloadArtifact(
    val taskId: String,
    val downloadId: Long,
    val fileName: String,
    val host: String,
    val sourceUrl: String,
    val mediaStoreUri: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val isInstallablePackage: Boolean
)

/** Realtime progress snapshot emitted into [ScopedProgressPipeline.progress]. */
@Immutable
data class ProgressEvent(
    val taskId: String,
    val stage: ScopedStage,
    val host: String,
    val progressPercent: Int? = null,
    val message: String,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val blocker: ScopedBlocker = ScopedBlocker.NONE,
    val pendingConfirm: VerifiedDownloadArtifact? = null,
    val resultSummary: String? = null,
    val deepLinkUrl: String? = null
)

/** Single grounded snippet extracted strictly from inside the allowed host. */
data class GroundedExcerpt(
    val title: String,
    val url: String,
    val snippet: String
)

/** Structured return value from scoped agent execution tools. */
data class ScopedTaskResult(
    val ok: Boolean,
    val taskId: String,
    val mode: TaskMode,
    val allowedHost: String,
    val blocker: ScopedBlocker = ScopedBlocker.NONE,
    val confidence: Double = 0.0,
    val summary: String,
    val excerpts: List<GroundedExcerpt> = emptyList(),
    val download: VerifiedDownloadArtifact? = null,
    val deepLinkUrl: String? = null,
    val metadata: Map<String, String> = emptyMap()
)
