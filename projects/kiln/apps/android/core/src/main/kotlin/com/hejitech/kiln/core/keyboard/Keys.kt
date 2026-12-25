package com.hejitech.kiln.core.keyboard

/**
 * Origami Keyboard's layouts and typing rules (decision #54), kept apart from Android so they're
 * tested. The keyboard draws [Layer]s of [Key]s; [Typing] decides what a key does.
 */
enum class Layer { Letters, Symbols, More }

sealed interface Key {
    /** How wide it is, in letter keys. */
    val width: Float
    data class Char(val text: String, override val width: Float = 1f) : Key
    data class Shift(override val width: Float = 1.5f) : Key
    data class Backspace(override val width: Float = 1.5f) : Key
    data class ToLayer(val layer: Layer, val label: String, override val width: Float = 1.5f) : Key
    data class Space(override val width: Float = 5f) : Key
    data class Enter(override val width: Float = 1.5f) : Key
}

object Layouts {
    private fun row(s: String) = s.split(' ').map { Key.Char(it) }

    fun rows(layer: Layer): List<List<Key>> = when (layer) {
        Layer.Letters -> listOf(
            row("q w e r t y u i o p"),
            row("a s d f g h j k l"),
            listOf(Key.Shift()) + row("z x c v b n m") + Key.Backspace(),
            listOf(Key.ToLayer(Layer.Symbols, "?123"), Key.Char(","), Key.Space(), Key.Char("."), Key.Enter()),
        )
        Layer.Symbols -> listOf(
            row("1 2 3 4 5 6 7 8 9 0"),
            row("@ # $ _ & - + ( ) /"),
            listOf(Key.ToLayer(Layer.More, "=\\<")) + row("* \" ' : ; ! ?") + Key.Backspace(),
            listOf(Key.ToLayer(Layer.Letters, "ABC"), Key.Char(","), Key.Space(), Key.Char("."), Key.Enter()),
        )
        Layer.More -> listOf(
            row("~ ` | • √ π ÷ × ¶ ∆"),
            row("£ € ¥ ^ ° = { } \\ %"),
            listOf(Key.ToLayer(Layer.Symbols, "?123")) + row("© ® ✓ [ ] < >") + Key.Backspace(),
            listOf(Key.ToLayer(Layer.Letters, "ABC"), Key.Char(","), Key.Space(), Key.Char("."), Key.Enter()),
        )
    }

    /**
     * The split keyboard (a wide screen held in both hands): each row cut into a left and a right
     * half. The space bar is on both sides, half as wide; any other row is cut where the halves come
     * closest to even, the left taking the extra key on a tie (q w e r t | y u i o p,
     * a s d f g | h j k l, ⇧ z x c v | b n m ⌫).
     */
    fun split(row: List<Key>): Pair<List<Key>, List<Key>> {
        val space = row.indexOfFirst { it is Key.Space }
        if (space >= 0) {
            val half = Key.Space(row[space].width / 2)
            return (row.subList(0, space) + half) to (listOf(half) + row.subList(space + 1, row.size))
        }
        val total = row.sumOf { it.width.toDouble() }
        var best = 0; var bestGap = Double.MAX_VALUE; var run = 0.0
        row.forEachIndexed { i, k ->
            run += k.width
            val gap = kotlin.math.abs(run - total / 2)
            if (gap <= bestGap + 1e-9) { bestGap = gap; best = i + 1 }
        }
        return row.subList(0, best) to row.subList(best, row.size)
    }

    /** Long-press alternatives for a letter (accents), shown above the key. */
    fun alternatives(c: String): List<String> = when (c.lowercase()) {
        "a" -> listOf("á", "à", "â", "ä", "ã", "å", "æ")
        "e" -> listOf("é", "è", "ê", "ë", "ē")
        "i" -> listOf("í", "ì", "î", "ï")
        "o" -> listOf("ó", "ò", "ô", "ö", "õ", "ø", "œ")
        "u" -> listOf("ú", "ù", "û", "ü")
        "c" -> listOf("ç")
        "n" -> listOf("ñ")
        "s" -> listOf("ß")
        "." -> listOf("…", "!", "?")
        "," -> listOf(";", ":")
        else -> emptyList()
    }.let { alts -> if (c.isNotEmpty() && c[0].isUpperCase()) alts.map { it.uppercase() } else alts }
}

/** Shift: off, for the next letter only, or locked (double tap). */
enum class ShiftState { Off, Once, Locked }

/** What the Enter key does in this field. */
enum class EnterAction(val label: String) { Newline("⏎"), Go("Go"), Search("Search"), Send("Send"), Next("Next"), Done("Done"), Previous("Back") }

object Typing {
    /** Shift after a tap on the shift key, [doubleTap] if it came within the double-tap window. */
    fun tapShift(s: ShiftState, doubleTap: Boolean): ShiftState = when {
        s == ShiftState.Locked -> ShiftState.Off
        doubleTap && s == ShiftState.Once -> ShiftState.Locked
        s == ShiftState.Off -> ShiftState.Once
        else -> ShiftState.Off
    }

    /** Shift after a letter was typed: a one-shot shift is used up. */
    fun afterLetter(s: ShiftState): ShiftState = if (s == ShiftState.Once) ShiftState.Off else s

    /** The text a character key types under this shift. */
    fun output(text: String, s: ShiftState): String = if (s == ShiftState.Off) text else text.uppercase()

    /**
     * A second space right after a word turns "word␣" into "word.␣". Returns how many characters to
     * delete before the cursor and what to type instead, or null to type a plain space.
     */
    fun doubleSpace(before: String): Pair<Int, String>? {
        if (before.length < 2 || !before.endsWith(" ") || before.endsWith("  ")) return null
        val c = before[before.length - 2]
        return if (c.isLetterOrDigit() || c in ")\"'”’") 1 to ". " else null
    }
}
