package com.jarvis.assistant

import com.jarvis.assistant.data.WakeLanguageMode
import com.jarvis.assistant.data.WakePhrases
import com.jarvis.assistant.persona.Persona
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhrasesTest {

    @Test
    fun exactWakePhrasesMatchByLanguageMode() {
        assertTrue(WakePhrases.isExactWakePhrase("hey jarvis", WakeLanguageMode.EN_US))
        assertTrue(WakePhrases.isExactWakePhrase("  OKAY   Jarvis  ", WakeLanguageMode.EN_US))
        assertFalse(WakePhrases.isExactWakePhrase("are jarvis", WakeLanguageMode.EN_US))
        assertTrue(WakePhrases.isExactWakePhrase("are jarvis", WakeLanguageMode.HINGLISH_MARATHI))
        assertTrue(WakePhrases.isExactWakePhrase("sun jarvis", WakeLanguageMode.HINGLISH_MARATHI))
    }

    @Test
    fun partialWakeMatchingTriggersWithoutWaitingForSilence() {
        assertEquals("hey jarvis", WakePhrases.matchWakePhraseInPartial("hey jarvis", WakeLanguageMode.EN_US))
        assertEquals("activate friday", WakePhrases.matchWakePhraseInPartial("um activate friday", WakeLanguageMode.EN_US))
        assertEquals("jarvis", WakePhrases.matchWakePhraseInPartial("jarvis", WakeLanguageMode.EN_US))
        assertNull(WakePhrases.matchWakePhraseInPartial("[unk]", WakeLanguageMode.EN_US))
        assertNull(WakePhrases.matchWakePhraseInPartial("random talk", WakeLanguageMode.EN_US))
        assertEquals("jarvis aik", WakePhrases.matchWakePhraseInPartial("jarvis aik", WakeLanguageMode.HINGLISH_MARATHI))
    }

    @Test
    fun targetPersonaResolvesStrictSendAndActivateCommands() {
        assertEquals(Persona.FRIDAY, WakePhrases.targetPersonaFor("activate friday"))
        assertEquals(Persona.MAYA, WakePhrases.targetPersonaFor("send maya"))
        assertEquals(Persona.ULTRON, WakePhrases.targetPersonaFor("activate ultron"))
        assertNull(WakePhrases.targetPersonaFor("hey jarvis"))
    }
}
