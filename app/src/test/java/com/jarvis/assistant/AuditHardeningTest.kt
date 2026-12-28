package com.jarvis.assistant

import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.security.SensitiveTextRedactor
import com.jarvis.assistant.service.ServiceLogBuffer
import com.jarvis.assistant.tools.QuickCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditHardeningTest {

    @Test
    fun redactorMasksApiKeysTokensPasswordsAndOtps() {
        val raw = "Bearer eyJhbGciOiJIUzI1NiJ9 sk-proj9999999999 gsk_abc123456789 AIzaSySecret123456 ?key=abc123 password=MySecret!1"
        val safe = SensitiveTextRedactor.redact(raw)
        assertFalse(safe.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(safe.contains("sk-proj9999999999"))
        assertFalse(safe.contains("gsk_abc123456789"))
        assertFalse(safe.contains("AIzaSySecret123456"))
        assertFalse(safe.contains("MySecret!1"))
        assertFalse(safe.contains("?key=abc123"))

        val otpEn = SensitiveTextRedactor.redact("Your OTP is 482910. Do not share.")
        assertFalse(otpEn.contains("482910"))

        val otpHi = SensitiveTextRedactor.redact("आपका ओटीपी 739104 है")
        assertFalse(otpHi.contains("739104"))

        val normal = "Set alarm for 7 AM and save study note"
        assertEquals(normal, SensitiveTextRedactor.redact(normal))
    }

    @Test
    fun sensitiveNotificationDetectionBlocksOtpsButAllowsRegularMessages() {
        assertTrue(SensitiveTextRedactor.isSensitiveNotification("HDFC Alert", "Your OTP is 558812. Do not share."))
        assertTrue(SensitiveTextRedactor.isSensitiveNotification("Verify", "सत्यापन कोड: 991122"))
        assertTrue(SensitiveTextRedactor.isSensitiveNotification("Auth", "Your verification code is 443210"))
        assertFalse(SensitiveTextRedactor.isSensitiveNotification("Mom", "Dinner is ready at 8 PM"))
    }

    @Test
    fun containsSensitiveSecretBlocksKeysAndShortOtpInContext() {
        assertTrue(SensitiveTextRedactor.containsSensitiveSecret("my key is sk-live123456789"))
        assertTrue(SensitiveTextRedactor.containsSensitiveSecret("use gsk_secretkey12345"))
        assertTrue(SensitiveTextRedactor.containsSensitiveSecret("otp 491023"))
        assertTrue(SensitiveTextRedactor.containsSensitiveSecret("ओटीपी 9988"))
        assertFalse(SensitiveTextRedactor.containsSensitiveSecret("I prefer dark theme"))
    }

    @Test
    fun serviceLogBufferRedactsSecretsAutomatically() {
        ServiceLogBuffer.clear()
        ServiceLogBuffer.log("agent", "start goal=\"paste sk-supersecret123456 and otp 441122\"")
        val entry = ServiceLogBuffer.entries.value.lastOrNull()
        assertNotNull(entry)
        assertFalse(entry!!.message.contains("sk-supersecret123456"))
        assertFalse(entry.message.contains("441122"))
    }

    @Test
    fun basAndStopMatchWithoutFalsePositives() {
        assertTrue(QuickCommandParser.isStopPhrase("bas"))
        assertTrue(QuickCommandParser.isStopPhrase("bas!"))
        assertTrue(QuickCommandParser.isStopPhrase("बस"))
        assertTrue(QuickCommandParser.isStopPhrase("बस करो"))
        assertTrue(QuickCommandParser.isStopPhrase("ruko"))
        assertTrue(QuickCommandParser.isStopPhrase("थांब"))
        assertTrue(QuickCommandParser.isStopPhrase("stop"))
        assertTrue(QuickCommandParser.isStopPhrase("stop it"))

        // Crucial word-boundary false-positive guards!
        assertFalse(QuickCommandParser.isStopPhrase("play baseball highlights"))
        assertFalse(QuickCommandParser.isStopPhrase("explain basic physics"))
        assertFalse(QuickCommandParser.isStopPhrase("basketball score today"))
        assertFalse(QuickCommandParser.isStopPhrase("what is a bandana"))
    }

    @Test
    fun hindiMarathiHinglishDirectCommandsParseLocally() {
        val torchOn = QuickCommandParser.parseDirectCommand("torch chalu karo")
        assertEquals("set_flashlight", torchOn?.tool)
        assertEquals(true, torchOn?.args?.get("enabled")?.asBoolean)

        val torchOffMr = QuickCommandParser.parseDirectCommand("टॉर्च बंद कर")
        assertEquals("set_flashlight", torchOffMr?.tool)
        assertEquals(false, torchOffMr?.args?.get("enabled")?.asBoolean)

        val volHi = QuickCommandParser.parseDirectCommand("आवाज 70")
        assertEquals("set_volume", volHi?.tool)
        assertEquals(70, volHi?.args?.get("level")?.asInt)

        val brightHi = QuickCommandParser.parseDirectCommand("ब्राइटनेस 45")
        assertEquals("set_brightness", brightHi?.tool)
        assertEquals(45, brightHi?.args?.get("level")?.asInt)

        val batteryMr = QuickCommandParser.parseDirectCommand("बॅटरी किती आहे")
        assertEquals("get_device_status", batteryMr?.tool)

        val pauseHi = QuickCommandParser.parseDirectCommand("गाना रोको")
        assertEquals("media_control", pauseHi?.tool)
        assertEquals("pause", pauseHi?.args?.get("action")?.asString)

        val nextMr = QuickCommandParser.parseDirectCommand("पुढचं गाणं")
        assertEquals("media_control", nextMr?.tool)
        assertEquals("next", nextMr?.args?.get("action")?.asString)

        val timerMr = QuickCommandParser.parseDirectCommand("5 मिनिटांचा टायमर")
        assertEquals("set_timer", timerMr?.tool)
        assertEquals(300, timerMr?.args?.get("seconds")?.asInt)
    }

    @Test
    fun safetyPolicyCoversMultilingualConfirmations() {
        assertTrue(SafetyPolicy.requiresUserConfirmation("कॉल करा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("डिलीट करा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("पैसे पाठवा"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("bhejo"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("delete kar"))
        assertTrue(SafetyPolicy.requiresUserConfirmation("Call Mom"))
        assertFalse(SafetyPolicy.requiresUserConfirmation("Open Settings"))
    }
}
