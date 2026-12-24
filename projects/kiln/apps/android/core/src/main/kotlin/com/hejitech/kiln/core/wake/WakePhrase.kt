package com.hejitech.kiln.core.wake

/**
 * The second check of a wake (decision #44): the speech model's transcript of the last seconds must
 * start with the phrase, said any way a speech model writes it ("Hey Ori,", "Hey, Orie", "hi ory").
 * Names that only sound close ("hey Siri", "hey Rory", "hey Lori") don't count: those are the
 * false wakes this check exists for. [strip] removes the phrase from what was said after it.
 */
class WakePhrase(
    /** Words that may come first. */
    private val greetings: Set<String>,
    /** Spellings of the name a transcript may use. */
    private val name: Regex,
) {
    /** True if [transcript] opens with the phrase (within its first three words). */
    fun confirms(transcript: String): Boolean = find(transcript) != null

    /** What was said after the phrase, or the transcript as it is if it doesn't hold the phrase. */
    fun strip(transcript: String): String {
        val end = find(transcript) ?: return transcript.trim()
        return transcript.substring(end).trimStart(' ', ',', '.', '!', '?', ';', ':', '-', '—').trim()
            .replaceFirstChar { it.uppercaseChar() }
    }

    /** The index just past the name, if the phrase opens [transcript]. */
    private fun find(transcript: String): Int? {
        val words = WORD.findAll(transcript).toList()
        for (i in 0 until minOf(words.size, 3)) {
            val w = words[i].value.lowercase()
            // "Heyori" / "Hey-Ori": one token.
            greetings.firstOrNull { w.startsWith(it) && w.length > it.length && name.matches(w.removePrefix(it).trimStart('-')) }
                ?.let { return words[i].range.last + 1 }
            if (w in greetings && i + 1 < words.size && name.matches(words[i + 1].value.lowercase())) return words[i + 1].range.last + 1
        }
        return null
    }

    companion object {
        private val WORD = Regex("[\\p{L}][\\p{L}'-]*")
        private val GREETINGS = setOf("hey", "hay", "hei", "heh", "hi", "a", "ay", "eh", "okay", "ok")

        /** "Hey Ori": o or au/aw, one or two r, then nothing or an i/ee/y ending; or "origami". */
        val ORI = WakePhrase(GREETINGS, Regex("(o|oh|au|aw)r{1,2}(i|ie|ee|ey|y|e)?|origami"))

        /** A stand-in phrase for testing with another model (debug builds): "hey <name>". */
        fun of(name: String): WakePhrase = if (name.equals("ori", true)) ORI
            else WakePhrase(GREETINGS, Regex(Regex.escape(name.lowercase()) + "s?"))
    }
}
