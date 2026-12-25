package com.hejitech.kiln.core

import com.hejitech.kiln.core.keyboard.Key
import com.hejitech.kiln.core.keyboard.Layer
import com.hejitech.kiln.core.keyboard.Layouts
import com.hejitech.kiln.core.keyboard.ShiftState
import com.hejitech.kiln.core.keyboard.Typing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardTest {
    @Test fun layoutsAreWholeRows() {
        for (layer in Layer.entries) {
            val rows = Layouts.rows(layer)
            assertEquals(4, rows.size)
            assertTrue(rows.all { r -> r.sumOf { it.width.toDouble() } in 9.0..10.0 })
            assertEquals(1, rows.flatten().count { it is Key.Space })
            assertEquals(1, rows.flatten().count { it is Key.Enter })
            assertEquals(1, rows.flatten().count { it is Key.Backspace })
        }
        val letters = Layouts.rows(Layer.Letters).flatten().filterIsInstance<Key.Char>().map { it.text }.filter { it.length == 1 && it[0].isLetter() }
        assertEquals(26, letters.toSet().size)
    }

    @Test fun splitHalves() {
        fun names(keys: List<Key>) = keys.joinToString(" ") { k ->
            when (k) { is Key.Char -> k.text; is Key.Shift -> "⇧"; is Key.Backspace -> "⌫"; is Key.Space -> "␣${k.width}"; is Key.Enter -> "⏎"; is Key.ToLayer -> k.label }
        }
        val rows = Layouts.rows(Layer.Letters).map { Layouts.split(it) }.map { (l, r) -> names(l) + " | " + names(r) }
        assertEquals(
            listOf("q w e r t | y u i o p", "a s d f g | h j k l", "⇧ z x c v | b n m ⌫", "?123 , ␣2.5 | ␣2.5 . ⏎"),
            rows,
        )
        // Every layer: nothing lost or doubled except the space bar, shared by both halves.
        for (layer in Layer.entries) for (row in Layouts.rows(layer)) {
            val (l, r) = Layouts.split(row)
            assertTrue(l.isNotEmpty() && r.isNotEmpty())
            assertEquals(row.filter { it !is Key.Space }, (l + r).filter { it !is Key.Space })
            assertEquals(row.sumOf { it.width.toDouble() }, (l + r).sumOf { it.width.toDouble() }, 1e-6)
        }
    }

    @Test fun shift() {
        var s = ShiftState.Off
        s = Typing.tapShift(s, doubleTap = false); assertEquals(ShiftState.Once, s)
        assertEquals("Q", Typing.output("q", s))
        s = Typing.afterLetter(s); assertEquals(ShiftState.Off, s)
        s = Typing.tapShift(Typing.tapShift(ShiftState.Off, false), doubleTap = true); assertEquals(ShiftState.Locked, s)
        assertEquals(ShiftState.Locked, Typing.afterLetter(s))
        assertEquals(ShiftState.Off, Typing.tapShift(s, false))
        assertEquals(ShiftState.Off, Typing.tapShift(ShiftState.Once, false))
    }

    @Test fun doubleSpace() {
        assertEquals(1 to ". ", Typing.doubleSpace("see you "))
        assertEquals(1 to ". ", Typing.doubleSpace("at 5 "))
        assertNull(Typing.doubleSpace("done. "))
        assertNull(Typing.doubleSpace(" "))
        assertNull(Typing.doubleSpace("word  "))
        assertNull(Typing.doubleSpace("word"))
    }

    @Test fun accents() {
        assertTrue("é" in Layouts.alternatives("e"))
        assertTrue("É" in Layouts.alternatives("E"))
        assertTrue(Layouts.alternatives("q").isEmpty())
    }
}
