package com.hejitech.kiln.core

import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.core.timeline.Timeline
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class SilentTurnTest {
    private val asked = Timeline().withUser("Build me a water tracker")

    @Test fun onlyAThoughtIsSilent() {
        val t = asked.copy(items = asked.items + Item.Thought("t-1", "I'll make kiln.json, then install it."))
        assertTrue(t.silentSince(1))
    }

    @Test fun nothingAtAllIsSilent() = assertTrue(asked.silentSince(1))

    @Test fun aReplyOrAToolIsNot() {
        assertFalse(asked.copy(items = asked.items + Item.Agent("a-1", "Done.")).silentSince(1))
        assertFalse(asked.copy(items = asked.items + Item.Tool("x-1", "plugin_install", "other", "completed", null, null)).silentSince(1))
    }

    @Test fun earlierItemsDontCount() {
        val before = asked.copy(items = asked.items + Item.Agent("a-1", "Earlier reply")).withUser("again")
        assertTrue(before.silentSince(before.items.size))
    }

    @Test fun aBlankReplyIsSilent() = assertTrue(asked.copy(items = asked.items + Item.Agent("a-1", "  ")).silentSince(1))
}
