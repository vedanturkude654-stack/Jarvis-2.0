package com.jarvis.assistant

import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.routines.RoutineStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineModelsTest {

    @Test
    fun builtInRoutinesMatchNaturalEnglishAndHinglishTriggers() {
        val routines = RoutineStore.BUILT_IN_ROUTINES
        assertTrue(routines.size >= 6)

        val morning = routines.firstOrNull { it.matches("good morning jarvis") }
        assertNotNull(morning)
        assertEquals("morning", morning?.id)

        val focus = routines.firstOrNull { it.matches("start padhai mode") }
        assertNotNull(focus)
        assertEquals("focus", focus?.id)

        val bedtime = routines.firstOrNull { it.matches("so ja") }
        assertNotNull(bedtime)
        assertEquals("bedtime", bedtime?.id)
    }

    @Test
    fun routineSerializesAndDeserializesRoundTrip() {
        val original = RoutineStore.BUILT_IN_ROUTINES.first { it.id == "focus" }
        val json = original.toJson()
        val parsed = JarvisRoutine.fromJson(json)
        assertNotNull(parsed)
        assertEquals(original.id, parsed?.id)
        assertEquals(original.name, parsed?.name)
        assertEquals(original.steps.size, parsed?.steps?.size)
        assertEquals(original.triggers, parsed?.triggers)
    }
}
