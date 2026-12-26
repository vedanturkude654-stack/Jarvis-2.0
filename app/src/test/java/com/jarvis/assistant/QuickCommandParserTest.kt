package com.jarvis.assistant

import com.jarvis.assistant.tools.QuickCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickCommandParserTest {

    @Test
    fun parsesFlashlightVolumeAndTimer() {
        val flashOn = QuickCommandParser.parseDirectCommand("turn on flashlight")
        assertNotNull(flashOn)
        assertEquals("set_flashlight", flashOn?.tool)
        assertTrue(flashOn?.args?.get("enabled")?.asBoolean == true)

        val vol = QuickCommandParser.parseDirectCommand("set ring volume to 35%")
        assertNotNull(vol)
        assertEquals("set_volume", vol?.tool)
        assertEquals(35, vol?.args?.get("level")?.asInt)
        assertEquals("ring", vol?.args?.get("stream")?.asString)

        val timer = QuickCommandParser.parseDirectCommand("timer 5 min")
        assertNotNull(timer)
        assertEquals("set_timer", timer?.tool)
        assertEquals(300, timer?.args?.get("seconds")?.asInt)
    }

    @Test
    fun parsesNavigationMediaMathSettingsAndStatus() {
        val nav = QuickCommandParser.parseDirectCommand("navigate to Pune Station")
        assertEquals("navigate_to", nav?.tool)
        assertEquals("Pune Station", nav?.args?.get("destination")?.asString)

        val play = QuickCommandParser.parseDirectCommand("play lofi beats")
        assertEquals("play_music", play?.tool)
        assertEquals("lofi beats", play?.args?.get("query")?.asString)

        val prefEn = QuickCommandParser.parseDirectCommand("use Spotify from now")
        assertEquals("set_music_app", prefEn?.tool)
        assertEquals("Spotify", prefEn?.args?.get("app_name")?.asString)

        val prefMr = QuickCommandParser.parseDirectCommand("गाण्यासाठी YouTube वापर")
        assertEquals("set_music_app", prefMr?.tool)
        assertEquals("YouTube", prefMr?.args?.get("app_name")?.asString)

        val look = QuickCommandParser.parseDirectCommand("look at my screen")
        assertEquals("start_screen_vision", look?.tool)

        val stopLook = QuickCommandParser.parseDirectCommand("stop looking")
        assertEquals("stop_screen_vision", stopLook?.tool)

        assertTrue(QuickCommandParser.isStopPhrase("stop"))
        assertTrue(QuickCommandParser.isStopPhrase("थांब"))

        val calc = QuickCommandParser.parseDirectCommand("250 * 1.18")
        assertEquals("calculate", calc?.tool)

        val setting = QuickCommandParser.parseDirectCommand("open wifi settings")
        assertEquals("open_system_setting", setting?.tool)
        assertEquals("wifi", setting?.args?.get("setting")?.asString)

        val battery = QuickCommandParser.parseDirectCommand("check battery")
        assertEquals("get_device_status", battery?.tool)

        val back = QuickCommandParser.parseDirectCommand("go back")
        assertEquals("press_key", back?.tool)
        assertEquals("back", back?.args?.get("key")?.asString)

        val homeMr = QuickCommandParser.parseDirectCommand("होम वर जा")
        assertEquals("press_key", homeMr?.tool)
        assertEquals("home", homeMr?.args?.get("key")?.asString)

        val shot = QuickCommandParser.parseDirectCommand("take screenshot")
        assertEquals("press_key", shot?.tool)
        assertEquals("screenshot", shot?.args?.get("key")?.asString)

        val dndOn = QuickCommandParser.parseDirectCommand("turn on dnd")
        assertEquals("set_dnd", dndOn?.tool)
        assertTrue(dndOn?.args?.get("enabled")?.asBoolean == true)

        val bright = QuickCommandParser.parseDirectCommand("set brightness to 45%")
        assertEquals("set_brightness", bright?.tool)
        assertEquals(45, bright?.args?.get("level")?.asInt)

        assertNull(QuickCommandParser.parseDirectCommand("tell me a joke about cats"))
    }
}
