package com.hejitech.kiln.core

import com.hejitech.kiln.core.timeline.ThoughtGist
import org.junit.Assert.assertEquals
import org.junit.Test

class ThoughtGistTest {
    @Test fun theDecisionNotTheRestatement() {
        assertEquals(
            "I should call the device status tool to get the battery level.",
            ThoughtGist.of("Okay, the user is asking, \"How's my battery?\" I need to figure out the battery level. So, I should call the device status tool to get the battery level."),
        )
    }

    @Test fun secondThoughtsAndShortBitsAreSkipped() {
        assertEquals("Let me set it for 7:00 on weekdays.", ThoughtGist.of("The user wants an alarm. Let me set it for 7:00 on weekdays. Wait, maybe weekends too? OK."))
    }

    @Test fun toolIdsReadAsWords() {
        assertEquals("I'll generate the tool call for device status.", ThoughtGist.of("Okay. I'll generate the tool call for `mcp__kiln__phone_device_status`."))
    }

    @Test fun fallsBackToTheWholeThought() {
        assertEquals("The user asked something.", ThoughtGist.of("The user asked something."))
        assertEquals("", ThoughtGist.of("   "))
        assertEquals(140, ThoughtGist.of("word ".repeat(100) + ".").length)
    }
}
