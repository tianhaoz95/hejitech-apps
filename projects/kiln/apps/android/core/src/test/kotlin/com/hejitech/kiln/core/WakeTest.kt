package com.hejitech.kiln.core

import com.hejitech.kiln.core.wake.WakeGate
import com.hejitech.kiln.core.wake.WakeModels
import com.hejitech.kiln.core.wake.WakePhrase
import com.hejitech.kiln.core.wake.WakeSensitivity
import com.hejitech.kiln.core.wake.WakeStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTest {
    /** Records what the stream hands each model. */
    private class Fake : WakeModels {
        val melInputs = ArrayList<Int>()
        var embedCalls = 0
        var lastWindow: Array<FloatArray>? = null
        var score = 0.9f
        override fun mel(samples: FloatArray): Array<FloatArray> { melInputs += samples.size; return Array(8) { FloatArray(32) { 10f } } }
        override fun embed(rows: Array<FloatArray>): FloatArray { embedCalls++; lastWindow = rows; return FloatArray(96) }
        override fun classify(embeddings: Array<FloatArray>): Float { assertEquals(16, embeddings.size); return score }
    }

    @Test fun theStreamStepsEvery80msLikeOpenWakeWord() {
        val f = Fake()
        val s = WakeStream(f)
        // 50 ms chunks: a step completes every 1.6 chunks.
        var scores = 0
        repeat(40) { scores += s.push(FloatArray(800) { 0.1f }).size }
        assertEquals(40 * 800 / 1280, scores)
        assertEquals(f.melInputs.size, f.embedCalls)
        // The first step has no look-back yet; later ones read 1280 + 480.
        assertEquals(1280, f.melInputs.first())
        assertEquals(1760, f.melInputs.last())
        // Rows go through x/10 + 2 and the window is 76 rows.
        assertEquals(76, f.lastWindow!!.size)
        assertEquals(3f, f.lastWindow!!.last()[0], 1e-6f)
    }

    @Test fun noScoreUntilSixteenEmbeddings() {
        val f = Fake()
        val s = WakeStream(f)
        val first = (1..15).flatMap { s.push(FloatArray(1280)).toList() }
        assertTrue(first.all { it == 0f })
        assertEquals(0.9f, s.push(FloatArray(1280)).single(), 1e-6f)
    }

    @Test fun theGateFiresOnceThenRests() {
        val g = WakeGate(WakeSensitivity.Normal, patience = 2, refractorySteps = 3)
        assertFalse(g.offer(0.6f))
        assertTrue(g.offer(0.7f))
        assertFalse(g.offer(0.9f)); assertFalse(g.offer(0.9f)); assertFalse(g.offer(0.9f))
        assertFalse(g.offer(0.9f))
        assertTrue(g.offer(0.9f))
        g.sensitivity = WakeSensitivity.Low
        g.reset()
        assertFalse(g.offer(0.6f)); assertFalse(g.offer(0.6f))
    }

    @Test fun thePhraseIsHeardHoweverItIsWritten() {
        val p = WakePhrase.ORI
        for (t in listOf("Hey Ori, set a timer", "hey, Orie what's on today", "Hi ory.", "Hey Orry", "Heyori turn it up", "Okay Ori", "hey origami", "A Ori, call mum")) {
            assertTrue(t, p.confirms(t))
        }
        for (t in listOf("Hey Siri", "hey Rory", "Hey Lori, come here", "the story of ori", "I said hey to Ori yesterday", "")) {
            assertFalse(t, p.confirms(t))
        }
    }

    @Test fun stripLeavesTheRequest() {
        assertEquals("Set a timer for five minutes", WakePhrase.ORI.strip("Hey Ori, set a timer for five minutes"))
        assertEquals("", WakePhrase.ORI.strip("Hey Ori."))
        assertEquals("What's next", WakePhrase.ORI.strip("hey-ori what's next"))
        assertEquals("No phrase here", WakePhrase.ORI.strip("No phrase here"))
        assertTrue(WakePhrase.of("jarvis").confirms("Hey Jarvis, lights"))
    }
}
