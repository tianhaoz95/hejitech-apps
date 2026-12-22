package com.hejitech.roarly.core

data class Mention(
    val cueID: String,
    val range: IntRange, // inclusive start .. exclusive-1 (like Kotlin indices; range.first..range.last)
    val isSoundWord: Boolean,
) {
    val startIndex: Int get() = range.first
    val endExclusive: Int get() = range.last + 1
}

class CueMatcher(
    cues: List<Cue> = SoundCatalog.all,
    customTriggers: Map<String, List<String>> = emptyMap(),
    language: StoryLanguage = StoryLanguage.ENGLISH,
) {
    private data class Phrase(
        val cueID: String,
        val words: List<String>,
        val isSoundWord: Boolean,
    )

    private val lexicon: Lexicon = language.lexicon
    private val phrases: List<Phrase>
    private val uniqueSoundWords: Set<String>
    private val ownersByWord: Map<String, Set<String>>

    init {
        val list = mutableListOf<Phrase>()
        for (blocker in lexicon.blockers) {
            list.add(Phrase(cueID = "", words = blocker, isSoundWord = false))
        }
        val soundWordOwners = mutableMapOf<String, MutableSet<String>>()
        for (cue in cues) {
            val words = lexicon.words(cue)
            val soundPhrases = words.soundWords.map { TextNormalizer.words(it).joinToString(" ") }.toSet()
            for (t in words.triggers + (customTriggers[cue.id] ?: emptyList())) {
                val w = TextNormalizer.words(t)
                if (w.isNotEmpty()) {
                    list.add(Phrase(cueID = cue.id, words = w, isSoundWord = w.joinToString(" ") in soundPhrases))
                }
            }
            for (s in words.soundWords) {
                val w = TextNormalizer.words(s)
                if (w.isEmpty()) continue
                list.add(Phrase(cueID = cue.id, words = w, isSoundWord = true))
                soundWordOwners.getOrPut(w.joinToString(" ")) { mutableSetOf() }.add(cue.id)
            }
        }
        phrases = list.sortedByDescending { it.words.size }
        uniqueSoundWords = soundWordOwners.filter { it.value.size == 1 }.keys
        ownersByWord = phrases
            .filter { it.isSoundWord }
            .groupBy { it.words.joinToString(" ") }
            .mapValues { (_, v) -> v.map { it.cueID }.toSet() }
    }

    fun mentions(tokens: List<Token>, recentCueIDs: List<String> = emptyList()): List<Mention> {
        val words = tokens.map { it.text }
        val taken = BooleanArray(words.size)
        val found = mutableListOf<Mention>()

        for (phrase in phrases) {
            val n = phrase.words.size
            if (n > words.size) continue
            var i = 0
            while (i + n <= words.size) {
                var anyTaken = false
                for (k in i until i + n) {
                    if (taken[k]) {
                        anyTaken = true
                        break
                    }
                }
                if (!anyTaken) {
                    var allMatch = true
                    for (k in 0 until n) {
                        if (!lexicon.matches(words[i + k], phrase.words[k])) {
                            allMatch = false
                            break
                        }
                    }
                    if (allMatch) {
                        found.add(Mention(cueID = phrase.cueID, range = i until (i + n), isSoundWord = phrase.isSoundWord))
                        for (k in i until i + n) taken[k] = true
                        i += n
                        continue
                    }
                }
                i += 1
            }
        }

        val filtered = found.filter { it.cueID.isNotEmpty() }.sortedBy { it.startIndex }
        val resolved = mutableListOf<Mention>()
        val context = recentCueIDs.toMutableList()

        for (m in filtered) {
            if (!m.isSoundWord) {
                resolved.add(m)
                context.add(m.cueID)
                continue
            }
            val key = words.subList(m.startIndex, m.endExclusive).joinToString(" ")
            val owners = ownersByWord[phraseKey(key)] ?: setOf(m.cueID)
            if (owners.size == 1 || key in uniqueSoundWords) {
                resolved.add(m)
                context.add(m.cueID)
            } else {
                val owner = context.lastOrNull { it in owners }
                if (owner != null) {
                    resolved.add(Mention(cueID = owner, range = m.range, isSoundWord = true))
                }
            }
        }
        return resolved
    }

    private fun phraseKey(key: String): String {
        if (ownersByWord.containsKey(key)) return key
        val parts = key.split(" ")
        return ownersByWord.keys.firstOrNull { candidate ->
            val c = candidate.split(" ")
            c.size == parts.size && parts.indices.all { lexicon.matches(parts[it], c[it]) }
        } ?: key
    }
}
