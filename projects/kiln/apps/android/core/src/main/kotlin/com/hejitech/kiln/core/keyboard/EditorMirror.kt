package com.hejitech.kiln.core.keyboard

/**
 * What Origami Keyboard knows of the field without asking it (#78): the selection, from
 * onUpdateSelection, and the last few characters before the cursor, from what it typed itself.
 * Asking (getTextBeforeCursor, getSelectedText) blocks the main thread, and a WebView in Origami's
 * own process can only answer on that thread: each question waits out Android's 2 s timeout.
 * [before] is null when unknown (the cursor moved by itself, or the field just opened without it).
 */
class EditorMirror {
    var selStart = 0; private set
    var selEnd = 0; private set
    var before: String? = null; private set
    val hasSelection get() = selStart != selEnd

    /** Cursor positions our own edits lead to, not yet reported back by the field. */
    private val expected = ArrayDeque<Int>()

    fun start(selStart: Int, selEnd: Int, before: String?) {
        expected.clear()
        this.selStart = maxOf(0, minOf(selStart, selEnd)); this.selEnd = maxOf(0, maxOf(selStart, selEnd))
        this.before = before?.takeLast(KEEP)
    }

    /** Typed [text] over the selection. */
    fun committed(text: String) {
        val at = minOf(selStart, selEnd) + text.length
        selStart = at; selEnd = at
        expect(at)
        before = before?.let { (it + text).takeLast(KEEP) }
    }

    /** Deleted [n] characters before the cursor (or the selection, when there was one). */
    fun deleted(n: Int) {
        if (hasSelection) { selEnd = selStart; expect(selStart); return }
        selStart = maxOf(0, selStart - n); selEnd = selStart
        expect(selStart)
        before = before?.dropLast(n)?.takeIf { it.isNotEmpty() || selStart == 0 }
    }

    /**
     * The field reported its selection. One we expect (ours, or one still on its way from a quick
     * run of keys) keeps [before]; anything else (a tap elsewhere, the page changing it) forgets it.
     */
    fun moved(newStart: Int, newEnd: Int) {
        val i = if (newStart == newEnd) expected.indexOf(newStart) else -1
        if (i >= 0) { repeat(i + 1) { expected.removeFirst() }; return }
        expected.clear(); before = null; selStart = newStart; selEnd = newEnd
    }

    private fun expect(at: Int) { expected.addLast(at); while (expected.size > LAG) expected.removeFirst() }

    private companion object { const val KEEP = 8; const val LAG = 16 }
}
