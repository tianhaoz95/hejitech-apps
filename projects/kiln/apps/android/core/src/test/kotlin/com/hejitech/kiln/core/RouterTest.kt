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

    @Test fun withOneModelEverythingGoesThere() {
        assertEquals(Lane.Phone, Router.lane("Build me a tea timer", phoneModel = true, mainModel = false))
        assertEquals(Lane.Main, Router.lane("Turn on the flashlight", phoneModel = false, mainModel = true))
    }

    @Test
    fun connectorsGoToTheMainModel() {
        val names = listOf("DeepWiki", "deepwiki")
        assertEquals(Lane.Main, Router.lane("Use the DeepWiki tool to tell me what facebook/react is", true, true, names))
        assertEquals(Lane.Main, Router.lane("what can my connectors do?", true, true))
        assertEquals(Lane.Phone, Router.lane("turn on the torch", true, true, names))
    }
}
