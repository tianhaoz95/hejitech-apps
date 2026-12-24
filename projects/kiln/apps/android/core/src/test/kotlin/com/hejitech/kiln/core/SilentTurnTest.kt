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
        assertTrue(t.endedInThought(1))
    }

    @Test fun nothingAtAllIsSilent() = assertTrue(asked.endedInThought(1))

    @Test fun aReplyOrAToolIsNot() {
        assertFalse(asked.copy(items = asked.items + Item.Agent("a-1", "Done.")).endedInThought(1))
        assertFalse(asked.copy(items = asked.items + Item.Tool("x-1", "plugin_install", "other", "completed", null, null)).endedInThought(1))
    }

    @Test fun earlierItemsDontCount() {
        val before = asked.copy(items = asked.items + Item.Agent("a-1", "Earlier reply")).withUser("again")
        assertTrue(before.endedInThought(before.items.size))
    }

    @Test fun aBlankReplyIsSilent() = assertTrue(asked.copy(items = asked.items + Item.Agent("a-1", "  ")).endedInThought(1))

    @Test fun aToolThenOnlyThinkingEndedInThought() {
        val todo = Item.Tool("x-1", "todo_write", "other", "completed", null, null)
        assertTrue(asked.copy(items = asked.items + todo + Item.Thought("t-2", "I'll write the code now.")).endedInThought(1))
        assertFalse(asked.copy(items = asked.items + todo).endedInThought(1))
    }

    @Test fun aReplyAfterTheThoughtIsNot() =
        assertFalse(asked.copy(items = asked.items + Item.Thought("t-1", "plan") + Item.Agent("a-1", "Here it is.")).endedInThought(1))

    @Test fun noticesDontCount() =
        assertTrue(asked.copy(items = asked.items + Item.Thought("t-1", "plan")).withNotice("asking it to go on").endedInThought(1))

    @Test fun aTurnThatInstalledBuilt() {
        val built = asked.copy(items = asked.items + Item.Tool("x-1", "mcp__kiln__plugin_install", "other", "completed", null, null))
        assertTrue(built.lastTurnBuilt())
        assertFalse(built.withUser("again").lastTurnBuilt())
        assertFalse(asked.copy(items = asked.items + Item.Tool("x-2", "mcp__kiln__phone_torch", "other", "completed", null, null)).lastTurnBuilt())
    }
}
