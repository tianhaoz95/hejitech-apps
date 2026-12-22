package com.hejitech.roarly.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class CueWords(
    val triggers: List<String>,
    val soundWords: List<String>,
)

@Serializable
private data class LexiconFile(
    val id: String,
    val order: Int,
    val name: String,
    val englishName: String,
    val hint: String,
    val languageCodes: List<String>,
    val speechLocales: List<String>,
    val storySenseClassifier: Boolean,
    val holdNamesAtEndOfPartial: Boolean,
    val maskToken: String? = null,
    val embeddingLanguage: String? = null,
    val plurals: List<List<String>>,
    val interjections: List<String>,
    val negationSuffixes: List<String>,
    val reach: Reach,
    val cues: Map<String, Words>,
    val negations: List<String>,
    val notNegations: List<String>,
    val departures: List<String>,
    val arrivals: List<String>,
    val memories: List<String>,
    val askBefore: List<String>,
    val askAfter: List<String>,
    val blockers: List<String>,
    val stopWords: List<String>,
    val clearSkies: List<String>,
    val goodnight: List<String>,
    val notGoodnight: List<String>,
) {
    @Serializable
    data class Reach(val negation: Int, val lookahead: Int, val lookbehind: Int, val settledAfter: Int)

    @Serializable
    data class Words(val words: List<String>, val sounds: List<String>? = null)
}

class Lexicon private constructor(
    val id: String,
    val order: Int,
    val name: String,
    val englishName: String,
    val languageCodes: List<String>,
    val speechLocales: List<String>,
    val hint: String,
    val storySenseClassifier: Boolean,
    val maskToken: String,
    val embeddingLanguage: String,
    val holdNamesAtEndOfPartial: Boolean,
    val plurals: List<Pair<String, String>>,
    val interjections: Set<String>,
    val negationSuffixes: List<String>,
    val cueWords: Map<String, CueWords>,
    val negations: List<List<String>>,
    val notNegations: List<List<String>>,
    val departures: List<List<String>>,
    val arrivals: List<List<String>>,
    val memories: List<List<String>>,
    val askBefore: List<List<String>>,
    val askAfter: List<List<String>>,
    val blockers: List<List<String>>,
    val stopWords: List<List<String>>,
    val clearSkies: List<List<String>>,
    val goodnight: List<List<String>>,
    val notGoodnight: List<List<String>>,
    val negationReach: Int,
    val lookahead: Int,
    val lookbehind: Int,
    val settledAfter: Int,
) {
    fun words(cue: Cue): CueWords = cueWords[cue.id] ?: CueWords(emptyList(), emptyList())

    fun matches(word: String, trigger: String): Boolean =
        TextNormalizer.matches(word, trigger, plurals = plurals)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val bundledIds = listOf("en", "es", "zh")

        val catalog: Map<String, Lexicon> by lazy {
            val map = linkedMapOf<String, Lexicon>()
            val cl = Lexicon::class.java.classLoader
            for (id in bundledIds) {
                val stream = cl?.getResourceAsStream("Lexicons/$id.json") ?: continue
                val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val file = json.decodeFromString(LexiconFile.serializer(), text)
                map[file.id] = fromFile(file)
            }
            map
        }

        private fun fromFile(f: LexiconFile): Lexicon {
            fun p(list: List<String>): List<List<String>> =
                list.map { TextNormalizer.words(it) }.filter { it.isNotEmpty() }

            return Lexicon(
                id = f.id,
                order = f.order,
                name = f.name,
                englishName = f.englishName,
                languageCodes = f.languageCodes,
                speechLocales = f.speechLocales,
                hint = f.hint,
                storySenseClassifier = f.storySenseClassifier,
                maskToken = f.maskToken ?: "THING",
                embeddingLanguage = f.embeddingLanguage ?: f.languageCodes.firstOrNull() ?: f.id,
                holdNamesAtEndOfPartial = f.holdNamesAtEndOfPartial,
                plurals = f.plurals.mapNotNull { if (it.size == 2) it[0] to it[1] else null },
                interjections = f.interjections.flatMap { TextNormalizer.words(it) }.toSet(),
                negationSuffixes = f.negationSuffixes,
                cueWords = f.cues.mapValues { (_, w) -> CueWords(triggers = w.words, soundWords = w.sounds ?: emptyList()) },
                negations = p(f.negations),
                notNegations = p(f.notNegations),
                departures = p(f.departures),
                arrivals = p(f.arrivals),
                memories = p(f.memories),
                askBefore = p(f.askBefore),
                askAfter = p(f.askAfter),
                blockers = p(f.blockers),
                stopWords = p(f.stopWords),
                clearSkies = p(f.clearSkies),
                goodnight = p(f.goodnight),
                notGoodnight = p(f.notGoodnight),
                negationReach = f.reach.negation,
                lookahead = f.reach.lookahead,
                lookbehind = f.reach.lookbehind,
                settledAfter = f.reach.settledAfter,
            )
        }
    }
}

data class StoryLanguage(val id: String) {
    val lexicon: Lexicon get() = Lexicon.catalog[id] ?: error("Unknown language: $id")
    val title: String get() = lexicon.name
    val englishName: String get() = lexicon.englishName
    val hint: String get() = lexicon.hint
    val speechLocales: List<String> get() = lexicon.speechLocales

    companion object {
        val ENGLISH = StoryLanguage("en")

        val all: List<StoryLanguage>
            get() = Lexicon.catalog.values
                .sortedWith(compareBy<Lexicon> { it.order }.thenBy { it.id })
                .map { StoryLanguage(it.id) }

        fun fromId(id: String?): StoryLanguage? =
            if (id != null && Lexicon.catalog.containsKey(id)) StoryLanguage(id) else null

        fun matching(languageCode: String?): StoryLanguage {
            if (languageCode == null) return ENGLISH
            return all.firstOrNull { languageCode in it.lexicon.languageCodes } ?: ENGLISH
        }
    }
}
