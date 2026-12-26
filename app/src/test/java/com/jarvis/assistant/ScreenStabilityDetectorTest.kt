package com.jarvis.assistant

import com.jarvis.assistant.screen.ScreenStabilityDetector
import com.jarvis.assistant.screen.StabilityProbe
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenStabilityDetectorTest {

    @Test
    fun detectsLoadingSpinnersWithoutMisflaggingDropdownSpinner() {
        assertTrue(ScreenStabilityDetector.isLoadingNode("android.widget.ProgressBar"))
        assertTrue(ScreenStabilityDetector.isLoadingNode("androidx.compose.material3.CircularProgressIndicator"))
        assertTrue(ScreenStabilityDetector.isLoadingNode("androidx.swiperefreshlayout.widget.SwipeRefreshLayout"))
        assertTrue(ScreenStabilityDetector.isLoadingNode("android.widget.TextView", text = "Loading..."))
        assertTrue(ScreenStabilityDetector.isLoadingNode("android.widget.TextView", stateDesc = "लोड होत आहे"))
        assertTrue(ScreenStabilityDetector.isLoadingNode("android.view.View", hasIndeterminateRangeInfo = true))

        // Standard dropdown widget should NOT be treated as a loading spinner.
        assertFalse(ScreenStabilityDetector.isLoadingNode("android.widget.Spinner"))
        assertFalse(ScreenStabilityDetector.isLoadingNode("android.widget.TextView", text = "Hello world"))
    }

    @Test
    fun waitsUntilSpinnerClearsAndTextIsUnchangedAcrossThreeChecks() = runTest {
        val sequence = listOf(
            StabilityProbe("sig1", true, isLoading = true),
            StabilityProbe("sig1", true, isLoading = false),
            StabilityProbe("sig2", true, isLoading = false),
            StabilityProbe("sig2", true, isLoading = false),
            StabilityProbe("sig2", true, isLoading = false)
        )
        var idx = 0
        var fakeTime = 0L
        val (probe, timedOut) = ScreenStabilityDetector.waitUntilStable(
            timeoutMs = 8_000L,
            pollIntervalMs = 350L,
            requiredStableChecks = 3,
            clockMs = { fakeTime },
            sleepMs = { ms -> fakeTime += ms }
        ) {
            sequence[idx++].also { }
        }
        assertFalse(timedOut)
        assertEquals("sig2", probe.signature)
        assertEquals(5, idx)
    }

    @Test
    fun timesOutAfterEightSecondsWhenScreenKeepsLoading() = runTest {
        var fakeTime = 0L
        val (probe, timedOut) = ScreenStabilityDetector.waitUntilStable(
            timeoutMs = 8_000L,
            pollIntervalMs = 500L,
            requiredStableChecks = 3,
            clockMs = { fakeTime },
            sleepMs = { ms -> fakeTime += ms }
        ) {
            StabilityProbe("loading", false, isLoading = true)
        }
        assertTrue(timedOut)
        assertTrue(probe.isLoading)
        assertTrue(fakeTime >= 8_000L)
    }
}
