package com.jarvis.assistant

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.live.GeminiLiveClient
import com.jarvis.assistant.live.PromptBuilder
import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.service.AssistantPhase
import com.jarvis.assistant.service.JarvisRuntimeState
import com.jarvis.assistant.ui.orb.OrbState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveVoiceBugFixesTest {

    @Before
    fun setUp() {
        JarvisRuntimeState.resetForTest()
    }

    @Test
    fun runtimeStateRoutesAllLifecyclePhases() {
        assertEquals(AssistantPhase.STANDBY, JarvisRuntimeState.state.value.phase)

        JarvisRuntimeState.setListening("listening")
        assertEquals(AssistantPhase.LISTENING, JarvisRuntimeState.state.value.phase)
        assertEquals(OrbState.LISTENING, JarvisRuntimeState.state.value.orbState)
        assertTrue(JarvisRuntimeState.state.value.updatedAtMs > 0L)

        JarvisRuntimeState.setExecuting("open_app", "executing open_app")
        assertEquals(AssistantPhase.EXECUTING, JarvisRuntimeState.state.value.phase)
        assertEquals("open_app", JarvisRuntimeState.state.value.activeTool)
        assertEquals("executing open_app", JarvisRuntimeState.state.value.statusText)

        JarvisRuntimeState.setSpeaking("speaking")
        assertEquals(AssistantPhase.SPEAKING, JarvisRuntimeState.state.value.phase)
        assertEquals(OrbState.SPEAKING, JarvisRuntimeState.state.value.orbState)

        JarvisRuntimeState.setAudioLevel(1.8f)
        assertEquals(1f, JarvisRuntimeState.state.value.audioLevel, 0.001f)

        JarvisRuntimeState.setDone("done")
        assertEquals(AssistantPhase.DONE, JarvisRuntimeState.state.value.phase)
        assertEquals(null, JarvisRuntimeState.state.value.activeTool)

        JarvisRuntimeState.setError("network error")
        assertEquals(AssistantPhase.ERROR, JarvisRuntimeState.state.value.phase)
        assertEquals("network error", JarvisRuntimeState.state.value.lastError)
        assertEquals(0f, JarvisRuntimeState.state.value.audioLevel, 0.001f)

        JarvisRuntimeState.fromOrbState(OrbState.THINKING, "thinking")
        assertEquals(AssistantPhase.THINKING, JarvisRuntimeState.state.value.phase)
        assertEquals(OrbState.THINKING, JarvisRuntimeState.state.value.orbState)
    }

    @Test
    fun liveSetupJsonLocksModelTemperatureAndVoiceName() {
        assertEquals("models/gemini-3.1-flash-live-preview", GeminiApiDiagnostics.LIVE_MODELS.first())
        assertEquals("models/gemini-3.1-flash-live-preview", GeminiLiveClient.LIVE_MODEL)

        for (voice in listOf(VoiceOption.CHARON, VoiceOption.PUCK, VoiceOption.AOEDE, VoiceOption.KORE)) {
            val root = GeminiLiveClient.buildSetupPayloadJson(
                voice = voice,
                systemInstruction = "VOICE & IDENTITY LOCK",
                includeTools = false,
                crowdMode = false
            )
            val setup = root.getAsJsonObject("setup")
            assertEquals("models/gemini-3.1-flash-live-preview", setup.get("model").asString)

            val genCfg = setup.getAsJsonObject("generationConfig")
            assertEquals(0.4, genCfg.get("temperature").asDouble, 0.0001)

            val lockedName = genCfg
                .getAsJsonObject("speechConfig")
                .getAsJsonObject("voiceConfig")
                .getAsJsonObject("prebuiltVoiceConfig")
                .get("voiceName").asString
            assertEquals(voice.voiceName, lockedName)
        }
    }

    @Test
    fun toolResponseJsonUsesExactCamelCaseAndPreservesIds() {
        val rawOutcome = JsonObject().apply {
            addProperty("ok", true)
            addProperty("status", "opened YouTube")
        }
        val json = GeminiLiveClient.buildToolResponseJson(
            callId = "call_abc_123",
            name = "open_app",
            responseObj = rawOutcome
        )

        assertTrue(json.contains("\"toolResponse\""))
        assertTrue(json.contains("\"functionResponses\""))
        assertFalse(json.contains("tool_response"))
        assertFalse(json.contains("function_responses"))

        val parsed = JsonParser.parseString(json).asJsonObject
        val fr = parsed
            .getAsJsonObject("toolResponse")
            .getAsJsonArray("functionResponses")[0].asJsonObject
        assertEquals("call_abc_123", fr.get("id").asString)
        assertEquals("open_app", fr.get("name").asString)
        assertEquals("opened YouTube", fr.getAsJsonObject("response").get("result").asString)
    }

    @Test
    fun promptBuilderPrependsStrictVoiceAndGenderLock() {
        val malePrompt = PromptBuilder.build(
            userName = "Vedant",
            language = "auto",
            persona = Persona.JARVIS,
            lockedVoice = VoiceOption.CHARON
        )
        assertTrue(malePrompt.startsWith("VOICE & IDENTITY LOCK"))
        assertTrue(malePrompt.contains("Charon (MALE)"))
        assertTrue(malePrompt.contains("kar raha hoon"))
        assertTrue(malePrompt.contains("MASCULINE"))

        val femalePrompt = PromptBuilder.build(
            userName = "Vedant",
            language = "auto",
            persona = Persona.MAYA,
            lockedVoice = VoiceOption.AOEDE
        )
        assertTrue(femalePrompt.startsWith("VOICE & IDENTITY LOCK"))
        assertTrue(femalePrompt.contains("Aoede (FEMALE)"))
        assertTrue(femalePrompt.contains("kar rahi hoon"))
        assertTrue(femalePrompt.contains("FEMININE"))
    }
}
