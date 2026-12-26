package com.jarvis.assistant

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.AgentTaskRunner
import com.jarvis.assistant.planner.StepState
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.planner.TaskProgress
import com.jarvis.assistant.planner.TaskStepProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskRunnerTest {

    @Test
    fun producesClearHumanLabelsForToolSteps() {
        assertEquals(
            "Open YouTube",
            AgentTaskRunner.humanLabelFor("open_app", JsonObject().apply { addProperty("name", "YouTube") })
        )
        assertEquals(
            "Set media volume to 40%",
            AgentTaskRunner.humanLabelFor("set_volume", JsonObject().apply {
                addProperty("stream", "media")
                addProperty("level", 40)
            })
        )
        assertEquals(
            "Turn flashlight off",
            AgentTaskRunner.humanLabelFor("set_flashlight", JsonObject().apply { addProperty("enabled", false) })
        )
        assertEquals(
            "WhatsApp to Mom",
            AgentTaskRunner.humanLabelFor("send_whatsapp_message", JsonObject().apply { addProperty("target", "Mom") })
        )
        assertEquals(
            "Save note \"Study plan\"",
            AgentTaskRunner.humanLabelFor("create_note", JsonObject().apply { addProperty("title", "Study plan") })
        )
        assertEquals(
            "Play Kesariya",
            AgentTaskRunner.humanLabelFor("play_music", JsonObject().apply { addProperty("query", "Kesariya") })
        )
        assertEquals(
            "Set music app to Spotify",
            AgentTaskRunner.humanLabelFor("set_music_app", JsonObject().apply { addProperty("app_name", "Spotify") })
        )
    }

    @Test
    fun taskPlannerReplacesDynamicAgentStepLists() {
        val planner = TaskPlanner()
        val dynamic = TaskProgress(
            goal = "Set 7 AM alarm and save study note",
            steps = listOf(
                TaskStepProgress(0, "Set alarm 7:00", StepState.DONE, "alarm_set"),
                TaskStepProgress(1, "Save note \"Study\"", StepState.RUNNING)
            ),
            isRunning = true
        )
        planner.replaceProgress(dynamic)
        val current = planner.progress.value!!
        assertEquals(2, current.steps.size)
        assertEquals(1, current.completedCount)
        assertTrue(current.isRunning)
    }
}
