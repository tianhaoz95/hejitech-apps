package com.hejitech.kiln.core

import com.hejitech.kiln.core.voice.G2p
import com.hejitech.kiln.core.voice.VoiceTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class G2pTest {
    // A few entries in misaki's own spelling, as the lexicon asset holds them.
    private val lex = G2p.parse(sequenceOf(
        "water\twˈɔɾəɹ", "glass\tɡlˈæs", "reset\tɹisˈɛt", "stop\tstˈɑp", "need\tnˈid", "play\tplˈA",
        "run\tɹˈʌn", "time\ttˈIm", "line\tlˈIn", "is\tɪz", "ready\tɹˈɛdi", "apple\tˈæpəl", "cup\tkˈʌp",
        "B\tbˈi", "U\tjˈu", "S\tˈɛs", "o'clock\təklˈɑk", "seven\tsˈɛvən", "thirty\tθˈɜɹɾi",
        "percent\tpəɹsˈɛnt", "fifty\tfˈɪfti", "first\tfˈɜɹst",
    ).asSequence())
    private val g = G2p(lex)

    @Test fun wordsFromTheLexicon() = assertEquals("wˈɔɾəɹ ɪz ɹˈɛdi.", g.phonemes("Water is ready."))

    @Test fun suffixesVoiceByTheirLastSound() {
        assertEquals("ɡlˈæsᵻz", g.word("glasses")); assertEquals("ɹisˈɛts", g.word("resets"))
        assertEquals("plˈAz", g.word("plays")); assertEquals("nˈidᵻd", g.word("needed"))
        assertEquals("stˈɑpt", g.word("stopped")); assertEquals("ɹˈʌnɪŋ", g.word("running"))
    }

    @Test fun compoundsAndOwnWords() {
        assertEquals("tˈImlˌIn", g.word("timeline"))
        assertEquals("ˌɔɹəɡˈɑmi", g.word("Origami"))
    }

    @Test fun articles() {
        assertEquals("ðə kˈʌp", g.phonemes("the cup")); assertEquals("ði ˈæpəl", g.phonemes("the apple"))
        assertEquals("ə kˈʌp", g.phonemes("a cup"))
    }

    @Test fun acronymsAreSpelled() = assertEquals("jˈu ˈɛs bˈi", g.phonemes("USB"))

    @Test fun numbersBecomeWords() {
        assertEquals("seven thirty", G2p.normalize("7:30"))
        assertEquals("seven o'clock", G2p.normalize("7:00"))
        assertEquals("fifty percent", G2p.normalize("50%"))
        assertEquals("first", G2p.normalize("1st"))
        assertEquals("twenty twenty six", G2p.normalize("2026"))
        assertEquals("one thousand two hundred thirty four", G2p.normalize("1,234"))
        assertEquals("three point one four", G2p.normalize("3.14"))
        assertEquals("four dollars and fifty cents", G2p.normalize("$4.50"))
        assertEquals("seven thirty ayem", G2p.normalize("7:30am"))
    }

    @Test fun piecesStayUnderTheLimitAndCutAtSentences() {
        val vocab = (" .,abcdefghijklmnopqrstuvwxyz").withIndex().associate { (i, c) -> c to i + 1 }
        val text = (1..60).joinToString(" ") { "this is a sentence." }
        val pieces = VoiceTokens.pieces(text, vocab, max = 100)
        assertTrue(pieces.all { it.size <= 100 })
        val back = vocab.entries.associate { it.value to it.key }
        // Every piece ends a sentence, and nothing is lost but the spaces between pieces.
        assertTrue(pieces.all { back[it.last()] == '.' })
        assertEquals(text, pieces.joinToString(" ") { p -> p.map { back[it] }.joinToString("") })
    }

    @Test fun sentencesSplitAndShortOnesJoin() {
        assertEquals(listOf("Good morning.", "You have nothing on your calendar today.", "It will be sunny."),
            VoiceTokens.sentences("Good morning. You have nothing on your calendar today. It will be sunny."))
        assertEquals(listOf("Hi. Ok."), VoiceTokens.sentences("Hi. Ok."))
        assertEquals(listOf("The first line", "Another line here"), VoiceTokens.sentences("The first line\nAnother line here"))
    }
}
