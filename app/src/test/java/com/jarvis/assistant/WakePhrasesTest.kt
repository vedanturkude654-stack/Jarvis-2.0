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
        assertNull(WakePhrases.matchWakePhraseInPartial("jarvis", WakeLanguageMode.EN_US))
        assertNull(WakePhrases.matchWakePhraseInPartial("[unk]", WakeLanguageMode.EN_US))
        assertNull(WakePhrases.matchWakePhraseInPartial("random talk", WakeLanguageMode.EN_US))
        assertEquals("jarvis aik", WakePhrases.matchWakePhraseInPartial("jarvis aik", WakeLanguageMode.HINGLISH_MARATHI))
    }

    @Test
    fun dynamicWakeWordFollowsActivePersonality() {
        assertEquals("hey jarvis", WakePhrases.primaryPhraseFor(Persona.JARVIS))
        assertEquals("hey maya", WakePhrases.primaryPhraseFor(Persona.MAYA))
        assertEquals("hey friday", WakePhrases.primaryPhraseFor(Persona.FRIDAY))
        assertEquals("hey ultron", WakePhrases.primaryPhraseFor(Persona.ULTRON))
        assertEquals("hey venom", WakePhrases.primaryPhraseFor(Persona.VENOM))

        assertTrue(WakePhrases.isExactWakePhrase("hey maya", WakeLanguageMode.EN_US, Persona.MAYA))
        assertEquals("hey maya", WakePhrases.matchWakePhraseInPartial("hey maya", WakeLanguageMode.EN_US, Persona.MAYA))
        assertTrue(WakePhrases.isExactWakePhrase("hey friday", WakeLanguageMode.EN_US, Persona.FRIDAY))
        assertEquals("hey friday", WakePhrases.matchWakePhraseInPartial("ok hey friday", WakeLanguageMode.EN_US, Persona.FRIDAY))
        assertTrue(WakePhrases.isExactWakePhrase("sun maya", WakeLanguageMode.HINGLISH_MARATHI, Persona.MAYA))
        assertNull(WakePhrases.matchWakePhraseInPartial("maya", WakeLanguageMode.EN_US, Persona.MAYA))
    }

    @Test
    fun targetPersonaResolvesStrictAndNaturalSwitchCommands() {
        assertEquals(Persona.FRIDAY, WakePhrases.targetPersonaFor("activate friday"))
        assertEquals(Persona.MAYA, WakePhrases.targetPersonaFor("send maya"))
        assertEquals(Persona.MAYA, WakePhrases.targetPersonaFor("maya mode"))
        assertEquals(Persona.FRIDAY, WakePhrases.targetPersonaFor("switch to friday"))
        assertEquals(Persona.ULTRON, WakePhrases.targetPersonaFor("activate ultron"))
        assertNull(WakePhrases.targetPersonaFor("hey jarvis"))
    }
}
