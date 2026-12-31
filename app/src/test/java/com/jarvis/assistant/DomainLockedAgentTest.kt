package com.jarvis.assistant

import com.jarvis.assistant.scoped.DomainLockPolicy
import com.jarvis.assistant.scoped.ProgressEvent
import com.jarvis.assistant.scoped.ScopedBlocker
import com.jarvis.assistant.scoped.ScopedHtmlParser
import com.jarvis.assistant.scoped.ScopedProgressPipeline
import com.jarvis.assistant.scoped.ScopedStage
import com.jarvis.assistant.scoped.ScopedTaskRequest
import com.jarvis.assistant.scoped.TaskMode
import com.jarvis.assistant.scoped.VoiceProgressThrottler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainLockedAgentTest {

    @After
    fun tearDown() {
        DomainLockPolicy.releaseLock()
        ScopedProgressPipeline.resetForTest()
    }

    @Test
    fun domainLockNormalizesHostsAndBlocksSpoofing() {
        assertEquals("github.com", DomainLockPolicy.normalizeHost("https://GitHub.COM:443/org/repo?tab=1"))
        assertEquals("docs.python.org", DomainLockPolicy.normalizeHost("docs.python.org."))
        assertEquals("example.com", DomainLockPolicy.normalizeHost("example.com:8443/docs"))
        assertNull(DomainLockPolicy.normalizeHost("https://github.com@evil.com/release.apk"))
        assertNull(DomainLockPolicy.normalizeHost("javascript:alert(1)"))
        assertNull(DomainLockPolicy.normalizeHost("data:text/html,<script>x</script>"))
        assertNull(DomainLockPolicy.normalizeHost("mailto:user@example.com"))
        assertNull(DomainLockPolicy.normalizeHost("intent://scan/#Intent;end"))
        assertNull(DomainLockPolicy.normalizeHost("tel:12345"))
        assertNull(DomainLockPolicy.normalizeHost("example.com:notaport"))
        assertNull(DomainLockPolicy.normalizeHost("file:///sdcard/test.apk"))
        assertNull(DomainLockPolicy.normalizeHost("   "))
    }

    @Test
    fun domainLockEnforcesExactAndDotBoundarySubdomains() {
        assertTrue(DomainLockPolicy.isAllowed("https://api.github.com/repos", "github.com", allowedSubdomains = true))
        assertTrue(DomainLockPolicy.isAllowed("https://github.com/vedant", "github.com", allowedSubdomains = false))
        assertFalse(DomainLockPolicy.isAllowed("https://api.github.com/repos", "github.com", allowedSubdomains = false))

        // Lookalike domains must ALWAYS be blocked.
        assertFalse(DomainLockPolicy.isAllowed("https://evil-github.com/app.apk", "github.com", allowedSubdomains = true))
        assertFalse(DomainLockPolicy.isAllowed("https://github.com.evil.net/app.apk", "github.com", allowedSubdomains = true))
    }

    @Test
    fun redirectValidationHardStopsOffDomainAndHttpDowngrades() {
        val req = ScopedTaskRequest(
            taskId = "t1",
            allowedHost = "f-droid.org",
            allowedSubdomains = true,
            mode = TaskMode.SOFTWARE_DOWNLOAD,
            queryOrUrl = "https://f-droid.org/packages/org.example/"
        )

        val (relUrl, relBlocker) = DomainLockPolicy.resolveAndValidateRedirect(
            baseUrl = "https://f-droid.org/packages/org.example/",
            locationHeader = "/repo/org.example_1.apk",
            request = req,
            requireHttps = true
        )
        assertEquals(ScopedBlocker.NONE, relBlocker)
        assertEquals("https://f-droid.org/repo/org.example_1.apk", relUrl)

        val (_, offBlocker) = DomainLockPolicy.resolveAndValidateRedirect(
            baseUrl = "https://f-droid.org/packages/",
            locationHeader = "https://mirror.evil.example/org.example_1.apk",
            request = req,
            requireHttps = true
        )
        assertEquals(ScopedBlocker.BLOCKED_DOMAIN, offBlocker)

        val (_, httpBlocker) = DomainLockPolicy.resolveAndValidateRedirect(
            baseUrl = "https://f-droid.org/packages/",
            locationHeader = "http://f-droid.org/repo/org.example_1.apk",
            request = req,
            requireHttps = true
        )
        assertEquals(ScopedBlocker.UNSAFE_SCHEME, httpBlocker)
    }

    @Test
    fun activeNavigationLockAndPiracyGuardWork() {
        val req = ScopedTaskRequest(
            taskId = "nav1",
            allowedHost = "docs.kotlinlang.org",
            allowedSubdomains = false,
            mode = TaskMode.RESEARCH,
            queryOrUrl = "coroutines"
        )
        DomainLockPolicy.activateLock(req)
        assertEquals(ScopedBlocker.NONE, DomainLockPolicy.checkActiveNavigation("https://docs.kotlinlang.org/docs/coroutines.html"))
        assertEquals(ScopedBlocker.BLOCKED_DOMAIN, DomainLockPolicy.checkActiveNavigation("https://stackoverflow.com/questions/1"))

        DomainLockPolicy.releaseLock("nav1")
        assertEquals(ScopedBlocker.NONE, DomainLockPolicy.checkActiveNavigation("https://stackoverflow.com/questions/1"))

        assertTrue(DomainLockPolicy.isPiracyOrTorrentText("magnet:?xt=urn:btih:abcdef"))
        assertTrue(DomainLockPolicy.isPiracyOrTorrentText("https://1337x.to/movie"))
        assertTrue(DomainLockPolicy.isPiracyOrTorrentText("download mod apk free"))
        assertFalse(DomainLockPolicy.isPiracyOrTorrentText("https://open.spotify.com/track/123"))
    }

    @Test
    fun htmlParserExtractsGroundedExcerptsSameDomainLinksAndMetadata() {
        val req = ScopedTaskRequest(
            taskId = "p1",
            allowedHost = "example.org",
            allowedSubdomains = true,
            mode = TaskMode.RESEARCH,
            queryOrUrl = "jarvis android kotlin"
        )
        val html = """
            <html>
              <head>
                <title>Jarvis Kotlin Guide</title>
                <meta property="og:title" content="Jarvis Kotlin Guide" />
                <meta property="og:description" content="Official Android Kotlin voice assistant docs." />
                <link rel="canonical" href="https://example.org/docs/jarvis" />
              </head>
              <body>
                <script>var secret = "ignore me";</script>
                <p>Jarvis runs cleanly on Android 13 devices using Kotlin and Jetpack Compose.</p>
                <a href="https://example.org/releases/jarvis-2.1.apk">Download Android APK</a>
                <a href="https://evil.com/jarvis-android.apk">Evil Mirror</a>
                <a href="/docs/kotlin-guide">Kotlin Guide</a>
              </body>
            </html>
        """.trimIndent()

        val (excerpts, confidence) = ScopedHtmlParser.extractGroundedExcerpts(html, "https://example.org/", "jarvis android kotlin")
        assertTrue(excerpts.isNotEmpty())
        assertTrue(confidence > 0.8)
        assertFalse(excerpts.first().snippet.contains("ignore me"))

        val (missExcerpts, missConfidence) = ScopedHtmlParser.extractGroundedExcerpts(html, "https://example.org/", "quantum toaster")
        assertTrue(missExcerpts.isEmpty())
        assertEquals(0.0, missConfidence, 0.001)

        val links = ScopedHtmlParser.extractSameDomainLinks(html, "https://example.org/", req, ScopedHtmlParser.tokenizeQuery("jarvis kotlin"))
        assertTrue(links.all { DomainLockPolicy.isAllowed(it, "example.org", true) })
        assertFalse(links.any { it.contains("evil.com") })

        val dlCandidate = ScopedHtmlParser.extractDownloadCandidateUrl(
            html,
            "https://example.org/",
            req.copy(mode = TaskMode.SOFTWARE_DOWNLOAD)
        )
        assertEquals("https://example.org/releases/jarvis-2.1.apk", dlCandidate)

        val meta = ScopedHtmlParser.extractMediaMetadata(html, "https://example.org/docs/jarvis")
        assertEquals("Jarvis Kotlin Guide", meta["title"])
        assertEquals("https://example.org/docs/jarvis", meta["canonical_url"])
    }

    @Test
    fun voiceProgressThrottlerRespectsCooldownAudioPlaybackAndGender() {
        var now = 10_000L
        val throttler = VoiceProgressThrottler(minGapMs = 2_500L, clockMs = { now })

        val locked = ProgressEvent("r1", ScopedStage.LOCKED_DOMAIN, "github.com", 5, "locked")
        assertTrue(throttler.shouldSpeak(locked, isAudioPlaying = false))

        // Too soon & audio is playing -> must NOT interrupt
        now = 10_800L
        val fetching = ProgressEvent("r1", ScopedStage.FETCHING, "github.com", 20, "fetching")
        assertFalse(throttler.shouldSpeak(fetching, isAudioPlaying = true))
        assertFalse(throttler.shouldSpeak(fetching, isAudioPlaying = false))

        // After 2.5s cooldown & idle audio -> allowed
        now = 13_000L
        assertTrue(throttler.shouldSpeak(fetching, isAudioPlaying = false))

        // Same stage within cooldown -> blocked
        now = 14_000L
        val fetching40 = ProgressEvent("r1", ScopedStage.FETCHING, "github.com", 40, "fetching")
        assertFalse(throttler.shouldSpeak(fetching40, isAudioPlaying = false))

        // Terminal stage bypasses cooldown once, even if audio playing
        now = 14_200L
        val blocked = ProgressEvent("r1", ScopedStage.BLOCKED, "github.com", null, "blocked", blocker = ScopedBlocker.BLOCKED_DOMAIN)
        assertTrue(throttler.shouldSpeak(blocked, isAudioPlaying = true))
        assertFalse(throttler.shouldSpeak(blocked, isAudioPlaying = true))

        // Gender lock in Hinglish milestones
        val femaleLine = throttler.formatMilestone(fetching, language = "hinglish", isFemale = true)
        val maleLine = throttler.formatMilestone(fetching, language = "hinglish", isFemale = false)
        assertTrue(femaleLine.contains("la rahi hoon"))
        assertTrue(maleLine.contains("la raha hoon"))
        assertTrue(throttler.formatMilestone(blocked, language = "mr").contains("थांबवले"))

        ScopedProgressPipeline.emit(blocked)
        assertNotNull(ScopedProgressPipeline.progress.value)
        ScopedProgressPipeline.clear("r1")
        assertNull(ScopedProgressPipeline.progress.value)
    }
}
