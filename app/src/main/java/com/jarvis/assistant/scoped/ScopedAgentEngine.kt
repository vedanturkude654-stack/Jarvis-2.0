package com.jarvis.assistant.scoped

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.jarvis.assistant.service.ServiceLogBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Domain-Locked Web Research, Verified Software Download, and Media Metadata engine.
 *
 * Guarantees:
 * - Zero silent off-domain redirects: manual OkHttp redirect handling (`followRedirects = false`)
 *   validates every hop with [DomainLockPolicy] before issuing the next request.
 * - Uses Android `DownloadManager` + `MediaStore` streaming SHA-256 verification on Android 13+
 *   (no legacy storage permissions, respects Doze / Battery Saver).
 * - Blocks auto-install behind a mandatory user confirmation sheet ([ScopedStage.READY_FOR_CONFIRM]).
 * - Immediate cancellation via [cancelScopedTask] aborts active HTTP calls, downloads, and loops.
 */
class ScopedAgentEngine(
    context: Context,
    private val httpClient: OkHttpClient = defaultNoRedirectClient()
) {
    private val appContext = context.applicationContext

    private class ActiveHandle(
        val cancelled: AtomicBoolean = AtomicBoolean(false),
        @Volatile var activeCall: Call? = null,
        @Volatile var downloadId: Long? = null,
        @Volatile var host: String = ""
    )

    private val activeTasks = ConcurrentHashMap<String, ActiveHandle>()

    /** Immediately aborts active HTTP calls, DownloadManager jobs, and step loops for [taskId]. */
    fun cancelScopedTask(taskId: String): Boolean {
        val targetId = taskId.trim()
        if (targetId.isEmpty() || targetId.equals("all", ignoreCase = true)) {
            var any = false
            activeTasks.keys.toList().forEach { id ->
                if (cancelSingle(id)) any = true
            }
            DomainLockPolicy.releaseLock()
            if (!any) {
                val cur = ScopedProgressPipeline.progress.value
                if (cur != null && cur.stage.isActive) {
                    emit(cur.taskId, ScopedStage.CANCELLED, cur.host, null, "Cancelled by user.", ScopedBlocker.CANCELLED)
                    any = true
                }
            }
            return any
        }
        return cancelSingle(targetId)
    }

    private fun cancelSingle(taskId: String): Boolean {
        val handle = activeTasks.remove(taskId)
        DomainLockPolicy.releaseLock(taskId)
        if (handle != null) {
            handle.cancelled.set(true)
            runCatching { handle.activeCall?.cancel() }
            handle.downloadId?.let { dlId ->
                runCatching {
                    val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    dm.remove(dlId)
                }
            }
            emit(taskId, ScopedStage.CANCELLED, handle.host, null, "Cancelled by user.", ScopedBlocker.CANCELLED)
            ServiceLogBuffer.log("scoped", "cancelled task=$taskId")
            return true
        }
        val cur = ScopedProgressPipeline.progress.value
        if (cur != null && cur.taskId == taskId && cur.stage.isActive) {
            emit(taskId, ScopedStage.CANCELLED, cur.host, null, "Cancelled by user.", ScopedBlocker.CANCELLED)
            return true
        }
        return false
    }

    /** Runs grounded web research strictly inside [request.allowedHost]. */
    suspend fun scopedWebResearch(request: ScopedTaskRequest): ScopedTaskResult = withContext(Dispatchers.IO) {
        val normalizedHost = DomainLockPolicy.normalizeHost(request.allowedHost)
            ?: return@withContext blockedResult(request, request.allowedHost, ScopedBlocker.INVALID_URL, "Invalid allowedHost.")
        val lockedRequest = request.copy(
            allowedHost = normalizedHost,
            maxSteps = request.maxSteps.coerceIn(1, MAX_ALLOWED_STEPS)
        )
        if (!isNetworkAvailable()) {
            emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "No internet connection.", ScopedBlocker.NETWORK_OFFLINE)
            return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NETWORK_OFFLINE, "No internet connection.")
        }

        val handle = ActiveHandle(host = normalizedHost)
        activeTasks[lockedRequest.taskId] = handle
        DomainLockPolicy.activateLock(lockedRequest)
        try {
            emit(lockedRequest.taskId, ScopedStage.LOCKED_DOMAIN, normalizedHost, 5, "Locked strictly to $normalizedHost")
            val (initialUrl, initBlocker) = DomainLockPolicy.buildInitialUrl(lockedRequest)
            if (initialUrl == null || initBlocker != ScopedBlocker.NONE) {
                emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "Blocked off-domain URL.", initBlocker)
                return@withContext blockedResult(lockedRequest, normalizedHost, initBlocker, "Initial URL is outside $normalizedHost.")
            }

            val queryTokens = ScopedHtmlParser.tokenizeQuery(lockedRequest.queryOrUrl)
            val queue = ArrayDeque<String>().apply { add(initialUrl) }
            val visited = mutableSetOf<String>()
            val allExcerpts = mutableListOf<GroundedExcerpt>()
            var bestConfidence = 0.0
            val maxPages = lockedRequest.maxSteps.coerceAtMost(MAX_RESEARCH_PAGES)

            while (queue.isNotEmpty() && visited.size < maxPages) {
                ensureNotCancelled(handle)
                val targetUrl = queue.removeFirst()
                if (!visited.add(targetUrl)) continue

                val pct = (15 + (visited.size * 65) / maxPages).coerceAtMost(85)
                emit(lockedRequest.taskId, ScopedStage.FETCHING, normalizedHost, pct, "Fetching page ${visited.size}/$maxPages")
                val fetched = fetchTextStrict(targetUrl, lockedRequest, handle)
                if (fetched.blocker != ScopedBlocker.NONE) {
                    val stage = if (fetched.blocker == ScopedBlocker.CANCELLED) ScopedStage.CANCELLED else ScopedStage.BLOCKED
                    emit(lockedRequest.taskId, stage, normalizedHost, null, fetched.errorMessage, fetched.blocker)
                    return@withContext blockedResult(lockedRequest, normalizedHost, fetched.blocker, fetched.errorMessage)
                }

                emit(lockedRequest.taskId, ScopedStage.PARSING, normalizedHost, (pct + 10).coerceAtMost(95), "Parsing ${fetched.finalUrl.take(60)}")
                val (excerpts, confidence) = ScopedHtmlParser.extractGroundedExcerpts(
                    html = fetched.body,
                    pageUrl = fetched.finalUrl,
                    query = lockedRequest.queryOrUrl,
                    maxExcerpts = 3
                )
                if (excerpts.isNotEmpty()) {
                    allExcerpts.addAll(excerpts)
                    if (confidence > bestConfidence) bestConfidence = confidence
                    if (bestConfidence >= 0.85 && allExcerpts.size >= 3) break
                }
                if (visited.size < maxPages) {
                    val nextLinks = ScopedHtmlParser.extractSameDomainLinks(
                        html = fetched.body,
                        baseUrl = fetched.finalUrl,
                        request = lockedRequest,
                        queryTokens = queryTokens,
                        limit = 3
                    )
                    nextLinks.forEach { if (it !in visited && it !in queue) queue.addLast(it) }
                }
            }

            if (allExcerpts.isEmpty()) {
                val msg = "No matching content found inside $normalizedHost."
                emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, msg, ScopedBlocker.NOT_FOUND_IN_DOMAIN)
                return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NOT_FOUND_IN_DOMAIN, msg)
            }

            val topExcerpts = allExcerpts.distinctBy { it.snippet }.take(5)
            val summary = topExcerpts.joinToString(" | ") { it.snippet.take(120) }.take(420)
            emit(
                taskId = lockedRequest.taskId,
                stage = ScopedStage.READY_FOR_CONFIRM,
                host = normalizedHost,
                progressPercent = 100,
                message = "Found ${topExcerpts.size} grounded excerpt(s) on $normalizedHost",
                resultSummary = summary,
                deepLinkUrl = topExcerpts.first().url
            )
            ScopedTaskResult(
                ok = true,
                taskId = lockedRequest.taskId,
                mode = TaskMode.RESEARCH,
                allowedHost = normalizedHost,
                confidence = bestConfidence,
                summary = summary,
                excerpts = topExcerpts,
                deepLinkUrl = topExcerpts.first().url
            )
        } catch (ce: CancellationException) {
            emit(lockedRequest.taskId, ScopedStage.CANCELLED, normalizedHost, null, "Cancelled.", ScopedBlocker.CANCELLED)
            throw ce
        } catch (t: Throwable) {
            val msg = t.message?.take(120) ?: t::class.java.simpleName
            emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, msg, ScopedBlocker.DOWNLOAD_FAILED)
            blockedResult(lockedRequest, normalizedHost, ScopedBlocker.DOWNLOAD_FAILED, msg)
        } finally {
            activeTasks.remove(lockedRequest.taskId)
            DomainLockPolicy.releaseLock(lockedRequest.taskId)
        }
    }

    /**
     * Downloads a file strictly from [request.allowedHost] via `DownloadManager`, verifies size and
     * streaming SHA-256 via `MediaStore`, and halts at `READY_FOR_CONFIRM` (never auto-installs).
     */
    suspend fun scopedSoftwareDownload(request: ScopedTaskRequest): ScopedTaskResult = withContext(Dispatchers.IO) {
        val normalizedHost = DomainLockPolicy.normalizeHost(request.allowedHost)
            ?: return@withContext blockedResult(request, request.allowedHost, ScopedBlocker.INVALID_URL, "Invalid allowedHost.")
        val lockedRequest = request.copy(
            allowedHost = normalizedHost,
            mode = TaskMode.SOFTWARE_DOWNLOAD,
            maxSteps = request.maxSteps.coerceIn(1, MAX_ALLOWED_STEPS)
        )
        if (!isNetworkAvailable()) {
            emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "No internet connection.", ScopedBlocker.NETWORK_OFFLINE)
            return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NETWORK_OFFLINE, "No internet connection.")
        }

        val handle = ActiveHandle(host = normalizedHost)
        activeTasks[lockedRequest.taskId] = handle
        DomainLockPolicy.activateLock(lockedRequest)
        try {
            emit(lockedRequest.taskId, ScopedStage.LOCKED_DOMAIN, normalizedHost, 5, "Locked strictly to $normalizedHost")
            val (initialUrl, initBlocker) = DomainLockPolicy.buildInitialUrl(lockedRequest)
            if (initialUrl == null || initBlocker != ScopedBlocker.NONE) {
                emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "Download URL must stay on HTTPS inside $normalizedHost.", initBlocker)
                return@withContext blockedResult(lockedRequest, normalizedHost, initBlocker, "Download URL blocked outside $normalizedHost.")
            }

            // If user supplied a landing page rather than a direct file URL, look up a download link strictly on allowedHost.
            var downloadUrl = initialUrl
            if (!ScopedHtmlParser.isDirectDownloadUrl(initialUrl)) {
                emit(lockedRequest.taskId, ScopedStage.FETCHING, normalizedHost, 12, "Checking $normalizedHost for official download link")
                val fetched = fetchTextStrict(initialUrl, lockedRequest, handle, requireHttps = true)
                if (fetched.blocker != ScopedBlocker.NONE) {
                    val stage = if (fetched.blocker == ScopedBlocker.CANCELLED) ScopedStage.CANCELLED else ScopedStage.BLOCKED
                    emit(lockedRequest.taskId, stage, normalizedHost, null, fetched.errorMessage, fetched.blocker)
                    return@withContext blockedResult(lockedRequest, normalizedHost, fetched.blocker, fetched.errorMessage)
                }
                emit(lockedRequest.taskId, ScopedStage.PARSING, normalizedHost, 20, "Finding download file on $normalizedHost")
                val candidate = ScopedHtmlParser.extractDownloadCandidateUrl(fetched.body, fetched.finalUrl, lockedRequest)
                if (candidate == null) {
                    val msg = "No direct HTTPS download link found on $normalizedHost."
                    emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, msg, ScopedBlocker.NOT_FOUND_IN_DOMAIN)
                    return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NOT_FOUND_IN_DOMAIN, msg)
                }
                downloadUrl = candidate
            }

            // Manual-redirect preflight guarantees EVERY hop stays strictly inside allowedHost
            // before handing the final verified URL to Android DownloadManager.
            emit(lockedRequest.taskId, ScopedStage.VERIFYING, normalizedHost, 25, "Checking redirects stay inside $normalizedHost")
            val (verifiedFinalUrl, redirectBlocker, resolvedMime) = resolveDownloadRedirectsStrict(downloadUrl, lockedRequest, handle)
            if (verifiedFinalUrl == null || redirectBlocker != ScopedBlocker.NONE) {
                val stage = if (redirectBlocker == ScopedBlocker.CANCELLED) ScopedStage.CANCELLED else ScopedStage.BLOCKED
                val msg = when (redirectBlocker) {
                    ScopedBlocker.CANCELLED -> "Cancelled."
                    ScopedBlocker.BLOCKED_DOMAIN -> "Blocked off-domain redirect outside $normalizedHost."
                    else -> "Could not verify download URL on $normalizedHost."
                }
                emit(lockedRequest.taskId, stage, normalizedHost, null, msg, redirectBlocker)
                return@withContext blockedResult(lockedRequest, normalizedHost, redirectBlocker, msg)
            }

            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: run {
                    emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, "DownloadManager unavailable.", ScopedBlocker.STORAGE_UNAVAILABLE)
                    return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.STORAGE_UNAVAILABLE, "DownloadManager unavailable.")
                }

            val fileName = deriveSafeFileName(verifiedFinalUrl, resolvedMime)
            val isPowerSave = isBatterySaverActive()
            val dmReq = DownloadManager.Request(Uri.parse(verifiedFinalUrl)).apply {
                setTitle(fileName)
                setDescription("Verified domain-locked download from $normalizedHost")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(false)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                resolvedMime?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
            }

            ensureNotCancelled(handle)
            val downloadId = runCatching { dm.enqueue(dmReq) }.getOrElse { err ->
                val msg = "Download storage unavailable: ${err.message?.take(60) ?: err::class.java.simpleName}"
                emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, msg, ScopedBlocker.STORAGE_UNAVAILABLE)
                return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.STORAGE_UNAVAILABLE, msg)
            }
            handle.downloadId = downloadId
            val noteSuffix = if (isPowerSave) " (Battery Saver active)" else ""
            emit(lockedRequest.taskId, ScopedStage.DOWNLOADING, normalizedHost, 30, "Downloading $fileName$noteSuffix")

            val completedUri = awaitDownloadCompletion(dm, downloadId, lockedRequest, handle, normalizedHost, fileName)
                ?: return@withContext blockedResult(
                    lockedRequest,
                    normalizedHost,
                    if (handle.cancelled.get()) ScopedBlocker.CANCELLED else ScopedBlocker.DOWNLOAD_FAILED,
                    if (handle.cancelled.get()) "Download cancelled." else "Download did not complete."
                )

            emit(lockedRequest.taskId, ScopedStage.VERIFYING, normalizedHost, 92, "Computing SHA-256 checksum...")
            val verified = verifyDownloadedArtifact(
                taskId = lockedRequest.taskId,
                downloadId = downloadId,
                uri = completedUri,
                fallbackName = fileName,
                fallbackMime = resolvedMime,
                host = normalizedHost,
                sourceUrl = verifiedFinalUrl
            ) ?: run {
                emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, "Failed to verify downloaded file via MediaStore.", ScopedBlocker.STORAGE_UNAVAILABLE)
                return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.STORAGE_UNAVAILABLE, "Could not inspect downloaded file.")
            }

            val summary = "Verified ${verified.fileName} (${formatBytes(verified.sizeBytes)}) from $normalizedHost. SHA-256: ${verified.sha256Hex.take(16)}… Awaiting your confirmation."
            emit(
                taskId = lockedRequest.taskId,
                stage = ScopedStage.READY_FOR_CONFIRM,
                host = normalizedHost,
                progressPercent = 100,
                message = "Ready for confirmation — auto-install blocked.",
                pendingConfirm = verified,
                resultSummary = summary,
                deepLinkUrl = verified.sourceUrl
            )
            ScopedTaskResult(
                ok = true,
                taskId = lockedRequest.taskId,
                mode = TaskMode.SOFTWARE_DOWNLOAD,
                allowedHost = normalizedHost,
                confidence = 1.0,
                summary = summary,
                download = verified,
                deepLinkUrl = verified.sourceUrl
            )
        } catch (ce: CancellationException) {
            handle.downloadId?.let { dlId ->
                runCatching { (appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(dlId) }
            }
            emit(lockedRequest.taskId, ScopedStage.CANCELLED, normalizedHost, null, "Cancelled.", ScopedBlocker.CANCELLED)
            throw ce
        } catch (t: Throwable) {
            val msg = t.message?.take(120) ?: t::class.java.simpleName
            emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, msg, ScopedBlocker.DOWNLOAD_FAILED)
            blockedResult(lockedRequest, normalizedHost, ScopedBlocker.DOWNLOAD_FAILED, msg)
        } finally {
            activeTasks.remove(lockedRequest.taskId)
            DomainLockPolicy.releaseLock(lockedRequest.taskId)
        }
    }

    /** Looks up media metadata strictly inside [request.allowedHost], blocking piracy/torrent mirrors. */
    suspend fun scopedMediaLookup(request: ScopedTaskRequest): ScopedTaskResult = withContext(Dispatchers.IO) {
        val normalizedHost = DomainLockPolicy.normalizeHost(request.allowedHost)
            ?: return@withContext blockedResult(request, request.allowedHost, ScopedBlocker.INVALID_URL, "Invalid allowedHost.")
        if (DomainLockPolicy.isPiracyOrTorrentText(normalizedHost) || DomainLockPolicy.isPiracyOrTorrentText(request.queryOrUrl)) {
            val msg = "Blocked: piracy or torrent sources are not allowed."
            emit(request.taskId, ScopedStage.BLOCKED, normalizedHost, null, msg, ScopedBlocker.BLOCKED_DOMAIN)
            return@withContext blockedResult(request, normalizedHost, ScopedBlocker.BLOCKED_DOMAIN, msg)
        }
        val lockedRequest = request.copy(
            allowedHost = normalizedHost,
            mode = TaskMode.MEDIA_LOOKUP,
            maxSteps = request.maxSteps.coerceIn(1, MAX_ALLOWED_STEPS)
        )
        if (!isNetworkAvailable()) {
            emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "No internet connection.", ScopedBlocker.NETWORK_OFFLINE)
            return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NETWORK_OFFLINE, "No internet connection.")
        }

        val handle = ActiveHandle(host = normalizedHost)
        activeTasks[lockedRequest.taskId] = handle
        DomainLockPolicy.activateLock(lockedRequest)
        try {
            emit(lockedRequest.taskId, ScopedStage.LOCKED_DOMAIN, normalizedHost, 10, "Locked strictly to $normalizedHost")
            val (initialUrl, initBlocker) = DomainLockPolicy.buildInitialUrl(lockedRequest)
            if (initialUrl == null || initBlocker != ScopedBlocker.NONE) {
                emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, "Blocked off-domain media URL.", initBlocker)
                return@withContext blockedResult(lockedRequest, normalizedHost, initBlocker, "Media URL is outside $normalizedHost.")
            }

            emit(lockedRequest.taskId, ScopedStage.FETCHING, normalizedHost, 35, "Fetching metadata from $normalizedHost")
            val fetched = fetchTextStrict(initialUrl, lockedRequest, handle)
            if (fetched.blocker != ScopedBlocker.NONE) {
                val stage = if (fetched.blocker == ScopedBlocker.CANCELLED) ScopedStage.CANCELLED else ScopedStage.BLOCKED
                emit(lockedRequest.taskId, stage, normalizedHost, null, fetched.errorMessage, fetched.blocker)
                return@withContext blockedResult(lockedRequest, normalizedHost, fetched.blocker, fetched.errorMessage)
            }

            emit(lockedRequest.taskId, ScopedStage.PARSING, normalizedHost, 75, "Extracting media metadata")
            val meta = ScopedHtmlParser.extractMediaMetadata(fetched.body, fetched.finalUrl)
            val canonical = meta["canonical_url"]?.takeIf {
                DomainLockPolicy.validateNavigation(it, lockedRequest) == ScopedBlocker.NONE
            } ?: fetched.finalUrl

            val title = meta["title"].orEmpty()
            val trimmedInput = lockedRequest.queryOrUrl.trim()
            val inputIsDirectUrl = trimmedInput.contains("://") ||
                (trimmedInput.contains('.') && !trimmedInput.contains(' '))
            val queryTokens = if (inputIsDirectUrl) emptySet() else ScopedHtmlParser.tokenizeQuery(trimmedInput)
            val haystack = (title + " " + meta["description"].orEmpty()).lowercase(Locale.ROOT)
            val hitCount = if (queryTokens.isEmpty()) 1 else queryTokens.count { haystack.contains(it) }
            if (title.isBlank() || (queryTokens.isNotEmpty() && hitCount == 0)) {
                val msg = "Media title not found inside $normalizedHost."
                emit(lockedRequest.taskId, ScopedStage.BLOCKED, normalizedHost, null, msg, ScopedBlocker.NOT_FOUND_IN_DOMAIN)
                return@withContext blockedResult(lockedRequest, normalizedHost, ScopedBlocker.NOT_FOUND_IN_DOMAIN, msg)
            }

            val summary = buildString {
                append(title)
                meta["duration"]?.let { append(" · $it") }
                meta["description"]?.takeIf { it.isNotBlank() }?.let { append(" — ${it.take(140)}") }
            }
            emit(
                taskId = lockedRequest.taskId,
                stage = ScopedStage.READY_FOR_CONFIRM,
                host = normalizedHost,
                progressPercent = 100,
                message = "Found on $normalizedHost: ${title.take(64)}",
                resultSummary = summary,
                deepLinkUrl = canonical
            )
            ScopedTaskResult(
                ok = true,
                taskId = lockedRequest.taskId,
                mode = TaskMode.MEDIA_LOOKUP,
                allowedHost = normalizedHost,
                confidence = if (queryTokens.isEmpty()) 0.7 else (0.4 + 0.55 * (hitCount.toDouble() / queryTokens.size)),
                summary = summary,
                deepLinkUrl = canonical,
                metadata = meta
            )
        } catch (ce: CancellationException) {
            emit(lockedRequest.taskId, ScopedStage.CANCELLED, normalizedHost, null, "Cancelled.", ScopedBlocker.CANCELLED)
            throw ce
        } catch (t: Throwable) {
            val msg = t.message?.take(120) ?: t::class.java.simpleName
            emit(lockedRequest.taskId, ScopedStage.FAILED, normalizedHost, null, msg, ScopedBlocker.DOWNLOAD_FAILED)
            blockedResult(lockedRequest, normalizedHost, ScopedBlocker.DOWNLOAD_FAILED, msg)
        } finally {
            activeTasks.remove(lockedRequest.taskId)
            DomainLockPolicy.releaseLock(lockedRequest.taskId)
        }
    }

    /**
     * Opens a user-confirmed verified download via Android's system viewer or system package installer.
     * Always relies on Android's native UI for final install permission/confirmation.
     */
    fun openConfirmedArtifact(artifact: VerifiedDownloadArtifact): Boolean {
        val uri = runCatching { Uri.parse(artifact.mediaStoreUri) }.getOrNull() ?: return false
        val mime = if (artifact.isInstallablePackage) {
            "application/vnd.android.package-archive"
        } else {
            artifact.mimeType.ifBlank { "*/*" }
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private data class FetchResult(
        val finalUrl: String = "",
        val body: String = "",
        val blocker: ScopedBlocker = ScopedBlocker.NONE,
        val errorMessage: String = ""
    )

    private fun fetchTextStrict(
        startUrl: String,
        request: ScopedTaskRequest,
        handle: ActiveHandle,
        requireHttps: Boolean = false
    ): FetchResult {
        var currentUrl = startUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (handle.cancelled.get()) {
                return FetchResult(blocker = ScopedBlocker.CANCELLED, errorMessage = "Cancelled.")
            }
            val navBlocker = DomainLockPolicy.validateNavigation(currentUrl, request, requireHttps)
            if (navBlocker != ScopedBlocker.NONE) {
                return FetchResult(
                    finalUrl = currentUrl,
                    blocker = navBlocker,
                    errorMessage = "Blocked navigation outside ${request.allowedHost}."
                )
            }
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "JarvisAndroid/2.1 (DomainLockedAgent)")
                .get()
                .build()
            val call = httpClient.newCall(req)
            handle.activeCall = call
            try {
                call.execute().use { res ->
                    if (res.code in REDIRECT_CODES) {
                        val loc = res.header("Location")
                        val (nextUrl, rBlocker) = DomainLockPolicy.resolveAndValidateRedirect(
                            currentUrl, loc, request, requireHttps
                        )
                        if (nextUrl == null || rBlocker != ScopedBlocker.NONE) {
                            return FetchResult(
                                finalUrl = nextUrl.orEmpty(),
                                blocker = rBlocker,
                                errorMessage = "Blocked off-domain redirect outside ${request.allowedHost}."
                            )
                        }
                        currentUrl = nextUrl
                        return@use
                    }
                    if (!res.isSuccessful) {
                        return FetchResult(
                            finalUrl = currentUrl,
                            blocker = ScopedBlocker.NOT_FOUND_IN_DOMAIN,
                            errorMessage = "HTTP ${res.code} on ${request.allowedHost}."
                        )
                    }
                    val stream = res.body?.byteStream() ?: return FetchResult(finalUrl = currentUrl, body = "")
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        if (handle.cancelled.get()) {
                            return FetchResult(blocker = ScopedBlocker.CANCELLED, errorMessage = "Cancelled.")
                        }
                        val read = stream.read(buf)
                        if (read <= 0) break
                        val allowed = (MAX_TEXT_BYTES - total).coerceAtMost(read)
                        if (allowed > 0) {
                            out.write(buf, 0, allowed)
                            total += allowed
                        }
                        if (total >= MAX_TEXT_BYTES) break
                    }
                    return FetchResult(
                        finalUrl = currentUrl,
                        body = out.toString(Charsets.UTF_8.name())
                    )
                }
            } catch (io: java.io.IOException) {
                if (handle.cancelled.get()) {
                    return FetchResult(blocker = ScopedBlocker.CANCELLED, errorMessage = "Cancelled.")
                }
                throw io
            } finally {
                if (handle.activeCall === call) handle.activeCall = null
            }
        }
        return FetchResult(finalUrl = currentUrl, blocker = ScopedBlocker.BLOCKED_DOMAIN, errorMessage = "Too many redirects.")
    }

    private fun resolveDownloadRedirectsStrict(
        startUrl: String,
        request: ScopedTaskRequest,
        handle: ActiveHandle
    ): Triple<String?, ScopedBlocker, String?> {
        var currentUrl = startUrl
        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (handle.cancelled.get()) return Triple(null, ScopedBlocker.CANCELLED, null)
            val navBlocker = DomainLockPolicy.validateNavigation(currentUrl, request, requireHttps = true)
            if (navBlocker != ScopedBlocker.NONE) return Triple(null, navBlocker, null)
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "JarvisAndroid/2.1 (DomainLockedAgent)")
                .head()
                .build()
            val call = httpClient.newCall(req)
            handle.activeCall = call
            try {
                call.execute().use { res ->
                    if (res.code in REDIRECT_CODES) {
                        val (nextUrl, rBlocker) = DomainLockPolicy.resolveAndValidateRedirect(
                            currentUrl, res.header("Location"), request, requireHttps = true
                        )
                        if (nextUrl == null || rBlocker != ScopedBlocker.NONE) {
                            return Triple(null, rBlocker, null)
                        }
                        currentUrl = nextUrl
                        return@use
                    }
                    // Some servers return 405 on HEAD; fall back to proceeding if domain is verified.
                    val mime = res.header("Content-Type")?.substringBefore(';')?.trim()
                    if (res.isSuccessful || res.code == 405) {
                        return Triple(currentUrl, ScopedBlocker.NONE, mime)
                    }
                    return Triple(null, ScopedBlocker.NOT_FOUND_IN_DOMAIN, mime)
                }
            } catch (io: java.io.IOException) {
                if (handle.cancelled.get()) {
                    return Triple(null, ScopedBlocker.CANCELLED, null)
                }
                throw io
            } finally {
                if (handle.activeCall === call) handle.activeCall = null
            }
        }
        return Triple(null, ScopedBlocker.BLOCKED_DOMAIN, null)
    }

    private suspend fun awaitDownloadCompletion(
        dm: DownloadManager,
        downloadId: Long,
        request: ScopedTaskRequest,
        handle: ActiveHandle,
        host: String,
        fileName: String
    ): Uri? {
        val startMs = System.currentTimeMillis()
        while (System.currentTimeMillis() - startMs < DOWNLOAD_TIMEOUT_MS) {
            ensureNotCancelled(handle)
            val query = DownloadManager.Query().setFilterById(downloadId)
            val cursor = dm.query(query)
            if (cursor == null || !cursor.moveToFirst()) {
                cursor?.close()
                delay(350)
                continue
            }
            cursor.use { c ->
                val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val bytesSoFar = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val totalBytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                when (status) {
                    DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> {
                        val pct = if (totalBytes > 0L) {
                            (30 + ((bytesSoFar * 60L) / totalBytes).toInt()).coerceIn(30, 90)
                        } else null
                        val statusWord = if (status == DownloadManager.STATUS_PAUSED) "Paused" else "Downloading"
                        emit(request.taskId, ScopedStage.DOWNLOADING, host, pct, "$statusWord $fileName (${formatBytes(bytesSoFar)})")
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        return dm.getUriForDownloadedFile(downloadId)
                    }
                    DownloadManager.STATUS_FAILED -> {
                        emit(request.taskId, ScopedStage.FAILED, host, null, "DownloadManager failed for $fileName.", ScopedBlocker.DOWNLOAD_FAILED)
                        return null
                    }
                }
            }
            delay(400)
        }
        emit(request.taskId, ScopedStage.FAILED, host, null, "Download timed out.", ScopedBlocker.DOWNLOAD_FAILED)
        return null
    }

    private fun verifyDownloadedArtifact(
        taskId: String,
        downloadId: Long,
        uri: Uri,
        fallbackName: String,
        fallbackMime: String?,
        host: String,
        sourceUrl: String
    ): VerifiedDownloadArtifact? {
        val resolver = appContext.contentResolver
        var resolvedName = fallbackName
        var sizeBytes = -1L
        var mime = fallbackMime.orEmpty()

        runCatching {
            resolver.query(
                uri,
                arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val mimeIdx = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { resolvedName = it }
                    if (sizeIdx >= 0) sizeBytes = c.getLong(sizeIdx)
                    if (mimeIdx >= 0) c.getString(mimeIdx)?.takeIf { it.isNotBlank() }?.let { mime = it }
                }
            }
        }

        val digest = MessageDigest.getInstance("SHA-256")
        var countedBytes = 0L
        val okRead = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16_384)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                    countedBytes += n
                }
                true
            } ?: false
        }.getOrDefault(false)
        if (!okRead) return null

        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
        val finalSize = if (sizeBytes > 0L) sizeBytes else countedBytes
        val ext = resolvedName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (mime.isBlank() && ext.isNotBlank()) {
            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext).orEmpty()
        }
        val isApk = ext == "apk" || mime.equals("application/vnd.android.package-archive", ignoreCase = true)

        return VerifiedDownloadArtifact(
            taskId = taskId,
            downloadId = downloadId,
            fileName = resolvedName,
            host = host,
            sourceUrl = sourceUrl,
            mediaStoreUri = uri.toString(),
            mimeType = mime.ifBlank { "application/octet-stream" },
            sizeBytes = finalSize,
            sha256Hex = shaHex,
            isInstallablePackage = isApk
        )
    }

    private suspend fun ensureNotCancelled(handle: ActiveHandle) {
        currentCoroutineContext().ensureActive()
        if (handle.cancelled.get()) throw CancellationException("Scoped task cancelled")
    }

    private fun isNetworkAvailable(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    private fun isBatterySaverActive(): Boolean = runCatching {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && pm.isPowerSaveMode
    }.getOrDefault(false)

    private fun deriveSafeFileName(url: String, mime: String?): String {
        val pathLast = url.substringBefore('?').substringBefore('#').substringAfterLast('/').trim()
        val sanitized = pathLast.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
        if (sanitized.isNotBlank() && sanitized.contains('.')) return sanitized
        val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.takeIf { it.isNotBlank() } ?: "bin"
        return "jarvis_download_${System.currentTimeMillis()}.$ext"
    }

    private fun emit(
        taskId: String,
        stage: ScopedStage,
        host: String,
        progressPercent: Int?,
        message: String,
        blocker: ScopedBlocker = ScopedBlocker.NONE,
        pendingConfirm: VerifiedDownloadArtifact? = null,
        resultSummary: String? = null,
        deepLinkUrl: String? = null
    ) {
        ScopedProgressPipeline.emit(
            ProgressEvent(
                taskId = taskId,
                stage = stage,
                host = host,
                progressPercent = progressPercent,
                message = message,
                blocker = blocker,
                pendingConfirm = pendingConfirm,
                resultSummary = resultSummary,
                deepLinkUrl = deepLinkUrl
            )
        )
    }

    private fun blockedResult(
        request: ScopedTaskRequest,
        host: String,
        blocker: ScopedBlocker,
        summary: String
    ): ScopedTaskResult = ScopedTaskResult(
        ok = false,
        taskId = request.taskId,
        mode = request.mode,
        allowedHost = host,
        blocker = blocker,
        summary = summary
    )

    companion object {
        private const val MAX_ALLOWED_STEPS = 20
        private const val MAX_RESEARCH_PAGES = 5
        private const val MAX_REDIRECT_HOPS = 5
        private const val MAX_TEXT_BYTES = 1_048_576
        private const val DOWNLOAD_TIMEOUT_MS = 180_000L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun defaultNoRedirectClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        fun formatBytes(bytes: Long): String = when {
            bytes < 0L -> "unknown size"
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(Locale.US, bytes / 1024.0)} KB"
            else -> "${"%.2f".format(Locale.US, bytes / (1024.0 * 1024.0))} MB"
        }
    }
}
