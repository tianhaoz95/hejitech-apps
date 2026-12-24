package com.hejitech.kiln.core

import com.hejitech.kiln.core.route.Router
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterOpensTest {
    private val plugins = mapOf("shopping-list" to "Shopping list", "tea-timer" to "Tea Timer", "habit-tracker" to "Habit Tracker")

    @Test fun opensByName() {
        assertEquals("shopping-list", Router.opens("Open the shopping list", plugins))
        assertEquals("tea-timer", Router.opens("please show my tea timer.", plugins))
        assertEquals("habit-tracker", Router.opens("Launch Habit Tracker app", plugins))
    }

    @Test fun opensById() = assertEquals("tea-timer", Router.opens("open tea-timer", plugins))

    @Test fun moreThanOpeningIsNotADirectOpen() {
        assertNull(Router.opens("Open the shopping list and add eggs", plugins))
        assertNull(Router.opens("Start a timer for 5 minutes", plugins))
        assertNull(Router.opens("What's on my shopping list?", plugins))
    }

    @Test fun unknownOrAmbiguous() {
        assertNull(Router.opens("Open the camera", plugins))
        assertNull(Router.opens("open timer", mapOf("tea-timer" to "Timer", "egg-timer" to "Timer")))
    }
}

class CapabilityLabelTest {
    @Test fun labels() {
        assertEquals("Vibrate", com.hejitech.kiln.core.caps.Capabilities.label("vibrate"))
        assertEquals("Your data (shopping-list)", com.hejitech.kiln.core.caps.Capabilities.label("data:shopping-list"))
        assertEquals("unknown:x", com.hejitech.kiln.core.caps.Capabilities.label("unknown:x"))
    }
}
