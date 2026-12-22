package com.hejitech.roarly.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoryEngineTest {
    @Serializable
    data class EvalCase(
        val lines: List<String>,
        val play: List<String>? = null,
        val suggest: List<String>? = null,
        val never: List<String>? = null,
    )

    @Serializable
    data class EvalSuite(val cases: List<EvalCase>)

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun tokensAndClauses() {
        val t = TextNormalizer.tokens("The lion's den. Suddenly, a T-Rex!")
        assertEquals(listOf("the", "lion", "den", "suddenly", "a", "t", "rex"), t.map { it.text })
        assertTrue(t[2].endsSentence)
        assertTrue(t[3].endsClause)
        assertFalse(t[3].endsSentence)
    }

    @Test
    fun inflections() {
        assertTrue(TextNormalizer.matches("lions", "lion"))
        assertTrue(TextNormalizer.matches("puppies", "puppy"))
        assertTrue(TextNormalizer.matches("wolves", "wolf"))
        assertFalse(TextNormalizer.matches("lionel", "lion"))
    }

    @Test
    fun longestPhraseWins() {
        val m = CueMatcher().mentions(TextNormalizer.tokens("a grizzly bear appeared"))
        assertEquals(listOf("bear"), m.map { it.cueID })
        assertEquals(1..2, m.first().range)
    }

    @Test
    fun sharedSoundWordGoesToRecentCue() {
        val m = CueMatcher().mentions(TextNormalizer.tokens("and then he roared"), recentCueIDs = listOf("dog", "tiger"))
        assertEquals(listOf("tiger"), m.map { it.cueID })
        assertTrue(m[0].isSoundWord)
    }

    @Test
    fun sharedSoundWordWithoutContextIsDropped() {
        assertTrue(CueMatcher().mentions(TextNormalizer.tokens("something roared")).isEmpty())
    }

    @Test
    fun uniqueSoundWord() {
        assertEquals(listOf("dog", "dog"), CueMatcher().mentions(TextNormalizer.tokens("woof woof")).map { it.cueID })
    }

    @Test
    fun customTrigger() {
        val m = CueMatcher(customTriggers = mapOf("lion" to listOf("mister whiskers")))
            .mentions(TextNormalizer.tokens("here comes mister whiskers"))
        assertEquals(listOf("lion"), m.map { it.cueID })
    }

    @Test
    fun catalogUniqueAndSoundFilesPresent() {
        assertEquals(SoundCatalog.all.size, SoundCatalog.all.map { it.id }.toSet().size)
        assertTrue(SoundCatalog.freeCues.size >= 10)
        for (cue in SoundCatalog.all) {
            assertTrue("Missing English trigger for ${cue.id}", StoryLanguage.ENGLISH.lexicon.words(cue).triggers.isNotEmpty())
            assertTrue("Missing files for ${cue.id}", cue.files.isNotEmpty())
        }
        val soundsDir = File("../../ios/App/Resources/Sounds")
        assertTrue("Expected sounds dir at ${soundsDir.absolutePath}", soundsDir.isDirectory)
        val present = soundsDir.listFiles()
            ?.filter { it.extension == "m4a" }
            ?.map { it.nameWithoutExtension }
            ?.toSet() ?: emptySet()
        val named = SoundCatalog.allFiles.toSet()
        assertEquals("Catalog names files not bundled", emptySet<String>(), named - present)
        assertEquals("Bundled files unused by catalog", emptySet<String>(), present - named)
    }

    private fun played(actions: List<StoryAction>): Set<String> = actions.mapNotNull {
        when (it) {
            is StoryAction.Play -> it.cueID
            is StoryAction.StartAmbient -> it.cueID
            else -> null
        }
    }.toSet()

    private fun suggested(actions: List<StoryAction>): Set<String> = actions.mapNotNull {
        when (it) {
            is StoryAction.Suggest -> it.suggestion.cueID
            else -> null
        }
    }.toSet()

    @Test
    fun storyEvalEveryLanguage() {
        assertTrue(StoryLanguage.all.size >= 3)
        for (language in StoryLanguage.all) {
            runEval("stories_${language.id}", language)
        }
    }

    private fun runEval(name: String, language: StoryLanguage) {
        val stream = javaClass.classLoader?.getResourceAsStream("$name.json")
        assertNotNull("Missing $name.json", stream)
        val text = stream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val suite = json.decodeFromString(EvalSuite.serializer(), text)
        val failures = mutableListOf<String>()
        for (c in suite.cases) {
            val engine = StoryEngine(StoryEngine.Settings(mode = StoryMode.PLAY, automation = Automation.BALANCED, language = language))
            val all = mutableListOf<StoryAction>()
            var t = 1_700_000_000_000L
            for (line in c.lines) {
                t += 3_000L
                all += engine.ingest(line, isFinal = true, nowMs = t)
            }
            val p = played(all)
            val s = suggested(all)
            for (id in c.play.orEmpty()) {
                if (id !in p) failures.add("${c.lines.joinToString(" ")} -> expected $id to play (suggested: ${id in s})")
            }
            for (id in c.suggest.orEmpty()) {
                if (id !in p && id !in s) failures.add("${c.lines.joinToString(" ")} -> expected $id offered")
            }
            for (id in c.never.orEmpty()) {
                if (id in p) failures.add("${c.lines.joinToString(" ")} -> $id must not play")
            }
        }
        assertTrue("[${language.englishName}]\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun watchLinkRoundTrip() {
        val state = WatchLink.State(
            listening = true,
            mode = StoryMode.PLAY,
            soundsOnWatch = true,
            ambients = listOf("rain"),
            suggestions = listOf("lion", "owl"),
            recent = listOf("tiger", "knock"),
            isPro = true,
        )
        assertEquals(state, WatchLink.decodeState(WatchLink.encodeState(state)))
        assertEquals(WatchLink.PlayCommand("lion", 0.75), WatchLink.decodePlay(WatchLink.encodePlay("lion", 0.75)))
        assertEquals(WatchLink.AmbientCommand("rain", true, 0.35), WatchLink.decodeAmbient(WatchLink.encodeAmbient("rain", true, 0.35)))
        assertEquals(WatchLink.TapCommand("owl"), WatchLink.decodeTap(WatchLink.encodeTap("owl")))
    }
}
