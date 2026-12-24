package com.hejitech.kiln.core

import com.hejitech.kiln.core.voice.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTest {
    @Test fun marksDropped() {
        val md = "# Tea timer\n\nIt's **ready**: open [the timer](https://x.p.kiln.local).\n\n- 4 minutes\n- [x] green tea\n\n```js\nlet a = 1\n```\nUse `kiln.glance` or see https://example.com/a?b=1."
        assertEquals("Tea timer\nIt's ready: open the timer.\n4 minutes\ngreen tea\n(code)\nUse kiln.glance or see a link", Spoken.text(md))
    }

    @Test fun snakeCaseAndTablesSurvive() {
        assertEquals("phone_battery works", Spoken.text("phone_battery works"))
        assertEquals("Name, Level\nPhone, 100%", Spoken.text("| Name | Level |\n|---|---|\n| Phone | 100% |"))
    }

    @Test fun longRepliesSplitAtSentences() {
        val text = (1..400).joinToString(" ") { "Sentence number $it is here." }
        val parts = Spoken.pieces(text, 1000)
        assertTrue(parts.all { it.length <= 1000 })
        assertTrue(parts.dropLast(1).all { it.endsWith(".") })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }
}
