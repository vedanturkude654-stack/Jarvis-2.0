package com.jarvis.assistant

import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.persona.PersonaRouter
import com.jarvis.assistant.persona.PersonalityConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaRouterTest {

    @Test
    fun allFivePersonalitiesPresentInSingleConfigWithUniqueWakeWords() {
        val specs = PersonalityConfig.ALL
        assertEquals(5, specs.size)
        val personas = specs.map { it.persona }.toSet()
        assertTrue(personas.containsAll(listOf(Persona.JARVIS, Persona.MAYA, Persona.FRIDAY, Persona.ULTRON, Persona.VENOM)))
        val primaryWakes = specs.map { it.primaryWakePhrase }.toSet()
        assertEquals(5, primaryWakes.size)
        // Verify honesty rule is present in every personality system prompt.
        specs.forEach { spec ->
            assertTrue(
                "${spec.displayName} prompt must state AI honesty",
                spec.systemPrompt.contains("AI", ignoreCase = true)
            )
            assertNotNull(spec.voice)
        }
    }

    @Test
    fun switchesPersonalityInEnglishHindiAndMarathi() {
        val router = PersonaRouter(cooldownMs = 0L)
        assertEquals(Persona.MAYA, router.detectRequestedPersona("Maya mode"))
        assertEquals(Persona.FRIDAY, router.detectRequestedPersona("switch to FRIDAY"))
        assertEquals(Persona.JARVIS, router.detectRequestedPersona("activate Jarvis"))
        assertEquals(Persona.ULTRON, router.detectRequestedPersona("send Ultron"))
        assertEquals(Persona.VENOM, router.detectRequestedPersona("talk to Venom"))

        // Hindi / Hinglish
        assertEquals(Persona.MAYA, router.detectRequestedPersona("माया मोड"))
        assertEquals(Persona.FRIDAY, router.detectRequestedPersona("फ्राइडे को बुलाओ"))
        assertEquals(Persona.MAYA, router.detectRequestedPersona("maya se baat karo"))

        // Marathi
        assertEquals(Persona.FRIDAY, router.detectRequestedPersona("फ्रायडे सुरू कर"))
        assertEquals(Persona.MAYA, router.detectRequestedPersona("माया चालू कर"))

        // Normal conversation should not switch
        assertNull(router.detectRequestedPersona("what is the weather today"))
        assertNull(router.detectRequestedPersona("remind me next Friday"))
    }
}
