package com.hejitech.kiln.core.voice

/**
 * English text → the phonemes Origami's voice reads (Kokoro's misaki alphabet, decision #59).
 *
 * Words come from misaki's US lexicons (Apache-2.0: gold over silver, each word's default reading)
 * plus [OWN], Origami's words the lexicons lack. No espeak-ng (GPL): a word the lexicons don't have
 * is built from known parts (a suffix, two known words) or, failing that, spelled out. Numbers,
 * times, percentages and ordinals are read as words first.
 */
class G2p(private val lexicon: Map<String, String>) {

    fun phonemes(text: String): String {
        val out = StringBuilder()
        val tokens = TOKEN.findAll(normalize(text)).map { it.value }.toList()
        for ((i, tok) in tokens.withIndex()) {
            if (tok[0] in PUNCT) { out.append(PUNCT_SOUND[tok[0]] ?: tok); continue }
            val next = tokens.drop(i + 1).firstOrNull { it[0] !in PUNCT }
            val p = when (tok.lowercase()) {
                "a" -> "ə"
                "the" -> if (next != null && word(next)?.let { startsVowel(it) } == true) "ði" else "ðə"
                else -> word(tok) ?: spell(tok)
            }
            if (p.isEmpty()) continue
            if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
            out.append(p)
        }
        return out.toString().trim()
    }

    /** A word's reading, or null when neither the lexicons nor its parts know it. */
    fun word(w: String): String? {
        lookup(w)?.let { return it }
        if (w.length in 2..5 && w.all { it.isUpperCase() || it.isDigit() }) return null // spelled: "USB"
        val lw = w.lowercase()
        if (lw.contains('-')) return lw.split('-').filter { it.isNotEmpty() }.map { word(it) ?: spell(it) }.joinToString(" ")
        if (lw.endsWith("'s") && lw.length > 3) return word(lw.dropLast(2))?.let { plural(it) }
        if (lw.endsWith("s") && lw.length > 3 && !lw.endsWith("ss")) {
            (lookup(lw.dropLast(1)) ?: if (lw.endsWith("es")) lookup(lw.dropLast(2)) else null)?.let { return plural(it) }
        }
        if (lw.endsWith("ed") && lw.length > 4) {
            (lookup(lw.dropLast(2)) ?: lookup(lw.dropLast(1)) ?: doubled(lw.dropLast(2)))?.let { return past(it) }
        }
        if (lw.endsWith("ing") && lw.length > 5) {
            (lookup(lw.dropLast(3)) ?: lookup(lw.dropLast(3) + "e") ?: doubled(lw.dropLast(3)))?.let { return it + "ɪŋ" }
        }
        if (lw.endsWith("ly") && lw.length > 4) lookup(lw.dropLast(2))?.let { return it + "li" }
        if (lw.endsWith("er") && lw.length > 4) (lookup(lw.dropLast(2)) ?: lookup(lw.dropLast(1)))?.let { return it + "əɹ" }
        // Two known words: "glassful", "timeline".
        for (cut in 3..lw.length - 3) {
            val a = lookup(lw.substring(0, cut)) ?: continue
            val b = lookup(lw.substring(cut)) ?: continue
            return a + b.replace("ˈ", "ˌ")
        }
        return null
    }

    private fun lookup(w: String): String? = lexicon[w] ?: OWN[w.lowercase()] ?: lexicon[w.lowercase()]
        ?: lexicon[w.lowercase().replaceFirstChar { it.uppercase() }]

    /** "stopped" → "stop", "running" → "run". */
    private fun doubled(stem: String): String? =
        if (stem.length > 2 && stem.last() == stem[stem.length - 2]) lookup(stem.dropLast(1)) else null

    private fun spell(w: String): String = w.filter { it.isLetterOrDigit() }.map { c ->
        if (c.isDigit()) phonemes(DIGITS[c - '0']) else lexicon[c.uppercaseChar().toString()] ?: ""
    }.filter { it.isNotEmpty() }.joinToString(" ")

