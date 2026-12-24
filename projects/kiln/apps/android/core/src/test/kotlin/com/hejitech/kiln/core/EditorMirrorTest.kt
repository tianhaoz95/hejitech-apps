package com.hejitech.kiln.core

import com.hejitech.kiln.core.keyboard.EditorMirror
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorMirrorTest {
    @Test fun typingKeepsTheLastCharacters() {
        val m = EditorMirror().apply { start(0, 0, "") }
        "hello world ".forEach { m.committed(it.toString()) }
        assertEquals("o world ", m.before); assertEquals(12, m.selStart)
    }

    @Test fun ownUpdatesArrivingLateKeepIt() {
        val m = EditorMirror().apply { start(0, 0, "") }
        m.committed("a"); m.committed("b")
        m.moved(1, 1); m.moved(2, 2)
        assertEquals("ab", m.before)
    }

    @Test fun aTapElsewhereForgetsIt() {
        val m = EditorMirror().apply { start(5, 5, "hello") }
        m.moved(1, 1)
        assertNull(m.before); assertEquals(1, m.selStart)
    }

    @Test fun aSelectionIsKnownWithoutAsking() {
        val m = EditorMirror().apply { start(0, 0, "") }
        m.moved(2, 6)
        assertTrue(m.hasSelection)
        m.deleted(1)
        assertFalse(m.hasSelection); assertEquals(2, m.selStart)
    }

    @Test fun backspaceDropsACharacter() {
        val m = EditorMirror().apply { start(3, 3, "abc") }
        m.deleted(1)
        assertEquals("ab", m.before); assertEquals(2, m.selStart)
    }

    @Test fun unknownStaysUnknown() {
        val m = EditorMirror().apply { start(4, 4, null) }
        m.committed("x")
        assertNull(m.before)
    }
}
