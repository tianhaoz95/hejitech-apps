package com.hejitech.kiln.core

import com.hejitech.kiln.core.route.Lane
import com.hejitech.kiln.core.route.Router
import org.junit.Test
import org.junit.Assert.assertEquals

class RouterTest {
    private fun lane(t: String) = Router.lane(t, phoneModel = true, mainModel = true)

    @Test fun quickActionsStayOnThePhone() {
        for (t in listOf("Turn on the flashlight", "Wake me up at 6:30 tomorrow", "How's my battery?", "Turn it off", "Open tea timer", "Text Sam I'm late", "What's 17 times 23?")) {
            assertEquals(t, Lane.Phone, lane(t))
        }
    }

    @Test fun buildingGoesToTheMainModel() {
        for (t in listOf("Build me a tea timer", "Make an app that tracks my water", "Change the timer plugin to be blue", "fix it, the button doesn't work", "Add a reset button to that", "[Tea Timer] summarise my brews", "which plugins do I have?", "What's the weather in Paris today? Look it up online.", "search for cheap flights")) {
            assertEquals(t, Lane.Main, lane(t))
        }
    }

    @Test fun callsWithAJobGoToTheMainModel() {
        for (t in listOf("Call the clinic, the number is 700, and move my appointment to next week", "Call my dentist to reschedule Friday", "phone the pizza place and order a large margherita"))
            assertEquals(t, Lane.Main, lane(t))
        for (t in listOf("Call mom", "Call 555 0100")) assertEquals(t, Lane.Phone, lane(t))
    }

    @Test fun withOneModelEverythingGoesThere() {
        assertEquals(Lane.Phone, Router.lane("Build me a tea timer", phoneModel = true, mainModel = false))
        assertEquals(Lane.Main, Router.lane("Turn on the flashlight", phoneModel = false, mainModel = true))
    }

    @Test
    fun aRequestNamingAnInstalledPluginGoesToTheMainModel() {
        val plugins = listOf("Habit Tracker", "habit-tracker", "Tea Timer", "tea-timer")
        assertEquals(Lane.Main, Router.lane("In my habit tracker, rename the habit Hydration to Drink water.", true, true, plugins = plugins))
        assertEquals(Lane.Main, Router.lane("tick morning exercise in the habit tracker", true, true, plugins = plugins))
        assertEquals(Lane.Phone, Router.lane("open my habit tracker", true, true, plugins = plugins))
        assertEquals(Lane.Phone, Router.lane("Please show the tea timer", true, true, plugins = plugins))
        assertEquals(Lane.Phone, Router.lane("turn on the torch", true, true, plugins = plugins))
    }

    @Test
    fun connectorsGoToTheMainModel() {
        val names = listOf("DeepWiki", "deepwiki")
        assertEquals(Lane.Main, Router.lane("Use the DeepWiki tool to tell me what facebook/react is", true, true, names))
        assertEquals(Lane.Main, Router.lane("what can my connectors do?", true, true))
        assertEquals(Lane.Phone, Router.lane("turn on the torch", true, true, names))
    }

    @Test fun aFollowUpToABuildGoesToTheMainModel() {
        assertEquals(Lane.Main, Router.lane("Add a white tea preset too, 3 minutes.", true, true, afterBuild = true))
        assertEquals(Lane.Main, Router.lane("also make the numbers bigger", true, true, afterBuild = true))
        assertEquals(Lane.Phone, Router.lane("Add a white tea preset too, 3 minutes.", true, true))
        assertEquals(Lane.Phone, Router.lane("turn on the flashlight", true, true, afterBuild = true))
        assertEquals(Lane.Phone, Router.lane("set an alarm for 7", true, true, afterBuild = true))
    }

    @Test fun knowledgeQuestionsGoToTheMainModel() {
        for (t in listOf("Explain in one sentence what a GSI is, then what Treble is.", "What is a GSI?", "Who was Ada Lovelace?",
            "Why is the sky blue?", "How does a heat pump work?", "What's the difference between a latte and a flat white?",
            "Tell me about the Roman empire", "Define entropy", "When was the Eiffel Tower built?"))
            assertEquals(t, Lane.Main, lane(t))
        for (t in listOf("What's my battery at?", "What time is it?", "What's 17 times 23?", "What alarms do I have?",
            "What's on my calendar tomorrow?", "Who texted me?", "Why is my phone so slow?", "How much storage do I have?"))
            assertEquals(t, Lane.Phone, lane(t))
    }
}