    private fun plural(p: String): String = when {
        p.isEmpty() -> p
        p.endsWith("s") || p.endsWith("z") || p.endsWith("ʃ") || p.endsWith("ʒ") || p.endsWith("ʧ") || p.endsWith("ʤ") -> p + "ᵻz"
        p.last() in VOICELESS -> p + "s"
        else -> p + "z"
    }

    private fun past(p: String): String = when {
        p.endsWith("t") || p.endsWith("d") -> p + "ᵻd"
        p.last() in VOICELESS || p.endsWith("s") || p.endsWith("ʃ") || p.endsWith("ʧ") -> p + "t"
        else -> p + "d"
    }

    private fun startsVowel(p: String) = p.trimStart('ˈ', 'ˌ').firstOrNull()?.let { it in VOWELS } == true

    companion object {
        private val TOKEN = Regex("[A-Za-z][A-Za-z'\\-]*|[0-9]+|[.,!?;:—…]")
        private const val PUNCT = ".,!?;:—…"
        private val PUNCT_SOUND = mapOf('—' to ",", '…' to "…")
        private val VOICELESS = setOf('p', 't', 'k', 'f', 'θ')
        private val VOWELS = "aeiouæɑɒɔəɚɛɜɪʊʌAIOWYᵊ".toSet()
        private val DIGITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

        /** Origami's own words, which misaki's lexicons don't have. */
        val OWN = mapOf(
            "origami" to "ˌɔɹəɡˈɑmi", "ori" to "ˈɔɹi", "kiln" to "kˈɪln",
            "plugin" to "plˈʌɡɪn", "plugins" to "plˈʌɡɪnz", "deepseek" to "dˈipsˌik",
            "ollama" to "ˈOlˌɑmə", "wifi" to "wˈIfˌI", "lfm" to "ˌɛlˌɛfˈɛm", "qwen" to "kwˈɛn",
            "moonshine" to "mˈunʃˌIn", "kokoro" to "kəkˈɔɹO", "ayem" to "ˌAˈɛm", "peeem" to "pˌiˈɛm", "app" to "ˈæp", "apps" to "ˈæps",
        )

        /** Parses the lexicon asset: one `word<TAB>phonemes` per line. */
        fun parse(lines: Sequence<String>): Map<String, String> {
            val m = HashMap<String, String>(200_000)
            for (l in lines) { val t = l.indexOf('\t'); if (t > 0) m[l.substring(0, t)] = l.substring(t + 1) }
            return m
        }

        // --- numbers, as words ---

        private val ONES = listOf("", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
        private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        private val ORDINAL = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth",
            "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth")

        fun number(n: Long): String = when {
            n < 0 -> "minus " + number(-n)
            n == 0L -> "zero"
            n < 20 -> ONES[n.toInt()]
            n < 100 -> TENS[(n / 10).toInt()] + if (n % 10 != 0L) " " + ONES[(n % 10).toInt()] else ""
            n < 1000 -> ONES[(n / 100).toInt()] + " hundred" + if (n % 100 != 0L) " " + number(n % 100) else ""
            else -> {
                val (scale, name) = listOf(1_000_000_000_000L to "trillion", 1_000_000_000L to "billion", 1_000_000L to "million", 1000L to "thousand").first { n >= it.first }
                number(n / scale) + " $name" + if (n % scale != 0L) " " + number(n % scale) else ""
            }
        }

        fun ordinal(n: Long): String {
            val words = number(n).split(' ')
            val last = words.last()
            val o = ORDINAL[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
            return (words.dropLast(1) + o).joinToString(" ")
        }

        /** Years read in pairs: 1984 → "nineteen eighty four", 2026 → "twenty twenty six". */
        private fun year(n: Int): String = when {
            n % 100 == 0 -> number(n / 100L) + " hundred"
            n in 2000..2009 -> number(n.toLong())
            else -> number(n / 100L) + " " + (if (n % 100 < 10) "oh " else "") + number(n % 100L)
        }

        fun normalize(text: String): String {
            var s = text.replace('’', '\'').replace("&", " and ")
            s = Regex("(\\d+):(\\d{2})\\s*([AaPp])\\.?[Mm]\\.?").replace(s) { m -> time(m.groupValues[1], m.groupValues[2]) + MERIDIEM(m.groupValues[3]) }
            s = Regex("(\\d+):(\\d{2})").replace(s) { m -> time(m.groupValues[1], m.groupValues[2]) }
            s = Regex("(\\d+)\\s*([AaPp])[Mm]\\b").replace(s) { m -> number(m.groupValues[1].toLong()) + MERIDIEM(m.groupValues[2]) }
            s = Regex("\\$(\\d+)(?:\\.(\\d{2}))?").replace(s) { m ->
                val d = m.groupValues[1].toLong(); val c = m.groupValues[2].ifEmpty { "0" }.toLong()
                number(d) + (if (d == 1L) " dollar" else " dollars") + if (c > 0) " and " + number(c) + if (c == 1L) " cent" else " cents" else ""
            }
            s = Regex("(\\d+(?:\\.\\d+)?)\\s*%").replace(s) { m -> m.groupValues[1] + " percent" }
            s = Regex("\\b(\\d+)(st|nd|rd|th)\\b").replace(s) { m -> ordinal(m.groupValues[1].toLong()) }
            s = Regex("\\b(\\d+)\\.(\\d+)\\b").replace(s) { m -> m.groupValues[1] + " point " + m.groupValues[2].map { DIGITS[it - '0'] }.joinToString(" ") }
            s = Regex("\\b\\d{1,3}(,\\d{3})+\\b").replace(s) { m -> m.value.replace(",", "") }
            s = Regex("\\b(19\\d\\d|20\\d\\d)\\b").replace(s) { m -> year(m.value.toInt()) }
            s = Regex("\\b\\d{1,15}\\b").replace(s) { m -> number(m.value.toLong()) }
            return s
        }

        /** "am" and "pm" as letters, through [OWN]'s placeholders (the lexicon's "am" is the verb). */
        private val MERIDIEM = { c: String -> if (c.lowercase() == "a") " ayem" else " peeem" }

        private fun time(h: String, m: String): String = number(h.toLong()) + when (val mm = m.toLong()) {
            0L -> " o'clock"; in 1..9 -> " oh " + number(mm); else -> " " + number(mm)
        }
    }
}

/**
 * Phonemes → Kokoro's token ids, in pieces it can take at once (at most [max] ids, so 510 with the
 * two padding ids), cut at sentence ends, then commas, then spaces.
 */
object VoiceTokens {
    /** Sentences, so speech can start after the first one; very short ones join the next. */
    fun sentences(text: String): List<String> {
        val parts = Regex("(?<=[.!?…])\\s+|\\n+").split(text.trim()).map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var carry = ""
        for (p in parts) {
            val s = if (carry.isEmpty()) p else "$carry $p"
            if (s.length < 12) carry = s else { out += s; carry = "" }
        }
        if (carry.isNotEmpty()) if (out.isEmpty()) out += carry else out[out.lastIndex] = out.last() + " " + carry
        return out
    }

    fun pieces(phonemes: String, vocab: Map<Char, Int>, max: Int = 500): List<IntArray> {
        val out = mutableListOf<IntArray>()
        var rest = phonemes.filter { it in vocab }.trim()
        while (rest.isNotEmpty()) {
            if (rest.length <= max) { out += ids(rest, vocab); break }
            val window = rest.substring(0, max)
            val cut = listOf(".", "!", "?", ";").maxOf { window.lastIndexOf(it) }.takeIf { it > max / 3 }
                ?: window.lastIndexOf(',').takeIf { it > max / 3 } ?: window.lastIndexOf(' ').takeIf { it > 0 } ?: (max - 1)
            out += ids(rest.substring(0, cut + 1).trim(), vocab)
            rest = rest.substring(cut + 1).trim()
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun ids(s: String, vocab: Map<Char, Int>) = s.mapNotNull { vocab[it] }.toIntArray()
}
