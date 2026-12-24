package com.hejitech.kiln.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SystemPaletteTest {
    @Test fun rampsHitTheirTones() {
        val c = SystemPalette.colors()
        assertEquals(5 * 13 + SystemPalette.TOKENS.size * 2, c.size)
        SystemPalette.ramps.keys.forEach { r ->
            SystemPalette.STEPS.forEach { (step, tone) ->
                val got = SystemPalette.toneOf(c.getValue("system_${r}_$step"))
                assertTrue("$r $step: tone $got, wanted $tone", abs(got - tone) < 1.0)
            }
        }
    }

    @Test fun accentIsOrigamisCoral() {
        val primary = SystemPalette.colors().getValue("system_accent1_600")
        assertTrue(abs(SystemPalette.hueOf(primary) - SystemPalette.hueOf(0xD9543E)) < 3)
        assertTrue("coral should stay colourful", SystemPalette.chromaOf(primary) > 40)
        val paper = SystemPalette.colors().getValue("system_neutral1_50")
        assertTrue("paper is a quiet blue", SystemPalette.chromaOf(paper) in 2.0..8.0)
        assertTrue(abs(SystemPalette.hueOf(paper) - SystemPalette.hueOf(0x4C86D8)) < 5)
    }
}
