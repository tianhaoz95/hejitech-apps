package com.hejitech.roarly.core

data class Judgement(
    val score: Double,
    val isProvisional: Boolean,
    val reasons: List<String>,
)

object ContextJudge {
    fun judge(
        mention: Mention,
        tokens: List<Token>,
        isFinal: Boolean,
        soundWords: List<String>,
        language: StoryLanguage = StoryLanguage.ENGLISH,
    ): Judgement {
        val lex = language.lexicon
        val reasons = mutableListOf<String>()
        val words = tokens.map { it.text }
        val start = mention.startIndex
        val end = mention.endExclusive

        var sentenceStart = start
        while (sentenceStart > 0) {
            if (tokens[sentenceStart - 1].endsSentence) break
            sentenceStart -= 1
            if (start - sentenceStart >= lex.lookbehind) break
        }
        val after = words.subList(end, minOf(words.size, end + lex.lookahead))
        val before = words.subList(sentenceStart, start)
        val window = before + after

        val negStart = maxOf(sentenceStart, start - lex.negationReach)
        var negated = false
        for (i in negStart until start) {
            val w = words[i]
            val rest = words.subList(i, start)
            val phrase = lex.negations.filter { startsWith(rest, it) }.maxByOrNull { it.size }
                ?: if (lex.negationSuffixes.any { w.endsWith(it) }) listOf(w) else null
            if (phrase == null) continue
            if (lex.notNegations.any { startsWith(words.subList(i, words.size), it) }) continue
            if (tokens[i + phrase.size - 1].effectiveEndsClause) continue
            if (i > 0 && words[i - 1] in lex.interjections) continue
            negated = true
            break
        }
        if (negated) {
            reasons.add("negated")
            return Judgement(score = 0.05, isProvisional = false, reasons = reasons)
        }

        if (mention.isSoundWord) {
            reasons.add("sound word")
            return Judgement(score = 0.96, isProvisional = false, reasons = reasons)
        }

        val soundTokens = soundWords.map { TextNormalizer.words(it) }
        if (soundTokens.any { contains(window, it, lex) }) {
            reasons.add("its sound named nearby")
            return Judgement(score = 0.95, isProvisional = false, reasons = reasons)
        }

        val askedBefore = lex.askBefore.isEmpty() || lex.askBefore.any { contains(before, it, lex) }
        val askedAfter = lex.askAfter.isEmpty() || lex.askAfter.any { contains(after.take(lex.settledAfter + 2), it, lex) }
        if (askedBefore && askedAfter && !(lex.askBefore.isEmpty() && lex.askAfter.isEmpty())) {
            reasons.add("asked what it says")
            return Judgement(score = 0.95, isProvisional = false, reasons = reasons)
        }

        var score = 0.55
        val leaving = lex.departures.any { contains(after, it, lex) } || lex.memories.any { contains(before, it, lex) }
        val coming = lex.arrivals.any { contains(window, it, lex) }
        if (coming) {
            score += 0.25
            reasons.add("arriving or acting")
        }
        if (leaving) {
            score = if (coming) 0.35 else 0.18
            reasons.add("leaving or quiet")
        }
        val provisional = !isFinal && after.size < lex.settledAfter
        return Judgement(score = minOf(score, 0.9), isProvisional = provisional, reasons = reasons)
    }

    fun startsWith(words: List<String>, phrase: List<String>): Boolean {
        if (phrase.size > words.size) return false
        for (i in phrase.indices) {
            if (words[i] != phrase[i]) return false
        }
        return true
    }

    fun contains(words: List<String>, phrase: List<String>, lex: Lexicon = StoryLanguage.ENGLISH.lexicon): Boolean {
        if (phrase.isEmpty() || phrase.size > words.size) return false
        for (i in 0..(words.size - phrase.size)) {
            var match = true
            for (k in phrase.indices) {
                if (!lex.matches(words[i + k], phrase[k])) {
                    match = false
                    break
                }
            }
            if (match) return true
        }
        return false
    }
}
