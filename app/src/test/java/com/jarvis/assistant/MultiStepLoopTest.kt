package com.jarvis.assistant

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.planner.CompactScreenState
import com.jarvis.assistant.planner.LoopDecision
import com.jarvis.assistant.planner.LoopState
import com.jarvis.assistant.planner.MultiStepLoopController
import com.jarvis.assistant.planner.RawUiNode
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.ScreenStateCompactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiStepLoopTest {

    @Test
    fun compactorAppliesAllRulesAndExtractsChromeUrl() {
        val longText = "A".repeat(140)
        // Build a 17-level deep chain to verify MAX_DEPTH = 14 truncation.
        var deep: RawUiNode = RawUiNode(
            text = "too deep",
            className = "android.widget.TextView",
            left = 0, top = 0, right = 100, bottom = 50
        )
        repeat(16) {
            deep = RawUiNode(
                className = "android.widget.FrameLayout",
                left = 0, top = 0, right = 1080, bottom = 2400,
                children = listOf(deep)
            )
        }

        // Build 30 children to verify MAX_CHILDREN_PER_CONTAINER = 24 cap.
        val manyChildren = (0 until 30).map { i ->
            RawUiNode(
                text = "item $i",
                className = "android.widget.Button",
                left = 0, top = i * 40, right = 400, bottom = i * 40 + 36,
                clickable = true
            )
        }

        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            left = 0, top = 0, right = 1080, bottom = 2400,
            children = listOf(
                // Invisible zero-signal node -> must be dropped.
                RawUiNode(visible = false, className = "android.view.View", left = 0, top = 0, right = 50, bottom = 50),
                // Pure layout wrapper around Chrome URL bar -> wrapper collapsed, URL bar kept.
                RawUiNode(
                    className = "android.widget.LinearLayout",
                    left = 0, top = 0, right = 1080, bottom = 120,
                    children = listOf(
                        RawUiNode(
                            text = "https://example.com/search",
                            className = "android.widget.EditText",
                            left = 100, top = 20, right = 900, bottom = 100,
                            clickable = true,
                            editable = true,
                            viewId = "com.android.chrome:id/url_bar"
                        )
                    )
                ),
                // Overly long text -> truncated at 80 chars.
                RawUiNode(text = longText, className = "android.widget.TextView", left = 0, top = 120, right = 800, bottom = 180),
                // Password node -> never expose raw text.
                RawUiNode(
                    text = "super-secret-value",
                    className = "android.widget.EditText",
                    left = 0, top = 200, right = 800, bottom = 260,
                    editable = true,
                    isPassword = true
                ),
                RawUiNode(className = "android.widget.LinearLayout", left = 0, top = 300, right = 1080, bottom = 2000, children = manyChildren),
                deep
            )
        )

        // Pass without triggering the password gate on the container so we inspect element masking.
        val nonPasswordRoot = root.copy(children = root.children.filterNot { it.isPassword })
        val state = ScreenStateCompactor.compact("com.android.chrome", listOf(nonPasswordRoot))

        assertTrue(state.isChrome)
        assertTrue(state.truncated)
        assertEquals("https://example.com/search", state.pageUrl)
        assertTrue(state.elements.none { it.className == "FrameLayout" || it.className == "LinearLayout" })
        assertTrue(state.elements.none { it.text == "too deep" })
        assertTrue(state.elements.all { it.text.length <= ScreenStateCompactor.MAX_TEXT_LENGTH })
        val itemCount = state.elements.count { it.text.startsWith("item ") }
        assertEquals(ScreenStateCompactor.MAX_CHILDREN_PER_CONTAINER, itemCount)

        val promptBlock = state.formatUntrustedPromptBlock()
        assertTrue(promptBlock.startsWith(CompactScreenState.UNTRUSTED_START))
        assertTrue(promptBlock.endsWith(CompactScreenState.UNTRUSTED_END))

        // Verify password node inside tree triggers the sensitive user gate so screen isn't sent to AI.
        val blockedState = ScreenStateCompactor.compact("com.android.chrome", listOf(root))
        assertEquals("password", blockedState.blockedReason)
    }

    @Test
    fun loopControllerStopsAfterThreeUnchangedScreensAndMaxSteps() {
        val controller = MultiStepLoopController(maxSteps = 25, maxUnchangedSteps = 3)
        assertFalse(controller.recordScreenProgress("sig-a"))
        assertFalse(controller.recordScreenProgress("sig-b")) // changed -> reset
        assertFalse(controller.recordScreenProgress("sig-b")) // 1 unchanged
        assertFalse(controller.recordScreenProgress("sig-b")) // 2 unchanged
        assertTrue(controller.recordScreenProgress("sig-b"))  // 3 unchanged -> stop
        assertEquals(LoopState.STOPPED_NO_PROGRESS, controller.state)

        controller.reset()
        assertFalse(controller.shouldStopMaxSteps(24))
        assertTrue(controller.shouldStopMaxSteps(25))
        assertEquals(LoopState.STOPPED_MAX_STEPS, controller.state)
    }

    @Test
    fun deduplicationCacheReturnsCachedResultAndWarnsNotToRepeat() {
        val controller = MultiStepLoopController()
        val argsA = JsonObject().apply { addProperty("b", 2); addProperty("a", 1) }
        val argsB = JsonObject().apply { addProperty("a", 1); addProperty("b", 2) } // different key order
        val result = JsonObject().apply { addProperty("ok", true); addProperty("status", "alarm_set") }

        assertNull(controller.checkDuplicateCall("set_alarm", argsA))
        controller.cacheToolResult("set_alarm", argsA, result)

        val cached = controller.checkDuplicateCall("set_alarm", argsB)
        assertNotNull(cached)
        assertTrue(cached!!.get("duplicate_call_cached").asBoolean)
        assertTrue(cached.get("notice").asString.contains("Do not repeat", ignoreCase = true))

        // Observation tools must NOT be deduplicated.
        controller.cacheToolResult("inspect_screen", JsonObject(), result)
        assertNull(controller.checkDuplicateCall("inspect_screen", JsonObject()))
    }

    @Test
    fun unhandledToolErrorFeedsBackOnceThenStops() {
        val controller = MultiStepLoopController()
        assertFalse(controller.recordUnhandledToolError("download_file")) // feed back once
        assertTrue(controller.recordUnhandledToolError("download_file"))  // second failure -> stop
        assertEquals(LoopState.STOPPED_ERROR, controller.state)
    }

    @Test
    fun preservesThoughtSignatureAndParallelFunctionResponseOrder() {
        val modelParts = JsonArray().apply {
            add(JsonObject().apply {
                add("functionCall", JsonObject().apply {
                    addProperty("id", "c1")
                    addProperty("name", "open_app")
                    add("args", JsonObject().apply { addProperty("name", "WhatsApp") })
                })
                addProperty("thought_signature", "SIG_PARALLEL_FIRST_123")
            })
            add(JsonObject().apply {
                add("functionCall", JsonObject().apply {
                    addProperty("id", "c2")
                    addProperty("name", "wait")
                    add("args", JsonObject())
                })
            })
        }

        val preserved = MultiStepLoopController.preserveModelParts(modelParts)
        assertTrue(MultiStepLoopController.hasThoughtSignature(preserved))
        assertEquals("SIG_PARALLEL_FIRST_123", preserved[0].asJsonObject.get("thought_signature").asString)

        val calls = listOf(
            preserved[0].asJsonObject.getAsJsonObject("functionCall"),
            preserved[1].asJsonObject.getAsJsonObject("functionCall")
        )
        val results = listOf(
            JsonObject().apply { addProperty("ok", true); addProperty("step", 1) },
            JsonObject().apply { addProperty("ok", true); addProperty("step", 2) }
        )
        val content = MultiStepLoopController.buildParallelFunctionResponsesContent(calls, results)
        assertEquals("user", content.get("role").asString)
        val respParts = content.getAsJsonArray("parts")
        assertEquals(2, respParts.size())
        assertEquals("open_app", respParts[0].asJsonObject.getAsJsonObject("functionResponse").get("name").asString)
        assertEquals("c1", respParts[0].asJsonObject.getAsJsonObject("functionResponse").get("id").asString)
        assertEquals("wait", respParts[1].asJsonObject.getAsJsonObject("functionResponse").get("name").asString)
        assertEquals("c2", respParts[1].asJsonObject.getAsJsonObject("functionResponse").get("id").asString)
    }

    @Test
    fun parsesStructuredJsonLoopDecisionsAndBoundsCenter() {
        val completed = MultiStepLoopController.parseLoopDecision("""```json
{"status": "COMPLETED", "summary": "Found John in WhatsApp"}
```""")
        assertTrue(completed is LoopDecision.Completed)
        assertEquals("Found John in WhatsApp", (completed as LoopDecision.Completed).summary)

        assertTrue(MultiStepLoopController.parseLoopDecision("""{"status": "IN_PROGRESS", "action": "NONE"}""") is LoopDecision.Wait)

        val actions = MultiStepLoopController.parseLoopDecision(
            """{"status": "IN_PROGRESS", "actions": [{"type": "CLICK", "x": 540, "y": 1200}, {"type": "SET_TEXT", "text": "hello", "submit": true}]}"""
        )
        assertTrue(actions is LoopDecision.Actions)
        val list = (actions as LoopDecision.Actions).actions
        assertEquals(2, list.size)
        assertEquals("CLICK", list[0].type)
        assertEquals(540f, list[0].x)
        assertEquals("SET_TEXT", list[1].type)
        assertEquals("hello", list[1].text)
        assertTrue(list[1].submit)

        val (cx, cy) = MultiStepLoopController.boundsCenter(100, 200, 500, 600)
        assertEquals(300f, cx)
        assertEquals(400f, cy)
    }

    @Test
    fun blocksCryptoAppsInSafetyPolicy() {
        assertTrue(SafetyPolicy.isBlockedApp("io.metamask", "MetaMask"))
        assertTrue(SafetyPolicy.isBlockedApp("com.coinbase.android", "Coinbase"))
        assertTrue(SafetyPolicy.isBlockedApp("com.binance.dev", "Binance"))
        assertTrue(SafetyPolicy.isBlockedApp("com.wallet.crypto.trustapp", "Trust Wallet"))
        assertFalse(SafetyPolicy.isBlockedApp("com.android.chrome", "Chrome"))
    }
}
