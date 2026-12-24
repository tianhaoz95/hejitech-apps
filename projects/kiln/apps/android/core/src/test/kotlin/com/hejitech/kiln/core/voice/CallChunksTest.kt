package com.hejitech.kiln.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallChunksTest {
    private val rate = 100
    private fun loud(sec: Double) = FloatArray((sec * rate).toInt()) { 0.3f }
    private fun quiet(sec: Double) = FloatArray((sec * rate).toInt())

    @Test fun cutsAtAPauseAfterTheMinimum() {
        val c = CallChunks(rate)
        assertEquals(0, c.add(loud(3.0)).size)
        assertEquals("a pause before 4 s doesn't cut", 0, c.add(quiet(0.8)).size)
        assertEquals(0, c.add(loud(1.0)).size)
        val got = c.add(quiet(0.8))
        assertEquals(1, got.size)
        assertEquals(0.0, got[0].startSec, 0.0)
        assertEquals(560, got[0].audio.size)
        assertEquals("0:05", CallChunks.stamp(c.cutSec))
    }

    @Test fun cutsLongSpeechAtTheMaximum() {
        val c = CallChunks(rate)
        val got = (1..20).flatMap { c.add(loud(1.0)) }
        assertEquals(1, got.size)
        assertEquals(1500, got[0].audio.size)
        assertEquals(15.0, c.flush()!!.startSec, 0.0)
    }

    @Test fun dropsSilence() {
        val c = CallChunks(rate)
        assertEquals(0, (1..20).flatMap { c.add(quiet(1.0)) }.size)
        assertNull(c.flush())
        assertEquals("0:20", CallChunks.stamp(c.cutSec))
    }

    @Test fun stamps() {
        assertEquals("0:00", CallChunks.stamp(0.0))
        assertEquals("1:05", CallChunks.stamp(65.4))
        assertEquals("10:00", CallChunks.stamp(600.0))
    }
}
