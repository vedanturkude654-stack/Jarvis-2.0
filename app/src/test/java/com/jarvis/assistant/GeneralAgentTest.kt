package com.jarvis.assistant

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.AgentTaskRunner
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.ScreenElement
import com.jarvis.assistant.planner.ScreenSnapshot
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.tools.QuickCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneralAgentTest {

    @Test
    fun detectsOtpCaptchaPasswordAndPaymentGatesWithoutFalsePositives() {
        assertEquals("captcha", SafetyPolicy.detectSensitiveUserGate("com.android.chrome", "Please verify you are human - reCAPTCHA"))
        assertEquals("captcha", SafetyPolicy.detectSensitiveUserGate("com.android.chrome", "I'm not a robot"))
        assertEquals("captcha", SafetyPolicy.detectSensitiveUserGate("com.android.chrome", "कॅप्चा पूर्ण करा"))

        assertEquals("otp", SafetyPolicy.detectSensitiveUserGate("com.example.shop", "Enter OTP sent to your mobile"))
        assertEquals("otp", SafetyPolicy.detectSensitiveUserGate("com.example.shop", "6-digit verification code"))
        assertEquals("otp", SafetyPolicy.detectSensitiveUserGate("com.example.shop", "ओटीपी टाका"))

        assertEquals("password", SafetyPolicy.detectSensitiveUserGate("com.example.app", "Enter your password to continue"))
        assertEquals("password", SafetyPolicy.detectSensitiveUserGate("com.example.app", "Enter UPI PIN"))
        assertEquals("password", SafetyPolicy.detectSensitiveUserGate("com.bitwarden.mobile", "Vault"))

        assertEquals("payment", SafetyPolicy.detectSensitiveUserGate("com.example.shop", "Proceed to pay · Credit Card · CVV"))
        assertEquals("payment", SafetyPolicy.detectSensitiveUserGate("com.example.shop", "Place order · Payment method"))
        assertEquals("payment", SafetyPolicy.detectSensitiveUserGate("com.phonepe.app", "Home"))

        val passwordSnap = ScreenSnapshot(
            snapshotId = 1L,
            packageName = "com.example.app",
            elements = listOf(
                ScreenElement(1, "password_field", "input", true, true, false, false, true, true, "pwd", "0,0,100,50")
            ),
            isLoading = false
        )
        assertEquals("password", SafetyPolicy.detectSensitiveUserGate(passwordSnap))

        // Normal everyday pages must NOT trigger sensitive user gates.
        assertNull(SafetyPolicy.detectSensitiveUserGate("com.android.settings", "Display · Brightness · Dark theme · Sound"))
        assertNull(SafetyPolicy.detectSensitiveUserGate("com.google.android.youtube", "Search videos · Subscriptions · Library"))
        assertNull(SafetyPolicy.detectSensitiveUserGate("com.example.notes", "Shopping list: milk, bread, pineapple"))
    }

    @Test
    fun validatesDownloadUrlsAndBlocksExecutables() {
        assertTrue(SafetyPolicy.isSafeDownloadUrl("https://example.com/files/notes.pdf").first)
        assertTrue(SafetyPolicy.isSafeDownloadUrl("http://example.com/photo.png?token=abc").first)

        assertFalse(SafetyPolicy.isSafeDownloadUrl("").first)
        assertEquals("blocked_url_scheme", SafetyPolicy.isSafeDownloadUrl("javascript:alert(1)").second)
        assertEquals("blocked_url_scheme", SafetyPolicy.isSafeDownloadUrl("file:///etc/passwd").second)
        assertEquals("blocked_executable_download", SafetyPolicy.isSafeDownloadUrl("https://evil.example/app.apk").second)
        assertEquals("blocked_executable_download", SafetyPolicy.isSafeDownloadUrl("https://evil.example/setup.exe?v=2").second)
        assertEquals("blocked_executable_download", SafetyPolicy.isSafeDownloadUrl("https://evil.example/run.sh").second)
    }

    @Test
    fun taskPlannerStopsStrictlyAfterTwoFailedTries() {
        val planner = TaskPlanner()
        assertFalse(planner.recordFailure("tap:Submit"))
        assertTrue(planner.recordFailure("tap:Submit"))

        planner.clearFailure("tap:Submit")
        assertFalse(planner.recordFailure("tap:Submit"))

        assertFalse(planner.recordConsecutiveFailure())
        assertTrue(planner.recordConsecutiveFailure())
        planner.resetConsecutiveFailures()
        assertFalse(planner.recordConsecutiveFailure())
    }

    @Test
    fun recognizesMultilingualResumePhrases() {
        assertTrue(QuickCommandParser.isResumePhrase("done"))
        assertTrue(QuickCommandParser.isResumePhrase("I'm done."))
        assertTrue(QuickCommandParser.isResumePhrase("continue"))
        assertTrue(QuickCommandParser.isResumePhrase("हो गया"))
        assertTrue(QuickCommandParser.isResumePhrase("झालं"))
        assertTrue(QuickCommandParser.isResumePhrase("pudhe ja"))
        assertFalse(QuickCommandParser.isResumePhrase("play kesariya song"))
        assertFalse(QuickCommandParser.isResumePhrase("open youtube"))
    }

    @Test
    fun confirmsHighRiskBookingPostingBuyingAndDeletingActions() {
        assertTrue(SafetyPolicy.requiresUserConfirmation("Post now"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("Submit order"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("Confirm purchase"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("Delete forever"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("खरेदी करा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("पेमेंट करा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("बुक करा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("ऑर्डर"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("पोस्ट"))
        assertFalse(SafetyPolicy.requiresUserConfirmation("Open settings"))
    }

    @Test
    fun producesLabelsForNewGeneralTools() {
        assertEquals(
            "Download syllabus.pdf",
            AgentTaskRunner.humanLabelFor("download_file", JsonObject().apply { addProperty("filename", "syllabus.pdf") })
        )
        assertEquals("Ask user for details", AgentTaskRunner.humanLabelFor("ask_user", JsonObject()))
        assertEquals("Open website", AgentTaskRunner.humanLabelFor("open_url", JsonObject()))
    }
}
